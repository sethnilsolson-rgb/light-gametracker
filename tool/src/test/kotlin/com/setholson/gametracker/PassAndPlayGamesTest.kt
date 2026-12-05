package com.setholson.gametracker

import com.setholson.gametracker.games.CheckerPiece
import com.setholson.gametracker.games.CheckerSide
import com.setholson.gametracker.games.CheckersEngine
import com.setholson.gametracker.games.CheckersGameState
import com.setholson.gametracker.games.ChessColor
import com.setholson.gametracker.games.ChessEngine
import com.setholson.gametracker.games.ChessGameState
import com.setholson.gametracker.games.ChessPiece
import com.setholson.gametracker.games.ChessPieceType
import com.setholson.gametracker.games.ChessStatus
import com.setholson.gametracker.games.ConnectFourEngine
import com.setholson.gametracker.games.ConnectFourState
import com.setholson.gametracker.games.DotsAndBoxesEngine
import com.setholson.gametracker.games.ImposterEngine
import com.setholson.gametracker.games.ImposterGameState
import com.setholson.gametracker.games.ImposterPhase
import com.setholson.gametracker.games.MancalaEngine
import com.setholson.gametracker.games.MancalaGameState
import com.setholson.gametracker.games.MancalaWinner
import com.setholson.gametracker.games.UnoCard
import com.setholson.gametracker.games.UnoColor
import com.setholson.gametracker.games.UnoEngine
import com.setholson.gametracker.games.UnoGameState
import com.setholson.gametracker.games.UnoPlayer
import com.setholson.gametracker.games.UnoValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PassAndPlayGamesTest {

    // -------------------------------------------------------------------------
    // Chess
    // -------------------------------------------------------------------------

    @Test
    fun chess_foolsMate_detectsCheckmate() {
        var s = ChessGameState()
        // 1. f2-f3 (53 -> 45)
        s = requireNotNull(ChessEngine.applyMove(s, 53, 45))
        // 1... e7-e5 (12 -> 28)
        s = requireNotNull(ChessEngine.applyMove(s, 12, 28))
        // 2. g2-g4 (54 -> 38)
        s = requireNotNull(ChessEngine.applyMove(s, 54, 38))
        // 2... Qd8-h4# (3 -> 39)
        s = requireNotNull(ChessEngine.applyMove(s, 3, 39))

        assertEquals(ChessStatus.CHECKMATE, s.status)
        assertEquals(ChessColor.BLACK, s.winner)
        assertTrue(s.isGameOver)
    }

    @Test
    fun chess_kingsideCastling_movesKingAndRook() {
        val board = MutableList<ChessPiece?>(64) { null }
        board[4] = ChessPiece(ChessColor.BLACK, ChessPieceType.KING)
        board[60] = ChessPiece(ChessColor.WHITE, ChessPieceType.KING)
        board[63] = ChessPiece(ChessColor.WHITE, ChessPieceType.ROOK)
        val state = ChessGameState(board = board)

        val targets = ChessEngine.legalTargetsFrom(state, 60)
        assertTrue(62 in targets)

        val next = requireNotNull(ChessEngine.applyMove(state, 60, 62))
        assertEquals(ChessPiece(ChessColor.WHITE, ChessPieceType.KING), next.board[62])
        assertEquals(ChessPiece(ChessColor.WHITE, ChessPieceType.ROOK), next.board[61])
        assertNull(next.board[60])
        assertNull(next.board[63])
    }

    @Test
    fun chess_enPassant_capturesAdjacentPawn() {
        val board = MutableList<ChessPiece?>(64) { null }
        board[4] = ChessPiece(ChessColor.BLACK, ChessPieceType.KING)
        board[60] = ChessPiece(ChessColor.WHITE, ChessPieceType.KING)
        board[28] = ChessPiece(ChessColor.WHITE, ChessPieceType.PAWN) // e5
        board[11] = ChessPiece(ChessColor.BLACK, ChessPieceType.PAWN) // d7
        var s = ChessGameState(board = board, turn = ChessColor.BLACK)

        // Black pushes d7-d5 (11 -> 27), setting en passant target to d6 (19)
        s = requireNotNull(ChessEngine.applyMove(s, 11, 27))
        assertEquals(19, s.enPassantSquare)

        // White captures en passant e5xd6 (28 -> 19), removing d5 pawn (27)
        s = requireNotNull(ChessEngine.applyMove(s, 28, 19))
        assertEquals(ChessPiece(ChessColor.WHITE, ChessPieceType.PAWN), s.board[19])
        assertNull(s.board[27])
        assertEquals(listOf(ChessPieceType.PAWN), s.capturedByWhite)
    }

    @Test
    fun chess_pawnPromotion_setsPendingAndCompletes() {
        val board = MutableList<ChessPiece?>(64) { null }
        board[4] = ChessPiece(ChessColor.BLACK, ChessPieceType.KING)
        board[60] = ChessPiece(ChessColor.WHITE, ChessPieceType.KING)
        board[8] = ChessPiece(ChessColor.WHITE, ChessPieceType.PAWN) // a7
        val state = ChessGameState(board = board, turn = ChessColor.WHITE)

        val pending = requireNotNull(ChessEngine.applyMove(state, 8, 0))
        assertNotNull(pending.pendingPromotion)

        val promoted = requireNotNull(ChessEngine.completePromotion(pending, ChessPieceType.QUEEN))
        assertNull(promoted.pendingPromotion)
        assertEquals(ChessPiece(ChessColor.WHITE, ChessPieceType.QUEEN), promoted.board[0])
    }

    // -------------------------------------------------------------------------
    // Checkers
    // -------------------------------------------------------------------------

    @Test
    fun checkers_mandatoryMultiJumpAndKinging() {
        val board = MutableList<CheckerPiece?>(64) { null }
        // P1 at (5, 2) = 42; P2 at (4, 3) = 35 and (2, 3) = 19; also another P1 at (6, 1) = 49
        board[42] = CheckerPiece(CheckerSide.PLAYER_1)
        board[49] = CheckerPiece(CheckerSide.PLAYER_1)
        board[35] = CheckerPiece(CheckerSide.PLAYER_2)
        board[19] = CheckerPiece(CheckerSide.PLAYER_2)
        // Extra P2 piece far away so game doesn't end after 2 jumps
        board[7] = CheckerPiece(CheckerSide.PLAYER_2)

        val state = CheckersGameState(board = board, turn = CheckerSide.PLAYER_1)
        // Because square 42 can jump, square 49 has NO legal moves (mandatory jump rule)
        assertTrue(CheckersEngine.legalTargetsFrom(state, 49).isEmpty())
        assertEquals(setOf(28), CheckersEngine.legalTargetsFrom(state, 42))

        // First jump: 42 -> 28 (row 3, col 4)
        val afterFirst = requireNotNull(CheckersEngine.applyMove(state, 42, 28))
        assertEquals(CheckerSide.PLAYER_1, afterFirst.turn)
        assertEquals(28, afterFirst.lockedJumpSquare)
        assertNull(afterFirst.board[35])

        // Second jump: 28 -> 10 (row 1, col 2), capturing 19
        val afterSecond = requireNotNull(CheckersEngine.applyMove(afterFirst, 28, 10))
        assertNull(afterSecond.lockedJumpSquare)
        assertEquals(CheckerSide.PLAYER_2, afterSecond.turn)
        assertEquals(2, afterSecond.capturedByP1)
    }

    // -------------------------------------------------------------------------
    // Mancala
    // -------------------------------------------------------------------------

    @Test
    fun mancala_extraTurnOnOwnStore_andCaptureOpposite() {
        // Pit 2 has 4 seeds: sowing lands in 3, 4, 5, 6 (P1 store) -> Extra turn!
        val initial = MancalaGameState()
        val afterStore = requireNotNull(MancalaEngine.sow(initial, 2))
        assertEquals(1, afterStore.turn)
        assertEquals(1, afterStore.p1Store)

        // Capture test: P1 pit 0 has 1 seed, pit 1 is empty, opposite pit 11 (12 - 1) has 5 seeds
        val capturePits = MutableList(14) { 0 }
        capturePits[0] = 1
        capturePits[4] = 2 // keep P1 non-empty so sweep doesn't happen
        capturePits[11] = 5
        capturePits[8] = 2 // keep P2 non-empty
        val capState = MancalaGameState(pits = capturePits, turn = 1)
        val afterCap = requireNotNull(MancalaEngine.sow(capState, 0))
        assertEquals(6, afterCap.p1Store)
        assertEquals(0, afterCap.pits[1])
        assertEquals(0, afterCap.pits[11])
        assertEquals(2, afterCap.turn)
    }

    @Test
    fun mancala_endOfGameSweepsRemainingSeeds() {
        val pits = MutableList(14) { 0 }
        pits[5] = 1 // P1's last seed goes into P1 store (6) -> P1 side empty!
        pits[6] = 20
        pits[7] = 3
        pits[8] = 4
        pits[13] = 10
        val state = MancalaGameState(pits = pits, turn = 1)
        val end = requireNotNull(MancalaEngine.sow(state, 5))
        assertEquals(21, end.p1Store)
        assertEquals(17, end.p2Store)
        assertEquals(MancalaWinner.PLAYER_1, end.winner)
    }

    // -------------------------------------------------------------------------
    // Uno
    // -------------------------------------------------------------------------

    @Test
    fun uno_standardDeckHas108Cards_andTwoPlayerReverseActsAsSkip() {
        assertEquals(108, UnoEngine.buildStandardDeck().size)

        val revCard = UnoCard(1, UnoColor.BLUE, UnoValue.REVERSE)
        val keepCard = UnoCard(2, UnoColor.RED, UnoValue.FIVE)
        val p2Card = UnoCard(3, UnoColor.GREEN, UnoValue.NINE)
        val top = UnoCard(4, UnoColor.BLUE, UnoValue.THREE)
        val state = UnoGameState(
            players = listOf(
                UnoPlayer(1, "Player 1", listOf(revCard, keepCard), calledUno = true),
                UnoPlayer(2, "Player 2", listOf(p2Card)),
            ),
            drawPile = listOf(UnoCard(5, UnoColor.YELLOW, UnoValue.ONE)),
            discardPile = listOf(top),
            activeColor = UnoColor.BLUE,
            currentPlayerIndex = 0,
            awaitingReveal = false,
        )

        val afterRev = requireNotNull(UnoEngine.playCard(state, revCard.id))
        // In 2-player Uno, Reverse skips the opponent so Player 1 goes again without privacy shield!
        assertEquals(0, afterRev.currentPlayerIndex)
        assertFalse(afterRev.awaitingReveal)
    }

    @Test
    fun uno_wildDrawFour_forcesVictimToDraw4AndChangesColor() {
        val wd4 = UnoCard(10, UnoColor.WILD, UnoValue.WILD_DRAW_FOUR)
        val extra = UnoCard(11, UnoColor.RED, UnoValue.TWO)
        val state = UnoGameState(
            players = listOf(
                UnoPlayer(1, "P1", listOf(wd4, extra)),
                UnoPlayer(2, "P2", listOf(UnoCard(12, UnoColor.RED, UnoValue.ONE))),
                UnoPlayer(3, "P3", listOf(UnoCard(13, UnoColor.BLUE, UnoValue.SEVEN))),
            ),
            drawPile = List(6) { i -> UnoCard(100 + i, UnoColor.GREEN, UnoValue.ONE) },
            discardPile = listOf(UnoCard(1, UnoColor.RED, UnoValue.FIVE)),
            activeColor = UnoColor.RED,
            currentPlayerIndex = 0,
            awaitingReveal = false,
        )

        val pending = requireNotNull(UnoEngine.playCard(state, wd4.id))
        assertEquals(wd4.id, pending.pendingWildCardId)

        val after = requireNotNull(UnoEngine.chooseWildColor(pending, UnoColor.YELLOW))
        assertEquals(UnoColor.YELLOW, after.activeColor)
        assertEquals(5, after.players[1].hand.size) // P2 drew 4 cards (1 + 4 = 5)
        assertEquals(2, after.currentPlayerIndex) // P2 skipped, turn goes to P3
        assertTrue(after.awaitingReveal)
    }

    // -------------------------------------------------------------------------
    // Connect Four, Dots & Boxes, Word Imposter
    // -------------------------------------------------------------------------

    @Test
    fun connectFour_detectsVerticalFourInARow() {
        var s = ConnectFourState()
        // P1 drops col 0 four times, P2 drops col 1 three times
        repeat(3) {
            s = requireNotNull(ConnectFourEngine.dropInColumn(s, 0))
            s = requireNotNull(ConnectFourEngine.dropInColumn(s, 1))
        }
        s = requireNotNull(ConnectFourEngine.dropInColumn(s, 0))
        assertEquals(1, s.winner)
        assertEquals(4, s.winningCells.size)
    }

    @Test
    fun dotsAndBoxes_completingBoxAwardsScoreAndExtraTurn() {
        var s = DotsAndBoxesEngine.newGame(boxGridSize = 3, playerCount = 2)
        // Complete top-left box (0, 0): top H(0,0), bottom H(1,0), left V(0,0), right V(0,1)
        s = requireNotNull(DotsAndBoxesEngine.claimHorizontalEdge(s, 0, 0)) // P1 -> P2
        assertEquals(2, s.turn)
        s = requireNotNull(DotsAndBoxesEngine.claimHorizontalEdge(s, 1, 0)) // P2 -> P1
        assertEquals(1, s.turn)
        s = requireNotNull(DotsAndBoxesEngine.claimVerticalEdge(s, 0, 0))   // P1 -> P2
        assertEquals(2, s.turn)
        s = requireNotNull(DotsAndBoxesEngine.claimVerticalEdge(s, 0, 1))   // P2 closes box -> stays P2!

        assertEquals(2, s.turn)
        assertEquals(1, s.scoreFor(2))
        assertEquals(0, s.scoreFor(1))
    }

    @Test
    fun wordImposter_assignsExactImposterCountAndAdvancesThroughAllPlayers() {
        var s = ImposterGameState(playerCount = 6, imposterCount = 2)
        s = ImposterEngine.startRound(s, Random(42))

        assertEquals(ImposterPhase.PASS_TO_PLAYER, s.phase)
        assertEquals(2, s.imposterIndices.size)
        assertTrue(s.secretWord.isNotBlank())

        repeat(6) {
            s = ImposterEngine.showCurrentRole(s)
            assertEquals(ImposterPhase.SHOW_ROLE, s.phase)
            s = ImposterEngine.hideAndAdvance(s)
        }
        assertEquals(ImposterPhase.DISCUSS, s.phase)

        s = ImposterEngine.revealResults(s)
        assertEquals(ImposterPhase.REVEALED, s.phase)
    }
}
