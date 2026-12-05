package com.setholson.gametracker.games

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
enum class CheckerSide {
    PLAYER_1, // Bottom side (rows 5..7), moves UP first
    PLAYER_2; // Top side (rows 0..2), moves DOWN

    fun opposite(): CheckerSide = if (this == PLAYER_1) PLAYER_2 else PLAYER_1
    val label: String get() = if (this == PLAYER_1) "Player 1" else "Player 2"
}

@Serializable
data class CheckerPiece(
    val side: CheckerSide,
    val isKing: Boolean = false,
)

@Serializable
data class CheckersGameState(
    val board: List<CheckerPiece?> = initialCheckersBoard(),
    val turn: CheckerSide = CheckerSide.PLAYER_1,
    val lockedJumpSquare: Int? = null,
    val lastMoveFrom: Int? = null,
    val lastMoveTo: Int? = null,
    val capturedByP1: Int = 0,
    val capturedByP2: Int = 0,
    val winner: CheckerSide? = null,
    val statusText: String = "Player 1 to move",
)

fun initialCheckersBoard(): List<CheckerPiece?> {
    val b = MutableList<CheckerPiece?>(64) { null }
    for (r in 0..7) {
        for (c in 0..7) {
            if ((r + c) % 2 == 1) {
                when {
                    r in 0..2 -> b[r * 8 + c] = CheckerPiece(CheckerSide.PLAYER_2)
                    r in 5..7 -> b[r * 8 + c] = CheckerPiece(CheckerSide.PLAYER_1)
                }
            }
        }
    }
    return b
}

object CheckersEngine {

    private fun moveRowDirs(piece: CheckerPiece): IntArray = when {
        piece.isKing -> intArrayOf(-1, 1)
        piece.side == CheckerSide.PLAYER_1 -> intArrayOf(-1)
        else -> intArrayOf(1)
    }

    private fun jumpsFrom(board: List<CheckerPiece?>, from: Int): List<Int> {
        val piece = board.getOrNull(from) ?: return emptyList()
        val r = from / 8
        val c = from % 8
        val out = mutableListOf<Int>()
        for (dr in moveRowDirs(piece)) {
            for (dc in intArrayOf(-1, 1)) {
                val midR = r + dr
                val midC = c + dc
                val dstR = r + 2 * dr
                val dstC = c + 2 * dc
                if (dstR !in 0..7 || dstC !in 0..7) continue
                val midPiece = board[midR * 8 + midC]
                val dstPiece = board[dstR * 8 + dstC]
                if (midPiece != null && midPiece.side != piece.side && dstPiece == null) {
                    out.add(dstR * 8 + dstC)
                }
            }
        }
        return out
    }

    private fun stepsFrom(board: List<CheckerPiece?>, from: Int): List<Int> {
        val piece = board.getOrNull(from) ?: return emptyList()
        val r = from / 8
        val c = from % 8
        val out = mutableListOf<Int>()
        for (dr in moveRowDirs(piece)) {
            for (dc in intArrayOf(-1, 1)) {
                val dstR = r + dr
                val dstC = c + dc
                if (dstR !in 0..7 || dstC !in 0..7) continue
                if (board[dstR * 8 + dstC] == null) {
                    out.add(dstR * 8 + dstC)
                }
            }
        }
        return out
    }

    fun mandatoryJumpSquares(state: CheckersGameState): Set<Int> {
        if (state.winner != null) return emptySet()
        state.lockedJumpSquare?.let { locked ->
            return if (jumpsFrom(state.board, locked).isNotEmpty()) setOf(locked) else emptySet()
        }
        val out = LinkedHashSet<Int>()
        for (sq in 0 until 64) {
            val p = state.board[sq] ?: continue
            if (p.side == state.turn && jumpsFrom(state.board, sq).isNotEmpty()) {
                out.add(sq)
            }
        }
        return out
    }

    fun legalTargetsFrom(state: CheckersGameState, from: Int): Set<Int> {
        if (state.winner != null) return emptySet()
        val piece = state.board.getOrNull(from) ?: return emptySet()
        if (piece.side != state.turn) return emptySet()

        if (state.lockedJumpSquare != null && state.lockedJumpSquare != from) {
            return emptySet()
        }

        val mustJump = mandatoryJumpSquares(state)
        return if (mustJump.isNotEmpty()) {
            if (from in mustJump) jumpsFrom(state.board, from).toSet() else emptySet()
        } else {
            stepsFrom(state.board, from).toSet()
        }
    }

    fun hasAnyLegalMove(state: CheckersGameState, side: CheckerSide): Boolean {
        val probe = state.copy(turn = side, lockedJumpSquare = null, winner = null)
        for (sq in 0 until 64) {
            if (probe.board[sq]?.side == side && legalTargetsFrom(probe, sq).isNotEmpty()) {
                return true
            }
        }
        return false
    }

    fun applyMove(state: CheckersGameState, from: Int, to: Int): CheckersGameState? {
        if (state.winner != null) return null
        if (to !in legalTargetsFrom(state, from)) return null
        val piece = state.board[from] ?: return null

        val nextBoard = state.board.toMutableList()
        nextBoard[from] = null

        val isJump = abs((to / 8) - (from / 8)) == 2
        if (isJump) {
            val midSq = (from + to) / 2
            nextBoard[midSq] = null
        }

        val dstRow = to / 8
        val crownedNow = !piece.isKing && (
            (piece.side == CheckerSide.PLAYER_1 && dstRow == 0) ||
                (piece.side == CheckerSide.PLAYER_2 && dstRow == 7)
            )
        nextBoard[to] = if (crownedNow) piece.copy(isKing = true) else piece

        val nextCap1 = state.capturedByP1 + if (isJump && piece.side == CheckerSide.PLAYER_1) 1 else 0
        val nextCap2 = state.capturedByP2 + if (isJump && piece.side == CheckerSide.PLAYER_2) 1 else 0

        // Multi-jump chain continues unless just crowned a King
        if (isJump && !crownedNow && jumpsFrom(nextBoard, to).isNotEmpty()) {
            return state.copy(
                board = nextBoard,
                lockedJumpSquare = to,
                lastMoveFrom = from,
                lastMoveTo = to,
                capturedByP1 = nextCap1,
                capturedByP2 = nextCap2,
                statusText = "${piece.side.label}: jump again!",
            )
        }

        val nextTurn = state.turn.opposite()
        val interim = state.copy(
            board = nextBoard,
            turn = nextTurn,
            lockedJumpSquare = null,
            lastMoveFrom = from,
            lastMoveTo = to,
            capturedByP1 = nextCap1,
            capturedByP2 = nextCap2,
        )

        val oppPiecesLeft = nextBoard.count { it?.side == nextTurn }
        val oppCanMove = oppPiecesLeft > 0 && hasAnyLegalMove(interim, nextTurn)
        return if (!oppCanMove) {
            interim.copy(
                winner = state.turn,
                statusText = "${state.turn.label} wins!",
            )
        } else {
            val suffix = when {
                crownedNow -> " · Kinged!"
                mandatoryJumpSquares(interim).isNotEmpty() -> " · Must jump"
                else -> ""
            }
            interim.copy(statusText = "${nextTurn.label} to move$suffix")
        }
    }
}
