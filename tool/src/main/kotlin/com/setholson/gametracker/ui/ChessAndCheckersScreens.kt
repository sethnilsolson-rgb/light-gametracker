package com.setholson.gametracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import com.setholson.gametracker.data.GameRepository
import com.setholson.gametracker.db.GameDatabase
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
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

// =============================================================================
// CHESS (2P Pass & Play)
// =============================================================================

class ChessViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(ChessGameState())
    val state: StateFlow<ChessGameState> = _state.asStateFlow()

    private val _selectedSquare = MutableStateFlow<Int?>(null)
    val selectedSquare: StateFlow<Int?> = _selectedSquare.asStateFlow()

    private val _autoFlip = MutableStateFlow(false)
    val autoFlip: StateFlow<Boolean> = _autoFlip.asStateFlow()

    private val undoStack = ArrayDeque<ChessGameState>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private var loaded = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        if (!loaded) {
            loaded = true
            viewModelScope.launch {
                repository.loadRawState(PassAndPlayStorageKeys.CHESS)?.let { raw ->
                    runCatching {
                        PassAndPlayStorageKeys.json.decodeFromString<ChessGameState>(raw)
                    }.getOrNull()?.let { restored ->
                        _state.value = restored
                    }
                }
            }
        }
    }

    fun tapSquare(sq: Int) {
        val current = _state.value
        if (current.isGameOver || current.pendingPromotion != null) return

        val selected = _selectedSquare.value
        if (selected != null) {
            if (selected == sq) {
                _selectedSquare.value = null
                return
            }
            val legalTargets = ChessEngine.legalTargetsFrom(current, selected)
            if (sq in legalTargets) {
                val next = ChessEngine.applyMove(current, selected, sq)
                if (next != null) {
                    if (next.pendingPromotion == null) {
                        pushUndo(current)
                    }
                    _state.value = next
                    _selectedSquare.value = null
                    persist(next)
                    return
                }
            }
        }

        val tappedPiece = current.board.getOrNull(sq)
        if (tappedPiece != null && tappedPiece.color == current.turn) {
            _selectedSquare.value = sq
        } else {
            _selectedSquare.value = null
        }
    }

    fun pickPromotion(choice: ChessPieceType) {
        val current = _state.value
        val beforePromo = current.copy(pendingPromotion = null)
        val next = ChessEngine.completePromotion(current, choice) ?: return
        pushUndo(beforePromo)
        _state.value = next
        _selectedSquare.value = null
        persist(next)
    }

    fun cancelPromotion() {
        _state.value = _state.value.copy(pendingPromotion = null)
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        _canUndo.value = undoStack.isNotEmpty()
        _selectedSquare.value = null
        _state.value = prev
        persist(prev)
    }

    fun newGame() {
        undoStack.clear()
        _canUndo.value = false
        _selectedSquare.value = null
        val fresh = ChessGameState()
        _state.value = fresh
        persist(fresh)
    }

    fun toggleAutoFlip() {
        _autoFlip.value = !_autoFlip.value
    }

    private fun pushUndo(snapshot: ChessGameState) {
        undoStack.addLast(snapshot)
        while (undoStack.size > 40) undoStack.removeFirst()
        _canUndo.value = true
    }

    private fun persist(next: ChessGameState) {
        viewModelScope.launch {
            repository.saveRawState(
                PassAndPlayStorageKeys.CHESS,
                PassAndPlayStorageKeys.json.encodeToString(next),
            )
        }
    }
}

class ChessScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, ChessViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<ChessViewModel>
        get() = ChessViewModel::class.java

    override fun createViewModel() = ChessViewModel(repository)

    override fun willShow() {
        super.willShow()
        isForegroundFlow.value = true
    }

    override fun willHide() {
        isForegroundFlow.value = false
        super.willHide()
    }

    override fun onAppPause() {
        isForegroundFlow.value = false
        super.onAppPause()
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val state by viewModel.state.collectAsState()
        val selectedSquare by viewModel.selectedSquare.collectAsState()
        val autoFlip by viewModel.autoFlip.collectAsState()
        val canUndo by viewModel.canUndo.collectAsState()
        val haptic = LocalHapticFeedback.current
        var confirmNew by remember { mutableStateOf(false) }

        val legalTargets = remember(state, selectedSquare) {
            selectedSquare?.let { ChessEngine.legalTargetsFrom(state, it) } ?: emptySet()
        }
        val flipped = autoFlip && state.turn == ChessColor.BLACK
        val topColor = if (flipped) ChessColor.WHITE else ChessColor.BLACK
        val bottomColor = topColor.opposite()

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val bg = LightThemeTokens.colors.background

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bg)
                    .swipeToBack(edgeThresholdPx = 70f) { goBack() },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        isForeground = isForeground,
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("Chess"),
                    )

                    // Top Player Strip
                    ChessPlayerStrip(
                        color = topColor,
                        isTurn = !state.isGameOver && state.turn == topColor,
                        inCheck = state.status == ChessStatus.CHECK && state.turn == topColor,
                        captured = if (topColor == ChessColor.WHITE) state.capturedByWhite else state.capturedByBlack,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                    )

                    // 8x8 Chessboard (fills width cleanly)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .border(1.5.dp, content.copy(alpha = 0.65f)),
                        ) {
                            val squareDp = maxWidth / 8f
                            val lightSq = content.copy(alpha = 0.22f)
                            val darkSq = content.copy(alpha = 0.06f)
                            val lastMoveTint = content.copy(alpha = 0.36f)

                            Column(modifier = Modifier.fillMaxSize()) {
                                for (vr in 0..7) {
                                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        for (vc in 0..7) {
                                            val r = if (flipped) 7 - vr else vr
                                            val c = if (flipped) 7 - vc else vc
                                            val sq = r * 8 + c
                                            val piece = state.board[sq]
                                            val isLight = (r + c) % 2 == 0
                                            val isSelected = sq == selectedSquare
                                            val isLegal = sq in legalTargets
                                            val isLastMove = sq == state.lastMoveFrom || sq == state.lastMoveTo
                                            val isCheckedKing = (state.status == ChessStatus.CHECK || state.status == ChessStatus.CHECKMATE) &&
                                                piece?.type == ChessPieceType.KING && piece.color == state.turn

                                            val sqBg = when {
                                                isSelected -> content.copy(alpha = 0.48f)
                                                isLastMove -> lastMoveTint
                                                isLight -> lightSq
                                                else -> darkSq
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxSize()
                                                    .background(sqBg)
                                                    .then(
                                                        if (isCheckedKing) {
                                                            Modifier.border(2.dp, content)
                                                        } else if (isSelected) {
                                                            Modifier.border(1.5.dp, content)
                                                        } else {
                                                            Modifier
                                                        },
                                                    )
                                                    .lightClickable {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        viewModel.tapSquare(sq)
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (piece != null) {
                                                    ChessPieceToken(
                                                        piece = piece,
                                                        squareSizeDp = squareDp.value,
                                                        isCaptureTarget = isLegal,
                                                    )
                                                } else if (isLegal) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size((squareDp.value * 0.28f).dp)
                                                            .clip(CircleShape)
                                                            .background(content.copy(alpha = 0.85f)),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Player Strip
                    ChessPlayerStrip(
                        color = bottomColor,
                        isTurn = !state.isGameOver && state.turn == bottomColor,
                        inCheck = state.status == ChessStatus.CHECK && state.turn == bottomColor,
                        captured = if (bottomColor == ChessColor.WHITE) state.capturedByWhite else state.capturedByBlack,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                    )

                    // Status Banner
                    LightText(
                        text = state.lastMoveSummary,
                        variant = LightTextVariant.Detail,
                        lighten = !state.isGameOver && state.status != ChessStatus.CHECK,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                    )

                    PnpFooterControls(
                        leftLabel = "Undo",
                        leftEnabled = canUndo,
                        onLeftClick = { viewModel.undo() },
                        centerLabel = if (autoFlip) "Flip: Auto" else "Flip: Off",
                        centerSelected = autoFlip,
                        onCenterClick = { viewModel.toggleAutoFlip() },
                        rightLabel = if (confirmNew) "Confirm?" else "New",
                        onRightClick = {
                            if (state.moveCount == 0 || state.isGameOver || confirmNew) {
                                confirmNew = false
                                viewModel.newGame()
                            } else {
                                confirmNew = true
                            }
                        },
                    )
                }

                // Pawn Promotion Picker Overlay
                state.pendingPromotion?.let { promo ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(bg.copy(alpha = 0.90f))
                            .lightClickable { viewModel.cancelPromotion() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .border(1.5.dp, content, RoundedCornerShape(10.dp))
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LightText(text = "Promote Pawn", variant = LightTextVariant.Subheading)
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                listOf(
                                    ChessPieceType.QUEEN to "Q",
                                    ChessPieceType.ROOK to "R",
                                    ChessPieceType.BISHOP to "B",
                                    ChessPieceType.KNIGHT to "N",
                                ).forEach { (type, label) ->
                                    Column(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .border(1.dp, content.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                            .lightClickable { viewModel.pickPromotion(type) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        ChessPieceToken(
                                            piece = ChessPiece(promo.color, type),
                                            squareSizeDp = 42f,
                                            isCaptureTarget = false,
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        LightText(text = label, variant = LightTextVariant.Superfine)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChessPieceToken(
    piece: ChessPiece,
    squareSizeDp: Float,
    isCaptureTarget: Boolean,
) {
    val content = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background
    val isWhite = piece.color == ChessColor.WHITE
    val tokenDp = (squareSizeDp * 0.80f).dp
    val glyphSp = (squareSizeDp * 0.56f).coerceIn(14f, 30f).sp

    Box(
        modifier = Modifier
            .size(tokenDp)
            .clip(CircleShape)
            .background(if (isWhite) content else bg)
            .border(
                width = if (isCaptureTarget) 2.5.dp else if (isWhite) 1.dp else 1.5.dp,
                color = if (isCaptureTarget) content else if (isWhite) bg.copy(alpha = 0.85f) else content,
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = piece.type.blackGlyph,
            color = if (isWhite) bg else content,
            fontSize = glyphSp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ChessPlayerStrip(
    color: ChessColor,
    isTurn: Boolean,
    inCheck: Boolean,
    captured: List<ChessPieceType>,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(if (color == ChessColor.WHITE) content else bg)
                    .border(1.5.dp, content, CircleShape),
            )
            Spacer(modifier = Modifier.width(6.dp))
            LightText(
                text = color.label + if (inCheck) " · CHECK" else "",
                variant = LightTextVariant.Detail,
                lighten = !isTurn,
            )
            if (isTurn) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(content)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = "TURN",
                        color = bg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        val capText = captured.take(10).joinToString("") { it.blackGlyph }
        if (capText.isNotEmpty()) {
            LightText(
                text = capText,
                variant = LightTextVariant.Superfine,
                lighten = true,
            )
        }
    }
}

// =============================================================================
// CHECKERS (2P Pass & Play)
// =============================================================================

class CheckersViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(CheckersGameState())
    val state: StateFlow<CheckersGameState> = _state.asStateFlow()

    private val _selectedSquare = MutableStateFlow<Int?>(null)
    val selectedSquare: StateFlow<Int?> = _selectedSquare.asStateFlow()

    private val _autoFlip = MutableStateFlow(false)
    val autoFlip: StateFlow<Boolean> = _autoFlip.asStateFlow()

    private val undoStack = ArrayDeque<CheckersGameState>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private var loaded = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        if (!loaded) {
            loaded = true
            viewModelScope.launch {
                repository.loadRawState(PassAndPlayStorageKeys.CHECKERS)?.let { raw ->
                    runCatching {
                        PassAndPlayStorageKeys.json.decodeFromString<CheckersGameState>(raw)
                    }.getOrNull()?.let { restored ->
                        _state.value = restored
                        _selectedSquare.value = restored.lockedJumpSquare
                    }
                }
            }
        }
    }

    fun tapSquare(sq: Int) {
        val current = _state.value
        if (current.winner != null) return

        val selected = _selectedSquare.value
        if (selected != null) {
            if (selected == sq && current.lockedJumpSquare == null) {
                _selectedSquare.value = null
                return
            }
            val legal = CheckersEngine.legalTargetsFrom(current, selected)
            if (sq in legal) {
                val next = CheckersEngine.applyMove(current, selected, sq)
                if (next != null) {
                    pushUndo(current)
                    _state.value = next
                    _selectedSquare.value = next.lockedJumpSquare
                    persist(next)
                    return
                }
            }
        }

        if (current.lockedJumpSquare != null) {
            _selectedSquare.value = current.lockedJumpSquare
            return
        }

        val piece = current.board.getOrNull(sq)
        if (piece != null && piece.side == current.turn && CheckersEngine.legalTargetsFrom(current, sq).isNotEmpty()) {
            _selectedSquare.value = sq
        } else {
            _selectedSquare.value = null
        }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        _canUndo.value = undoStack.isNotEmpty()
        _state.value = prev
        _selectedSquare.value = prev.lockedJumpSquare
        persist(prev)
    }

    fun newGame() {
        undoStack.clear()
        _canUndo.value = false
        val fresh = CheckersGameState()
        _state.value = fresh
        _selectedSquare.value = null
        persist(fresh)
    }

    fun toggleAutoFlip() {
        _autoFlip.value = !_autoFlip.value
    }

    private fun pushUndo(snapshot: CheckersGameState) {
        undoStack.addLast(snapshot)
        while (undoStack.size > 40) undoStack.removeFirst()
        _canUndo.value = true
    }

    private fun persist(next: CheckersGameState) {
        viewModelScope.launch {
            repository.saveRawState(
                PassAndPlayStorageKeys.CHECKERS,
                PassAndPlayStorageKeys.json.encodeToString(next),
            )
        }
    }
}

class CheckersScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, CheckersViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<CheckersViewModel>
        get() = CheckersViewModel::class.java

    override fun createViewModel() = CheckersViewModel(repository)

    override fun willShow() {
        super.willShow()
        isForegroundFlow.value = true
    }

    override fun willHide() {
        isForegroundFlow.value = false
        super.willHide()
    }

    override fun onAppPause() {
        isForegroundFlow.value = false
        super.onAppPause()
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val state by viewModel.state.collectAsState()
        val selectedSquare by viewModel.selectedSquare.collectAsState()
        val autoFlip by viewModel.autoFlip.collectAsState()
        val canUndo by viewModel.canUndo.collectAsState()
        val haptic = LocalHapticFeedback.current
        var confirmNew by remember { mutableStateOf(false) }

        val legalTargets = remember(state, selectedSquare) {
            selectedSquare?.let { CheckersEngine.legalTargetsFrom(state, it) } ?: emptySet()
        }
        val mustJumpSquares = remember(state) { CheckersEngine.mandatoryJumpSquares(state) }
        val flipped = autoFlip && state.turn == CheckerSide.PLAYER_2
        val topSide = if (flipped) CheckerSide.PLAYER_1 else CheckerSide.PLAYER_2
        val bottomSide = topSide.opposite()

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val bg = LightThemeTokens.colors.background

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bg)
                    .swipeToBack(edgeThresholdPx = 70f) { goBack() },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        isForeground = isForeground,
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("Checkers"),
                    )

                    CheckersPlayerStrip(
                        side = topSide,
                        isTurn = state.winner == null && state.turn == topSide,
                        capturedCount = if (topSide == CheckerSide.PLAYER_1) state.capturedByP1 else state.capturedByP2,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .border(1.5.dp, content.copy(alpha = 0.65f)),
                        ) {
                            val squareDp = maxWidth / 8f
                            val lightSq = content.copy(alpha = 0.05f)
                            val darkSq = content.copy(alpha = 0.22f)

                            Column(modifier = Modifier.fillMaxSize()) {
                                for (vr in 0..7) {
                                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        for (vc in 0..7) {
                                            val r = if (flipped) 7 - vr else vr
                                            val c = if (flipped) 7 - vc else vc
                                            val sq = r * 8 + c
                                            val isDark = (r + c) % 2 == 1
                                            val piece = state.board[sq]
                                            val isSelected = sq == selectedSquare
                                            val isLegal = sq in legalTargets
                                            val isMustJump = sq in mustJumpSquares

                                            val sqBg = when {
                                                isSelected -> content.copy(alpha = 0.48f)
                                                isDark -> darkSq
                                                else -> lightSq
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxSize()
                                                    .background(sqBg)
                                                    .then(
                                                        if (isSelected) Modifier.border(1.5.dp, content)
                                                        else if (isMustJump && selectedSquare == null) {
                                                            Modifier.border(1.dp, content.copy(alpha = 0.8f))
                                                        } else Modifier,
                                                    )
                                                    .lightClickable {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        viewModel.tapSquare(sq)
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (piece != null) {
                                                    CheckerDisc(
                                                        piece = piece,
                                                        squareSizeDp = squareDp.value,
                                                    )
                                                } else if (isLegal) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size((squareDp.value * 0.34f).dp)
                                                            .clip(CircleShape)
                                                            .background(content.copy(alpha = 0.9f)),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    CheckersPlayerStrip(
                        side = bottomSide,
                        isTurn = state.winner == null && state.turn == bottomSide,
                        capturedCount = if (bottomSide == CheckerSide.PLAYER_1) state.capturedByP1 else state.capturedByP2,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                    )

                    LightText(
                        text = state.statusText,
                        variant = LightTextVariant.Detail,
                        lighten = state.winner == null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                    )

                    PnpFooterControls(
                        leftLabel = "Undo",
                        leftEnabled = canUndo,
                        onLeftClick = { viewModel.undo() },
                        centerLabel = if (autoFlip) "Flip: Auto" else "Flip: Off",
                        centerSelected = autoFlip,
                        onCenterClick = { viewModel.toggleAutoFlip() },
                        rightLabel = if (confirmNew) "Confirm?" else "New",
                        onRightClick = {
                            if (state.lastMoveFrom == null || state.winner != null || confirmNew) {
                                confirmNew = false
                                viewModel.newGame()
                            } else {
                                confirmNew = true
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckerDisc(
    piece: CheckerPiece,
    squareSizeDp: Float,
) {
    val content = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background
    val isP1 = piece.side == CheckerSide.PLAYER_1
    val discDp = (squareSizeDp * 0.78f).dp

    Box(
        modifier = Modifier
            .size(discDp)
            .clip(CircleShape)
            .background(if (isP1) content else bg)
            .border(
                width = if (isP1) 1.dp else 2.dp,
                color = if (isP1) bg.copy(alpha = 0.7f) else content,
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (piece.isKing) {
            Text(
                text = "\u265B",
                color = if (isP1) bg else content,
                fontSize = (squareSizeDp * 0.44f).coerceIn(12f, 24f).sp,
                fontWeight = FontWeight.Bold,
            )
        } else {
            Box(
                modifier = Modifier
                    .size((squareSizeDp * 0.42f).dp)
                    .clip(CircleShape)
                    .border(
                        width = 1.dp,
                        color = if (isP1) bg.copy(alpha = 0.4f) else content.copy(alpha = 0.5f),
                        shape = CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun CheckersPlayerStrip(
    side: CheckerSide,
    isTurn: Boolean,
    capturedCount: Int,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(if (side == CheckerSide.PLAYER_1) content else bg)
                    .border(1.5.dp, content, CircleShape),
            )
            Spacer(modifier = Modifier.width(6.dp))
            LightText(
                text = side.label,
                variant = LightTextVariant.Detail,
                lighten = !isTurn,
            )
            if (isTurn) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(content)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(text = "TURN", color = bg, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        LightText(
            text = "Captured $capturedCount",
            variant = LightTextVariant.Superfine,
            lighten = true,
        )
    }
}
