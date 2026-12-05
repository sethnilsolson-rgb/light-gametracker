package com.setholson.gametracker.games

import kotlinx.serialization.Serializable
import kotlin.random.Random

// =============================================================================
// 1. Connect Four (2P Pass & Play — 7 columns × 6 rows)
// =============================================================================

@Serializable
data class ConnectFourState(
    val rows: Int = 6,
    val cols: Int = 7,
    val cells: List<Int> = List(42) { 0 }, // 0 = empty, 1 = Player 1, 2 = Player 2
    val turn: Int = 1,
    val lastMoveCell: Int? = null,
    val winningCells: List<Int> = emptyList(),
    val winner: Int? = null, // null = active, 1/2 = winner, 0 = draw
    val statusText: String = "Player 1 to drop",
)

object ConnectFourEngine {

    fun dropInColumn(state: ConnectFourState, col: Int): ConnectFourState? {
        if (state.winner != null || col !in 0 until state.cols) return null
        var targetRow = -1
        for (r in state.rows - 1 downTo 0) {
            if (state.cells[r * state.cols + col] == 0) {
                targetRow = r
                break
            }
        }
        if (targetRow < 0) return null

        val nextCells = state.cells.toMutableList()
        val placedIdx = targetRow * state.cols + col
        nextCells[placedIdx] = state.turn

        val winLine = findWinningLine(nextCells, state.rows, state.cols, targetRow, col, state.turn)
        if (winLine.isNotEmpty()) {
            return state.copy(
                cells = nextCells,
                lastMoveCell = placedIdx,
                winningCells = winLine,
                winner = state.turn,
                statusText = "Player ${state.turn} wins!",
            )
        }

        if (nextCells.none { it == 0 }) {
            return state.copy(
                cells = nextCells,
                lastMoveCell = placedIdx,
                winner = 0,
                statusText = "Draw — Board full",
            )
        }

        val nextTurn = if (state.turn == 1) 2 else 1
        return state.copy(
            cells = nextCells,
            turn = nextTurn,
            lastMoveCell = placedIdx,
            statusText = "Player $nextTurn to drop",
        )
    }

    private fun findWinningLine(
        cells: List<Int>,
        rows: Int,
        cols: Int,
        r0: Int,
        c0: Int,
        player: Int,
    ): List<Int> {
        val dirs = arrayOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
        for ((dr, dc) in dirs) {
            val line = mutableListOf(r0 * cols + c0)
            var r = r0 + dr
            var c = c0 + dc
            while (r in 0 until rows && c in 0 until cols && cells[r * cols + c] == player) {
                line.add(r * cols + c)
                r += dr
                c += dc
            }
            r = r0 - dr
            c = c0 - dc
            while (r in 0 until rows && c in 0 until cols && cells[r * cols + c] == player) {
                line.add(r * cols + c)
                r -= dr
                c -= dc
            }
            if (line.size >= 4) return line
        }
        return emptyList()
    }
}

// =============================================================================
// 2. Dots & Boxes (2–4P Pass & Play)
// =============================================================================

@Serializable
data class DotsAndBoxesState(
    val boxGridSize: Int = 4, // N×N boxes => (N+1)×(N+1) dots
    val playerCount: Int = 2,
    val horizontalEdges: List<Int> = List((4 + 1) * 4) { 0 }, // (N+1) rows × N cols
    val verticalEdges: List<Int> = List(4 * (4 + 1)) { 0 },   // N rows × (N+1) cols
    val boxes: List<Int> = List(4 * 4) { 0 },                 // N × N owners (1..playerCount)
    val turn: Int = 1,
    val isGameOver: Boolean = false,
    val statusText: String = "Player 1 to draw a line",
) {
    fun scoreFor(player: Int): Int = boxes.count { it == player }
}

object DotsAndBoxesEngine {

    fun newGame(boxGridSize: Int = 4, playerCount: Int = 2): DotsAndBoxesState {
        val n = boxGridSize.coerceIn(3, 6)
        val p = playerCount.coerceIn(2, 4)
        return DotsAndBoxesState(
            boxGridSize = n,
            playerCount = p,
            horizontalEdges = List((n + 1) * n) { 0 },
            verticalEdges = List(n * (n + 1)) { 0 },
            boxes = List(n * n) { 0 },
            turn = 1,
            isGameOver = false,
            statusText = "Player 1 to draw a line",
        )
    }

    fun claimHorizontalEdge(state: DotsAndBoxesState, row: Int, col: Int): DotsAndBoxesState? {
        val n = state.boxGridSize
        if (state.isGameOver || row !in 0..n || col !in 0 until n) return null
        val idx = row * n + col
        if (state.horizontalEdges[idx] != 0) return null

        val nextH = state.horizontalEdges.toMutableList()
        nextH[idx] = state.turn
        return resolveAfterEdge(state.copy(horizontalEdges = nextH))
    }

    fun claimVerticalEdge(state: DotsAndBoxesState, row: Int, col: Int): DotsAndBoxesState? {
        val n = state.boxGridSize
        if (state.isGameOver || row !in 0 until n || col !in 0..n) return null
        val idx = row * (n + 1) + col
        if (state.verticalEdges[idx] != 0) return null

        val nextV = state.verticalEdges.toMutableList()
        nextV[idx] = state.turn
        return resolveAfterEdge(state.copy(verticalEdges = nextV))
    }

    private fun resolveAfterEdge(state: DotsAndBoxesState): DotsAndBoxesState {
        val n = state.boxGridSize
        val nextBoxes = state.boxes.toMutableList()
        var newlyClaimed = 0

        for (r in 0 until n) {
            for (c in 0 until n) {
                val boxIdx = r * n + c
                if (nextBoxes[boxIdx] != 0) continue
                val top = state.horizontalEdges[r * n + c] != 0
                val bottom = state.horizontalEdges[(r + 1) * n + c] != 0
                val left = state.verticalEdges[r * (n + 1) + c] != 0
                val right = state.verticalEdges[r * (n + 1) + (c + 1)] != 0
                if (top && bottom && left && right) {
                    nextBoxes[boxIdx] = state.turn
                    newlyClaimed++
                }
            }
        }

        val allFilled = nextBoxes.none { it == 0 }
        if (allFilled) {
            val scores = (1..state.playerCount).map { p -> p to nextBoxes.count { it == p } }
            val topScore = scores.maxOf { it.second }
            val winners = scores.filter { it.second == topScore }.map { it.first }
            val msg = if (winners.size == 1) {
                "Player ${winners.first()} wins ($topScore boxes)!"
            } else {
                "Tie: ${winners.joinToString(" & ") { "P$it" }} ($topScore each)"
            }
            return state.copy(
                boxes = nextBoxes,
                isGameOver = true,
                statusText = msg,
            )
        }

        val nextTurn = if (newlyClaimed > 0) state.turn else (state.turn % state.playerCount) + 1
        val status = if (newlyClaimed > 0) {
            "Player ${state.turn} scored +$newlyClaimed — Go again!"
        } else {
            "Player $nextTurn to draw a line"
        }
        return state.copy(
            boxes = nextBoxes,
            turn = nextTurn,
            statusText = status,
        )
    }
}

// =============================================================================
// 3. Word Imposter (3–8P Pass & Play Social Deduction Party Game)
// =============================================================================

@Serializable
enum class ImposterPhase {
    SETUP,
    PASS_TO_PLAYER,
    SHOW_ROLE,
    DISCUSS,
    REVEALED,
}

@Serializable
data class ImposterGameState(
    val playerCount: Int = 4,
    val imposterCount: Int = 1,
    val showCategoryHint: Boolean = true,
    val selectedCategory: String = "All",
    val phase: ImposterPhase = ImposterPhase.SETUP,
    val secretWord: String = "",
    val secretCategory: String = "",
    val imposterIndices: List<Int> = emptyList(), // 0-based player indices
    val revealPlayerIndex: Int = 0,
    val starterPlayerIndex: Int = 0,
    val eliminatedIndices: List<Int> = emptyList(),
    val usedWords: List<String> = emptyList(),
)

object ImposterEngine {

    val wordBank: Map<String, List<String>> = linkedMapOf(
        "Food" to listOf(
            "Pizza", "Taco", "Sushi", "Pancake", "Ice Cream", "Popcorn",
            "Avocado", "Pretzel", "Burrito", "Waffle", "Lasagna", "Donut",
            "Lemonade", "Spaghetti", "Cheeseburger", "Cinnamon Roll", "Nachos",
            "Watermelon", "Croissant", "Peanut Butter",
        ),
        "Places" to listOf(
            "Airport", "Library", "Beach", "Hospital", "Bakery", "Campground",
            "Museum", "Subway", "Bowling Alley", "Lighthouse", "Movie Theater",
            "Treehouse", "Aquarium", "Volcano", "Coffee Shop", "Train Station",
            "Amusement Park", "Gym", "Farm", "Ski Lodge",
        ),
        "Animals" to listOf(
            "Penguin", "Giraffe", "Octopus", "Kangaroo", "Flamingo", "Dolphin",
            "Hedgehog", "Chameleon", "Panda", "Raccoon", "Eagle", "Sloth",
            "Koala", "Meerkat", "Seahorse", "Owl", "Cheetah", "Walrus",
            "Llama", "Peacock",
        ),
        "Objects" to listOf(
            "Umbrella", "Compass", "Backpack", "Telescope", "Hammock", "Guitar",
            "Flashlight", "Suitcase", "Hourglass", "Toothbrush", "Skateboard",
            "Binoculars", "Candle", "Keychain", "Thermos", "Typewriter",
            "Headphones", "Pillow", "Mirror", "Kite",
        ),
        "Activities" to listOf(
            "Camping", "Bowling", "Karaoke", "Surfing", "Gardening", "Origami",
            "Fishing", "Sledding", "Baking", "Archery", "Scuba Diving",
            "Rock Climbing", "Stargazing", "Juggling", "Kayaking", "Picnic",
            "Road Trip", "Ice Skating", "Chess", "Hide and Seek",
        ),
        "Jobs" to listOf(
            "Astronaut", "Chef", "Firefighter", "Detective", "Pilot", "Librarian",
            "Magician", "Photographer", "Lifeguard", "Barista", "Architect",
            "Veterinarian", "Park Ranger", "Musician", "Baker", "Coach",
            "Mechanic", "Zookeeper", "Journalist", "Captain",
        ),
    )

    val categories: List<String> = listOf("All") + wordBank.keys.toList()

    fun startRound(
        state: ImposterGameState,
        random: Random = Random.Default,
    ): ImposterGameState {
        val safePlayers = state.playerCount.coerceIn(3, 8)
        val maxImposters = if (safePlayers >= 5) 2 else 1
        val safeImposters = state.imposterCount.coerceIn(1, maxImposters)

        val pool: List<Pair<String, String>> = if (state.selectedCategory == "All" || state.selectedCategory !in wordBank) {
            wordBank.entries.flatMap { (cat, words) -> words.map { cat to it } }
        } else {
            wordBank[state.selectedCategory].orEmpty().map { state.selectedCategory to it }
        }

        val fresh = pool.filter { it.second !in state.usedWords }.ifEmpty { pool }
        val (chosenCat, chosenWord) = fresh[random.nextInt(fresh.size)]

        val imposters = (0 until safePlayers).shuffled(random).take(safeImposters).sorted()
        val starter = random.nextInt(safePlayers)

        return state.copy(
            playerCount = safePlayers,
            imposterCount = safeImposters,
            phase = ImposterPhase.PASS_TO_PLAYER,
            secretWord = chosenWord,
            secretCategory = chosenCat,
            imposterIndices = imposters,
            revealPlayerIndex = 0,
            starterPlayerIndex = starter,
            eliminatedIndices = emptyList(),
            usedWords = (state.usedWords + chosenWord).takeLast(80),
        )
    }

    fun showCurrentRole(state: ImposterGameState): ImposterGameState {
        if (state.phase != ImposterPhase.PASS_TO_PLAYER) return state
        return state.copy(phase = ImposterPhase.SHOW_ROLE)
    }

    fun hideAndAdvance(state: ImposterGameState): ImposterGameState {
        if (state.phase != ImposterPhase.SHOW_ROLE) return state
        val next = state.revealPlayerIndex + 1
        return if (next >= state.playerCount) {
            state.copy(phase = ImposterPhase.DISCUSS)
        } else {
            state.copy(
                phase = ImposterPhase.PASS_TO_PLAYER,
                revealPlayerIndex = next,
            )
        }
    }

    fun toggleEliminated(state: ImposterGameState, playerIndex: Int): ImposterGameState {
        if (state.phase != ImposterPhase.DISCUSS) return state
        val updated = if (playerIndex in state.eliminatedIndices) {
            state.eliminatedIndices - playerIndex
        } else {
            state.eliminatedIndices + playerIndex
        }
        return state.copy(eliminatedIndices = updated)
    }

    fun revealResults(state: ImposterGameState): ImposterGameState =
        state.copy(phase = ImposterPhase.REVEALED)
}
