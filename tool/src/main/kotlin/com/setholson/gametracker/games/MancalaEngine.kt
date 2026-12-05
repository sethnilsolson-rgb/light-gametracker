package com.setholson.gametracker.games

import kotlinx.serialization.Serializable

@Serializable
enum class MancalaWinner {
    PLAYER_1,
    PLAYER_2,
    DRAW,
}

/**
 * Classic 2-player Kalah Mancala ring (14 slots):
 * - 0..5  : Player 1 pits
 * - 6     : Player 1 store
 * - 7..12 : Player 2 pits
 * - 13    : Player 2 store
 */
@Serializable
data class MancalaGameState(
    val pits: List<Int> = initialMancalaPits(),
    val turn: Int = 1, // 1 or 2
    val lastMovedPit: Int? = null,
    val lastLandedPit: Int? = null,
    val winner: MancalaWinner? = null,
    val banner: String = "Player 1 to move",
) {
    val p1Store: Int get() = pits[6]
    val p2Store: Int get() = pits[13]
}

fun initialMancalaPits(seedsPerPit: Int = 4): List<Int> =
    List(14) { idx -> if (idx == 6 || idx == 13) 0 else seedsPerPit }

object MancalaEngine {

    fun isPlayablePit(state: MancalaGameState, pitIndex: Int): Boolean {
        if (state.winner != null) return false
        val validRange = if (state.turn == 1) 0..5 else 7..12
        return pitIndex in validRange && (state.pits.getOrNull(pitIndex) ?: 0) > 0
    }

    fun sow(state: MancalaGameState, pitIndex: Int): MancalaGameState? {
        if (!isPlayablePit(state, pitIndex)) return null

        val next = state.pits.toMutableList()
        var seeds = next[pitIndex]
        next[pitIndex] = 0

        val ownStore = if (state.turn == 1) 6 else 13
        val oppStore = if (state.turn == 1) 13 else 6
        val ownRange = if (state.turn == 1) 0..5 else 7..12

        var pos = pitIndex
        while (seeds > 0) {
            pos = (pos + 1) % 14
            if (pos == oppStore) continue
            next[pos] += 1
            seeds--
        }

        val lastPos = pos
        var extraTurn = false
        var capturedCount = 0

        if (lastPos == ownStore) {
            extraTurn = true
        } else if (lastPos in ownRange && next[lastPos] == 1) {
            val oppositePit = 12 - lastPos
            if (next[oppositePit] > 0) {
                capturedCount = next[oppositePit] + 1
                next[ownStore] += capturedCount
                next[lastPos] = 0
                next[oppositePit] = 0
            }
        }

        // End-of-game sweep if either player's side is completely empty
        val p1Empty = (0..5).all { next[it] == 0 }
        val p2Empty = (7..12).all { next[it] == 0 }
        if (p1Empty || p2Empty) {
            var p1Rem = 0
            for (i in 0..5) {
                p1Rem += next[i]
                next[i] = 0
            }
            next[6] += p1Rem

            var p2Rem = 0
            for (i in 7..12) {
                p2Rem += next[i]
                next[i] = 0
            }
            next[13] += p2Rem

            val winner = when {
                next[6] > next[13] -> MancalaWinner.PLAYER_1
                next[13] > next[6] -> MancalaWinner.PLAYER_2
                else -> MancalaWinner.DRAW
            }
            val endMsg = when (winner) {
                MancalaWinner.PLAYER_1 -> "Player 1 wins ${next[6]}–${next[13]}!"
                MancalaWinner.PLAYER_2 -> "Player 2 wins ${next[13]}–${next[6]}!"
                MancalaWinner.DRAW -> "Tie game ${next[6]}–${next[13]}!"
            }
            return state.copy(
                pits = next,
                lastMovedPit = pitIndex,
                lastLandedPit = lastPos,
                winner = winner,
                banner = endMsg,
            )
        }

        val nextTurn = if (extraTurn) state.turn else if (state.turn == 1) 2 else 1
        val banner = when {
            extraTurn -> "Player ${state.turn} landed in store — Extra turn!"
            capturedCount > 0 -> "Player ${state.turn} captured $capturedCount! · Player $nextTurn's turn"
            else -> "Player $nextTurn to move"
        }
        return state.copy(
            pits = next,
            turn = nextTurn,
            lastMovedPit = pitIndex,
            lastLandedPit = lastPos,
            banner = banner,
        )
    }
}
