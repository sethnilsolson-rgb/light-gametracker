package com.setholson.gametracker.games

import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
enum class UnoColor(val label: String, val badge: String, val symbol: String) {
    RED("Red", "RED", "\u25C6"),       // ◆
    BLUE("Blue", "BLU", "\u25CF"),     // ●
    GREEN("Green", "GRN", "\u25B2"),   // ▲
    YELLOW("Yellow", "YLW", "\u2605"), // ★
    WILD("Wild", "WLD", "\u2726");     // ✦

    companion object {
        val playableColors = listOf(RED, BLUE, GREEN, YELLOW)
    }
}

@Serializable
enum class UnoValue(val shortLabel: String, val points: Int) {
    ZERO("0", 0),
    ONE("1", 1),
    TWO("2", 2),
    THREE("3", 3),
    FOUR("4", 4),
    FIVE("5", 5),
    SIX("6", 6),
    SEVEN("7", 7),
    EIGHT("8", 8),
    NINE("9", 9),
    SKIP("SKIP", 20),
    REVERSE("REV", 20),
    DRAW_TWO("+2", 20),
    WILD("WILD", 50),
    WILD_DRAW_FOUR("+4", 50);

    val isWild: Boolean get() = this == WILD || this == WILD_DRAW_FOUR
}

@Serializable
data class UnoCard(
    val id: Int,
    val color: UnoColor,
    val value: UnoValue,
)

@Serializable
data class UnoPlayer(
    val id: Int,
    val name: String,
    val hand: List<UnoCard>,
    val calledUno: Boolean = false,
)

@Serializable
data class UnoGameState(
    val players: List<UnoPlayer>,
    val drawPile: List<UnoCard>,
    val discardPile: List<UnoCard>,
    val activeColor: UnoColor,
    val currentPlayerIndex: Int = 0,
    val direction: Int = 1, // +1 clockwise, -1 counter-clockwise
    val awaitingReveal: Boolean = true,
    val drawnCardIdThisTurn: Int? = null,
    val pendingWildCardId: Int? = null,
    val vulnerableUnoPlayerId: Int? = null,
    val winnerIndex: Int? = null,
    val winningPoints: Int = 0,
    val lastAction: String = "Game started",
) {
    val topDiscard: UnoCard get() = discardPile.last()
    val currentPlayer: UnoPlayer get() = players[currentPlayerIndex]
}

object UnoEngine {

    fun buildStandardDeck(): List<UnoCard> {
        val deck = mutableListOf<UnoCard>()
        var nextId = 1
        for (color in UnoColor.playableColors) {
            deck.add(UnoCard(nextId++, color, UnoValue.ZERO))
            val doubled = listOf(
                UnoValue.ONE, UnoValue.TWO, UnoValue.THREE, UnoValue.FOUR,
                UnoValue.FIVE, UnoValue.SIX, UnoValue.SEVEN, UnoValue.EIGHT, UnoValue.NINE,
                UnoValue.SKIP, UnoValue.REVERSE, UnoValue.DRAW_TWO,
            )
            for (v in doubled) {
                deck.add(UnoCard(nextId++, color, v))
                deck.add(UnoCard(nextId++, color, v))
            }
        }
        repeat(4) { deck.add(UnoCard(nextId++, UnoColor.WILD, UnoValue.WILD)) }
        repeat(4) { deck.add(UnoCard(nextId++, UnoColor.WILD, UnoValue.WILD_DRAW_FOUR)) }
        return deck
    }

    fun newGame(
        playerCount: Int,
        names: List<String> = emptyList(),
        random: Random = Random.Default,
    ): UnoGameState {
        val count = playerCount.coerceIn(2, 6)
        val deck = buildStandardDeck().shuffled(random).toMutableList()

        val players = (0 until count).map { idx ->
            val hand = List(7) { deck.removeAt(deck.lastIndex) }
            val label = names.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "Player ${idx + 1}"
            UnoPlayer(id = idx + 1, name = label, hand = hand)
        }

        // Start discard with a clean non-wild number card
        val startIdx = deck.indexOfLast { !it.value.isWild && it.value.points <= 9 }.takeIf { it >= 0 }
            ?: deck.lastIndex
        val startCard = deck.removeAt(startIdx)

        return UnoGameState(
            players = players,
            drawPile = deck,
            discardPile = listOf(startCard),
            activeColor = if (startCard.color == UnoColor.WILD) UnoColor.RED else startCard.color,
            currentPlayerIndex = 0,
            direction = 1,
            awaitingReveal = true,
            lastAction = "Starting card: ${startCard.color.label} ${startCard.value.shortLabel}",
        )
    }

    fun canPlayCard(state: UnoGameState, card: UnoCard): Boolean {
        if (state.winnerIndex != null) return false
        if (state.drawnCardIdThisTurn != null && card.id != state.drawnCardIdThisTurn) {
            return false
        }
        if (card.value.isWild) return true
        return card.color == state.activeColor || card.value == state.topDiscard.value
    }

    fun revealCurrentPlayer(state: UnoGameState): UnoGameState =
        state.copy(awaitingReveal = false)

    fun callUno(state: UnoGameState): UnoGameState {
        if (state.winnerIndex != null) return state
        val cur = state.currentPlayer
        if (cur.hand.size > 2) return state
        val updated = state.players.mapIndexed { idx, p ->
            if (idx == state.currentPlayerIndex) p.copy(calledUno = true) else p
        }
        val clearedVuln = if (state.vulnerableUnoPlayerId == cur.id) null else state.vulnerableUnoPlayerId
        return state.copy(
            players = updated,
            vulnerableUnoPlayerId = clearedVuln,
            lastAction = "${cur.name} shouted UNO!",
        )
    }

    fun catchForgottenUno(state: UnoGameState): UnoGameState {
        val targetId = state.vulnerableUnoPlayerId ?: return state
        val targetIdx = state.players.indexOfFirst { it.id == targetId }
        if (targetIdx < 0) return state.copy(vulnerableUnoPlayerId = null)

        val (drawn, nextDraw, nextDiscard) = drawCardsFromPiles(state.drawPile, state.discardPile, 2)
        val updatedPlayers = state.players.mapIndexed { idx, p ->
            if (idx == targetIdx) p.copy(hand = p.hand + drawn, calledUno = false) else p
        }
        return state.copy(
            players = updatedPlayers,
            drawPile = nextDraw,
            discardPile = nextDiscard,
            vulnerableUnoPlayerId = null,
            lastAction = "Caught ${state.players[targetIdx].name}! +2 penalty cards",
        )
    }

    /**
     * Plays a card from the current player's hand.
     * If it is a Wild card and [chosenWildColor] is null, sets [UnoGameState.pendingWildCardId]
     * so the UI opens the color picker.
     */
    fun playCard(
        state: UnoGameState,
        cardId: Int,
        chosenWildColor: UnoColor? = null,
    ): UnoGameState? {
        if (state.winnerIndex != null) return null
        val cur = state.currentPlayer
        val card = cur.hand.firstOrNull { it.id == cardId } ?: return null
        if (!canPlayCard(state, card)) return null

        if (card.value.isWild && chosenWildColor == null) {
            return state.copy(pendingWildCardId = cardId)
        }
        val nextColor = if (card.value.isWild) {
            chosenWildColor?.takeIf { it != UnoColor.WILD } ?: UnoColor.RED
        } else {
            card.color
        }

        val remainingHand = cur.hand.filterNot { it.id == cardId }
        val nextDiscard = state.discardPile + card
        var nextDraw = state.drawPile
        var discardWork = nextDiscard
        val updatedPlayers = state.players.toMutableList()

        val calledUnoSafe = remainingHand.size == 1 && cur.calledUno
        updatedPlayers[state.currentPlayerIndex] = cur.copy(
            hand = remainingHand,
            calledUno = calledUnoSafe,
        )

        // Check round victory!
        if (remainingHand.isEmpty()) {
            val totalPoints = updatedPlayers
                .filterIndexed { idx, _ -> idx != state.currentPlayerIndex }
                .sumOf { p -> p.hand.sumOf { it.value.points } }
            return state.copy(
                players = updatedPlayers,
                discardPile = discardWork,
                activeColor = nextColor,
                awaitingReveal = false,
                drawnCardIdThisTurn = null,
                pendingWildCardId = null,
                vulnerableUnoPlayerId = null,
                winnerIndex = state.currentPlayerIndex,
                winningPoints = totalPoints,
                lastAction = "${cur.name} wins the round! (+$totalPoints pts)",
            )
        }

        val vulnId = if (remainingHand.size == 1 && !calledUnoSafe) cur.id else null
        val n = updatedPlayers.size
        var nextDir = state.direction
        var step = 1
        var actionText = "${cur.name} played ${card.color.label} ${card.value.shortLabel}"

        when (card.value) {
            UnoValue.REVERSE -> {
                if (n == 2) {
                    step = 2 // Official 2-player Uno rule: Reverse acts like Skip
                    actionText = "${cur.name} played Reverse — goes again!"
                } else {
                    nextDir = -state.direction
                    actionText = "${cur.name} reversed direction"
                }
            }
            UnoValue.SKIP -> {
                val skipped = updatedPlayers[advanceIndex(state.currentPlayerIndex, nextDir, 1, n)]
                step = 2
                actionText = "${cur.name} skipped ${skipped.name}"
            }
            UnoValue.DRAW_TWO -> {
                val victimIdx = advanceIndex(state.currentPlayerIndex, nextDir, 1, n)
                val (drawn, dPile, discPile) = drawCardsFromPiles(nextDraw, discardWork, 2)
                nextDraw = dPile
                discardWork = discPile
                updatedPlayers[victimIdx] = updatedPlayers[victimIdx].copy(
                    hand = updatedPlayers[victimIdx].hand + drawn,
                    calledUno = false,
                )
                step = 2
                actionText = "${cur.name} hit ${updatedPlayers[victimIdx].name} with +2"
            }
            UnoValue.WILD -> {
                actionText = "${cur.name} chose ${nextColor.label}"
            }
            UnoValue.WILD_DRAW_FOUR -> {
                val victimIdx = advanceIndex(state.currentPlayerIndex, nextDir, 1, n)
                val (drawn, dPile, discPile) = drawCardsFromPiles(nextDraw, discardWork, 4)
                nextDraw = dPile
                discardWork = discPile
                updatedPlayers[victimIdx] = updatedPlayers[victimIdx].copy(
                    hand = updatedPlayers[victimIdx].hand + drawn,
                    calledUno = false,
                )
                step = 2
                actionText = "${cur.name} played Wild +4 (${nextColor.label}) on ${updatedPlayers[victimIdx].name}"
            }
            else -> Unit
        }

        val nextIdx = advanceIndex(state.currentPlayerIndex, nextDir, step, n)
        val samePlayerAgain = nextIdx == state.currentPlayerIndex

        return state.copy(
            players = updatedPlayers,
            drawPile = nextDraw,
            discardPile = discardWork,
            activeColor = nextColor,
            currentPlayerIndex = nextIdx,
            direction = nextDir,
            awaitingReveal = !samePlayerAgain,
            drawnCardIdThisTurn = null,
            pendingWildCardId = null,
            vulnerableUnoPlayerId = vulnId,
            lastAction = actionText,
        )
    }

    fun chooseWildColor(state: UnoGameState, color: UnoColor): UnoGameState? {
        val cardId = state.pendingWildCardId ?: return null
        return playCard(state.copy(pendingWildCardId = null), cardId, color)
    }

    /**
     * Current player draws 1 card.
     * - If the drawn card is playable, keeps the turn open so they can either play it or tap Pass.
     * - If not playable, passes turn immediately (and triggers privacy screen for next player).
     */
    fun drawOne(state: UnoGameState): UnoGameState {
        if (state.winnerIndex != null || state.drawnCardIdThisTurn != null) return state

        val (drawn, nextDraw, nextDiscard) = drawCardsFromPiles(state.drawPile, state.discardPile, 1)
        val cur = state.currentPlayer
        if (drawn.isEmpty()) {
            return passAfterDraw(state)
        }
        val card = drawn.first()
        val updatedPlayers = state.players.mapIndexed { idx, p ->
            if (idx == state.currentPlayerIndex) p.copy(hand = p.hand + card, calledUno = false) else p
        }
        val playableNow = card.value.isWild ||
            card.color == state.activeColor ||
            card.value == state.topDiscard.value

        return if (playableNow) {
            state.copy(
                players = updatedPlayers,
                drawPile = nextDraw,
                discardPile = nextDiscard,
                drawnCardIdThisTurn = card.id,
                vulnerableUnoPlayerId = null,
                lastAction = "${cur.name} drew ${card.color.label} ${card.value.shortLabel} (playable!)",
            )
        } else {
            val nextIdx = advanceIndex(state.currentPlayerIndex, state.direction, 1, updatedPlayers.size)
            state.copy(
                players = updatedPlayers,
                drawPile = nextDraw,
                discardPile = nextDiscard,
                currentPlayerIndex = nextIdx,
                awaitingReveal = true,
                drawnCardIdThisTurn = null,
                vulnerableUnoPlayerId = null,
                lastAction = "${cur.name} drew a card and passed",
            )
        }
    }

    fun passAfterDraw(state: UnoGameState): UnoGameState {
        if (state.winnerIndex != null) return state
        val cur = state.currentPlayer
        val nextIdx = advanceIndex(state.currentPlayerIndex, state.direction, 1, state.players.size)
        return state.copy(
            currentPlayerIndex = nextIdx,
            awaitingReveal = true,
            drawnCardIdThisTurn = null,
            pendingWildCardId = null,
            lastAction = "${cur.name} kept drawn card and passed",
        )
    }

    private fun advanceIndex(current: Int, direction: Int, steps: Int, size: Int): Int {
        val raw = (current + direction * steps) % size
        return if (raw < 0) raw + size else raw
    }

    private fun drawCardsFromPiles(
        drawPile: List<UnoCard>,
        discardPile: List<UnoCard>,
        count: Int,
        random: Random = Random.Default,
    ): Triple<List<UnoCard>, List<UnoCard>, List<UnoCard>> {
        val draw = drawPile.toMutableList()
        var discard = discardPile
        val out = mutableListOf<UnoCard>()

        repeat(count) {
            if (draw.isEmpty() && discard.size > 1) {
                val top = discard.last()
                val recycled = discard.dropLast(1).shuffled(random)
                draw.addAll(recycled)
                discard = listOf(top)
            }
            if (draw.isNotEmpty()) {
                out.add(draw.removeAt(draw.lastIndex))
            }
        }
        return Triple(out, draw, discard)
    }
}
