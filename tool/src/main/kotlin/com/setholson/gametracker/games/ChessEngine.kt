package com.setholson.gametracker.games

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
enum class ChessColor {
    WHITE,
    BLACK;

    fun opposite(): ChessColor = if (this == WHITE) BLACK else WHITE
    val label: String get() = if (this == WHITE) "White" else "Black"
}

@Serializable
enum class ChessPieceType(val value: Int, val whiteGlyph: String, val blackGlyph: String) {
    KING(0, "\u2654", "\u265A"),
    QUEEN(9, "\u2655", "\u265B"),
    ROOK(5, "\u2656", "\u265C"),
    BISHOP(3, "\u2657", "\u265D"),
    KNIGHT(3, "\u2658", "\u265E"),
    PAWN(1, "\u2659", "\u265F");
}

@Serializable
data class ChessPiece(
    val color: ChessColor,
    val type: ChessPieceType,
)

@Serializable
enum class ChessStatus {
    IN_PROGRESS,
    CHECK,
    CHECKMATE,
    STALEMATE,
    DRAW_INSUFFICIENT,
}

@Serializable
data class ChessPendingPromotion(
    val from: Int,
    val to: Int,
    val color: ChessColor,
)

@Serializable
data class ChessGameState(
    val board: List<ChessPiece?> = initialChessBoard(),
    val turn: ChessColor = ChessColor.WHITE,
    val whiteCastleKing: Boolean = true,
    val whiteCastleQueen: Boolean = true,
    val blackCastleKing: Boolean = true,
    val blackCastleQueen: Boolean = true,
    val enPassantSquare: Int? = null,
    val lastMoveFrom: Int? = null,
    val lastMoveTo: Int? = null,
    val capturedByWhite: List<ChessPieceType> = emptyList(),
    val capturedByBlack: List<ChessPieceType> = emptyList(),
    val moveCount: Int = 0,
    val status: ChessStatus = ChessStatus.IN_PROGRESS,
    val winner: ChessColor? = null,
    val lastMoveSummary: String = "White to move",
    val pendingPromotion: ChessPendingPromotion? = null,
) {
    val isGameOver: Boolean
        get() = status == ChessStatus.CHECKMATE ||
            status == ChessStatus.STALEMATE ||
            status == ChessStatus.DRAW_INSUFFICIENT
}

fun initialChessBoard(): List<ChessPiece?> {
    val b = MutableList<ChessPiece?>(64) { null }
    val backRank = listOf(
        ChessPieceType.ROOK,
        ChessPieceType.KNIGHT,
        ChessPieceType.BISHOP,
        ChessPieceType.QUEEN,
        ChessPieceType.KING,
        ChessPieceType.BISHOP,
        ChessPieceType.KNIGHT,
        ChessPieceType.ROOK,
    )
    for (c in 0..7) {
        b[c] = ChessPiece(ChessColor.BLACK, backRank[c])
        b[8 + c] = ChessPiece(ChessColor.BLACK, ChessPieceType.PAWN)
        b[48 + c] = ChessPiece(ChessColor.WHITE, ChessPieceType.PAWN)
        b[56 + c] = ChessPiece(ChessColor.WHITE, backRank[c])
    }
    return b
}

object ChessEngine {

    fun squareName(idx: Int): String {
        val r = idx / 8
        val c = idx % 8
        return "${'a' + c}${8 - r}"
    }

    fun legalTargetsFrom(state: ChessGameState, from: Int): Set<Int> {
        if (state.isGameOver || state.pendingPromotion != null) return emptySet()
        val piece = state.board.getOrNull(from) ?: return emptySet()
        if (piece.color != state.turn) return emptySet()

        val candidates = pseudoLegalTargets(state, from, piece)
        return candidates.filterTo(LinkedHashSet()) { to ->
            val nextBoard = simulateMoveBoard(state, from, to, ChessPieceType.QUEEN)
            !isKingInCheck(nextBoard, piece.color)
        }
    }

    fun hasAnyLegalMove(state: ChessGameState, color: ChessColor): Boolean {
        val checkState = if (state.turn == color) state else state.copy(turn = color)
        for (i in 0 until 64) {
            val piece = checkState.board[i] ?: continue
            if (piece.color != color) continue
            val candidates = pseudoLegalTargets(checkState, i, piece)
            for (to in candidates) {
                val nextBoard = simulateMoveBoard(checkState, i, to, ChessPieceType.QUEEN)
                if (!isKingInCheck(nextBoard, color)) return true
            }
        }
        return false
    }

    /**
     * Attempts to move from [from] to [to].
     * If a pawn reaches the back rank and [promotionChoice] is null, sets [ChessGameState.pendingPromotion]
     * so the UI can prompt the player to pick Queen / Rook / Bishop / Knight.
     */
    fun applyMove(
        state: ChessGameState,
        from: Int,
        to: Int,
        promotionChoice: ChessPieceType? = null,
    ): ChessGameState? {
        if (state.isGameOver) return null
        val piece = state.board.getOrNull(from) ?: return null
        if (piece.color != state.turn) return null

        val legal = legalTargetsFrom(state.copy(pendingPromotion = null), from)
        if (to !in legal) return null

        val toRow = to / 8
        val isPromotion = piece.type == ChessPieceType.PAWN && (toRow == 0 || toRow == 7)
        if (isPromotion && promotionChoice == null) {
            return state.copy(
                pendingPromotion = ChessPendingPromotion(from = from, to = to, color = piece.color),
            )
        }

        val promoType = promotionChoice?.takeIf {
            it in setOf(ChessPieceType.QUEEN, ChessPieceType.ROOK, ChessPieceType.BISHOP, ChessPieceType.KNIGHT)
        } ?: ChessPieceType.QUEEN

        val nextBoard = state.board.toMutableList()
        var capturedPiece: ChessPiece? = nextBoard[to]
        var isCastleKing = false
        var isCastleQueen = false

        // En passant capture
        if (piece.type == ChessPieceType.PAWN && to == state.enPassantSquare && capturedPiece == null) {
            val capturedPawnSq = if (piece.color == ChessColor.WHITE) to + 8 else to - 8
            capturedPiece = nextBoard[capturedPawnSq]
            nextBoard[capturedPawnSq] = null
        }

        // Castling rook move
        if (piece.type == ChessPieceType.KING && abs((to % 8) - (from % 8)) == 2) {
            val rowStart = (from / 8) * 8
            if (to % 8 == 6) {
                isCastleKing = true
                nextBoard[rowStart + 5] = nextBoard[rowStart + 7]
                nextBoard[rowStart + 7] = null
            } else if (to % 8 == 2) {
                isCastleQueen = true
                nextBoard[rowStart + 3] = nextBoard[rowStart]
                nextBoard[rowStart] = null
            }
        }

        nextBoard[from] = null
        nextBoard[to] = if (isPromotion) ChessPiece(piece.color, promoType) else piece

        // Update castling rights (moving king/rook OR capturing rook on corner)
        var wK = state.whiteCastleKing
        var wQ = state.whiteCastleQueen
        var bK = state.blackCastleKing
        var bQ = state.blackCastleQueen
        if (from == 60) { wK = false; wQ = false }
        if (from == 4) { bK = false; bQ = false }
        if (from == 63 || to == 63) wK = false
        if (from == 56 || to == 56) wQ = false
        if (from == 7 || to == 7) bK = false
        if (from == 0 || to == 0) bQ = false

        // En passant square
        val nextEnPassant = if (piece.type == ChessPieceType.PAWN && abs((to / 8) - (from / 8)) == 2) {
            (from + to) / 2
        } else {
            null
        }

        val nextCapWhite = if (capturedPiece != null && piece.color == ChessColor.WHITE) {
            (state.capturedByWhite + capturedPiece.type).sortedByDescending { it.value }
        } else {
            state.capturedByWhite
        }
        val nextCapBlack = if (capturedPiece != null && piece.color == ChessColor.BLACK) {
            (state.capturedByBlack + capturedPiece.type).sortedByDescending { it.value }
        } else {
            state.capturedByBlack
        }

        val nextTurn = state.turn.opposite()
        val interim = state.copy(
            board = nextBoard,
            turn = nextTurn,
            whiteCastleKing = wK,
            whiteCastleQueen = wQ,
            blackCastleKing = bK,
            blackCastleQueen = bQ,
            enPassantSquare = nextEnPassant,
            lastMoveFrom = from,
            lastMoveTo = to,
            capturedByWhite = nextCapWhite,
            capturedByBlack = nextCapBlack,
            moveCount = state.moveCount + 1,
            pendingPromotion = null,
        )

        val inCheck = isKingInCheck(nextBoard, nextTurn)
        val hasMoves = hasAnyLegalMove(interim, nextTurn)
        val insufficient = isInsufficientMaterial(nextBoard)

        val (status, winner) = when {
            !hasMoves && inCheck -> ChessStatus.CHECKMATE to state.turn
            !hasMoves -> ChessStatus.STALEMATE to null
            insufficient -> ChessStatus.DRAW_INSUFFICIENT to null
            inCheck -> ChessStatus.CHECK to null
            else -> ChessStatus.IN_PROGRESS to null
        }

        val moveText = when {
            isCastleKing -> "${state.turn.label}: O-O"
            isCastleQueen -> "${state.turn.label}: O-O-O"
            else -> {
                val sep = if (capturedPiece != null) "×" else "→"
                val suffix = if (isPromotion) "=${promoType.name.first()}" else ""
                "${state.turn.label}: ${squareName(from)} $sep ${squareName(to)}$suffix"
            }
        }
        val summary = when (status) {
            ChessStatus.CHECKMATE -> "Checkmate! ${state.turn.label} wins"
            ChessStatus.STALEMATE -> "Stalemate — Draw"
            ChessStatus.DRAW_INSUFFICIENT -> "Draw (insufficient material)"
            ChessStatus.CHECK -> "$moveText · Check!"
            ChessStatus.IN_PROGRESS -> moveText
        }

        return interim.copy(
            status = status,
            winner = winner,
            lastMoveSummary = summary,
        )
    }

    fun completePromotion(state: ChessGameState, choice: ChessPieceType): ChessGameState? {
        val pending = state.pendingPromotion ?: return null
        return applyMove(state.copy(pendingPromotion = null), pending.from, pending.to, choice)
    }

    fun isKingInCheck(board: List<ChessPiece?>, color: ChessColor): Boolean {
        val kingSq = board.indexOfFirst { it?.color == color && it.type == ChessPieceType.KING }
        if (kingSq < 0) return false
        return isSquareAttackedBy(board, kingSq, color.opposite())
    }

    fun isSquareAttackedBy(board: List<ChessPiece?>, targetSq: Int, attacker: ChessColor): Boolean {
        val tr = targetSq / 8
        val tc = targetSq % 8

        // Pawn attacks
        val pawnRow = if (attacker == ChessColor.WHITE) tr + 1 else tr - 1
        if (pawnRow in 0..7) {
            for (dc in intArrayOf(-1, 1)) {
                val pc = tc + dc
                if (pc in 0..7) {
                    val p = board[pawnRow * 8 + pc]
                    if (p?.color == attacker && p.type == ChessPieceType.PAWN) return true
                }
            }
        }

        // Knight attacks
        val knightMoves = arrayOf(
            -2 to -1, -2 to 1, -1 to -2, -1 to 2,
            1 to -2, 1 to 2, 2 to -1, 2 to 1,
        )
        for ((dr, dc) in knightMoves) {
            val r = tr + dr
            val c = tc + dc
            if (r in 0..7 && c in 0..7) {
                val p = board[r * 8 + c]
                if (p?.color == attacker && p.type == ChessPieceType.KNIGHT) return true
            }
        }

        // King attacks
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val r = tr + dr
                val c = tc + dc
                if (r in 0..7 && c in 0..7) {
                    val p = board[r * 8 + c]
                    if (p?.color == attacker && p.type == ChessPieceType.KING) return true
                }
            }
        }

        // Orthogonal rays (Rook / Queen)
        val orthoDirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        for ((dr, dc) in orthoDirs) {
            var r = tr + dr
            var c = tc + dc
            while (r in 0..7 && c in 0..7) {
                val p = board[r * 8 + c]
                if (p != null) {
                    if (p.color == attacker && (p.type == ChessPieceType.ROOK || p.type == ChessPieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                r += dr
                c += dc
            }
        }

        // Diagonal rays (Bishop / Queen)
        val diagDirs = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
        for ((dr, dc) in diagDirs) {
            var r = tr + dr
            var c = tc + dc
            while (r in 0..7 && c in 0..7) {
                val p = board[r * 8 + c]
                if (p != null) {
                    if (p.color == attacker && (p.type == ChessPieceType.BISHOP || p.type == ChessPieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                r += dr
                c += dc
            }
        }

        return false
    }

    private fun simulateMoveBoard(
        state: ChessGameState,
        from: Int,
        to: Int,
        promoType: ChessPieceType,
    ): List<ChessPiece?> {
        val board = state.board.toMutableList()
        val piece = board[from] ?: return board
        if (piece.type == ChessPieceType.PAWN && to == state.enPassantSquare && board[to] == null) {
            val capSq = if (piece.color == ChessColor.WHITE) to + 8 else to - 8
            board[capSq] = null
        }
        if (piece.type == ChessPieceType.KING && abs((to % 8) - (from % 8)) == 2) {
            val rowStart = (from / 8) * 8
            if (to % 8 == 6) {
                board[rowStart + 5] = board[rowStart + 7]
                board[rowStart + 7] = null
            } else if (to % 8 == 2) {
                board[rowStart + 3] = board[rowStart]
                board[rowStart] = null
            }
        }
        board[from] = null
        val isPromo = piece.type == ChessPieceType.PAWN && (to / 8 == 0 || to / 8 == 7)
        board[to] = if (isPromo) ChessPiece(piece.color, promoType) else piece
        return board
    }

    private fun pseudoLegalTargets(
        state: ChessGameState,
        from: Int,
        piece: ChessPiece,
    ): List<Int> {
        val board = state.board
        val r = from / 8
        val c = from % 8
        val out = mutableListOf<Int>()

        fun addRay(dr: Int, dc: Int) {
            var nr = r + dr
            var nc = c + dc
            while (nr in 0..7 && nc in 0..7) {
                val sq = nr * 8 + nc
                val occ = board[sq]
                if (occ == null) {
                    out.add(sq)
                } else {
                    if (occ.color != piece.color) out.add(sq)
                    break
                }
                nr += dr
                nc += dc
            }
        }

        when (piece.type) {
            ChessPieceType.PAWN -> {
                val dir = if (piece.color == ChessColor.WHITE) -1 else 1
                val startRow = if (piece.color == ChessColor.WHITE) 6 else 1
                val r1 = r + dir
                if (r1 in 0..7) {
                    val fwd1 = r1 * 8 + c
                    if (board[fwd1] == null) {
                        out.add(fwd1)
                        val r2 = r + 2 * dir
                        if (r == startRow && r2 in 0..7) {
                            val fwd2 = r2 * 8 + c
                            if (board[fwd2] == null) out.add(fwd2)
                        }
                    }
                    for (dc in intArrayOf(-1, 1)) {
                        val nc = c + dc
                        if (nc in 0..7) {
                            val capSq = r1 * 8 + nc
                            val occ = board[capSq]
                            if ((occ != null && occ.color != piece.color) || capSq == state.enPassantSquare) {
                                out.add(capSq)
                            }
                        }
                    }
                }
            }
            ChessPieceType.KNIGHT -> {
                val offsets = arrayOf(
                    -2 to -1, -2 to 1, -1 to -2, -1 to 2,
                    1 to -2, 1 to 2, 2 to -1, 2 to 1,
                )
                for ((dr, dc) in offsets) {
                    val nr = r + dr
                    val nc = c + dc
                    if (nr in 0..7 && nc in 0..7) {
                        val sq = nr * 8 + nc
                        if (board[sq]?.color != piece.color) out.add(sq)
                    }
                }
            }
            ChessPieceType.BISHOP -> {
                addRay(-1, -1); addRay(-1, 1); addRay(1, -1); addRay(1, 1)
            }
            ChessPieceType.ROOK -> {
                addRay(-1, 0); addRay(1, 0); addRay(0, -1); addRay(0, 1)
            }
            ChessPieceType.QUEEN -> {
                addRay(-1, -1); addRay(-1, 1); addRay(1, -1); addRay(1, 1)
                addRay(-1, 0); addRay(1, 0); addRay(0, -1); addRay(0, 1)
            }
            ChessPieceType.KING -> {
                for (dr in -1..1) {
                    for (dc in -1..1) {
                        if (dr == 0 && dc == 0) continue
                        val nr = r + dr
                        val nc = c + dc
                        if (nr in 0..7 && nc in 0..7) {
                            val sq = nr * 8 + nc
                            if (board[sq]?.color != piece.color) out.add(sq)
                        }
                    }
                }
                val opp = piece.color.opposite()
                if (!isSquareAttackedBy(board, from, opp)) {
                    if (piece.color == ChessColor.WHITE && from == 60) {
                        if (state.whiteCastleKing &&
                            board[61] == null && board[62] == null &&
                            board[63] == ChessPiece(ChessColor.WHITE, ChessPieceType.ROOK) &&
                            !isSquareAttackedBy(board, 61, opp) &&
                            !isSquareAttackedBy(board, 62, opp)
                        ) {
                            out.add(62)
                        }
                        if (state.whiteCastleQueen &&
                            board[59] == null && board[58] == null && board[57] == null &&
                            board[56] == ChessPiece(ChessColor.WHITE, ChessPieceType.ROOK) &&
                            !isSquareAttackedBy(board, 59, opp) &&
                            !isSquareAttackedBy(board, 58, opp)
                        ) {
                            out.add(58)
                        }
                    } else if (piece.color == ChessColor.BLACK && from == 4) {
                        if (state.blackCastleKing &&
                            board[5] == null && board[6] == null &&
                            board[7] == ChessPiece(ChessColor.BLACK, ChessPieceType.ROOK) &&
                            !isSquareAttackedBy(board, 5, opp) &&
                            !isSquareAttackedBy(board, 6, opp)
                        ) {
                            out.add(6)
                        }
                        if (state.blackCastleQueen &&
                            board[3] == null && board[2] == null && board[1] == null &&
                            board[0] == ChessPiece(ChessColor.BLACK, ChessPieceType.ROOK) &&
                            !isSquareAttackedBy(board, 3, opp) &&
                            !isSquareAttackedBy(board, 2, opp)
                        ) {
                            out.add(2)
                        }
                    }
                }
            }
        }

        return out
    }

    private fun isInsufficientMaterial(board: List<ChessPiece?>): Boolean {
        val nonKings = board.mapIndexedNotNull { idx, p ->
            if (p != null && p.type != ChessPieceType.KING) idx to p else null
        }
        if (nonKings.isEmpty()) return true
        if (nonKings.size == 1) {
            val t = nonKings[0].second.type
            return t == ChessPieceType.BISHOP || t == ChessPieceType.KNIGHT
        }
        if (nonKings.size == 2) {
            val (sq1, p1) = nonKings[0]
            val (sq2, p2) = nonKings[1]
            if (p1.type == ChessPieceType.BISHOP && p2.type == ChessPieceType.BISHOP) {
                val color1 = ((sq1 / 8) + (sq1 % 8)) % 2
                val color2 = ((sq2 / 8) + (sq2 % 8)) % 2
                return color1 == color2
            }
        }
        return false
    }
}
