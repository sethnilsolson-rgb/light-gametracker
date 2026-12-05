package com.setholson.gametracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import com.setholson.gametracker.data.GameRepository
import com.setholson.gametracker.db.GameDatabase
import com.setholson.gametracker.games.ConnectFourEngine
import com.setholson.gametracker.games.ConnectFourState
import com.setholson.gametracker.games.DotsAndBoxesEngine
import com.setholson.gametracker.games.DotsAndBoxesState
import com.setholson.gametracker.games.ImposterEngine
import com.setholson.gametracker.games.ImposterGameState
import com.setholson.gametracker.games.ImposterPhase
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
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
// 1. CONNECT FOUR (2P Pass & Play)
// =============================================================================

class ConnectFourViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(ConnectFourState())
    val state: StateFlow<ConnectFourState> = _state.asStateFlow()

    private val undoStack = ArrayDeque<ConnectFourState>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private var loaded = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        if (!loaded) {
            loaded = true
            viewModelScope.launch {
                repository.loadRawState(PassAndPlayStorageKeys.CONNECT_FOUR)?.let { raw ->
                    runCatching {
                        PassAndPlayStorageKeys.json.decodeFromString<ConnectFourState>(raw)
                    }.getOrNull()?.let { _state.value = it }
                }
            }
        }
    }

    fun drop(col: Int) {
        val current = _state.value
        val next = ConnectFourEngine.dropInColumn(current, col) ?: return
        undoStack.addLast(current)
        while (undoStack.size > 42) undoStack.removeFirst()
        _canUndo.value = true
        _state.value = next
        persist(next)
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        _canUndo.value = undoStack.isNotEmpty()
        _state.value = prev
        persist(prev)
    }

    fun newGame() {
        undoStack.clear()
        _canUndo.value = false
        val fresh = ConnectFourState()
        _state.value = fresh
        persist(fresh)
    }

    private fun persist(next: ConnectFourState) {
        viewModelScope.launch {
            repository.saveRawState(
                PassAndPlayStorageKeys.CONNECT_FOUR,
                PassAndPlayStorageKeys.json.encodeToString(next),
            )
        }
    }
}

class ConnectFourScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, ConnectFourViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<ConnectFourViewModel>
        get() = ConnectFourViewModel::class.java

    override fun createViewModel() = ConnectFourViewModel(repository)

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
        val canUndo by viewModel.canUndo.collectAsState()
        val haptic = LocalHapticFeedback.current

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
                        center = LightTopBarCenter.Text("Connect Four"),
                    )

                    // Turn indicator row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(content),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            LightText(
                                text = "P1",
                                variant = LightTextVariant.Detail,
                                lighten = state.winner == null && state.turn != 1,
                            )
                        }
                        LightText(
                            text = state.statusText,
                            variant = LightTextVariant.Detail,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LightText(
                                text = "P2",
                                variant = LightTextVariant.Detail,
                                lighten = state.winner == null && state.turn != 2,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, content, CircleShape),
                            )
                        }
                    }

                    // 7x6 Board (each column is a full-height tap lane!)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(7f / 6f)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.5.dp, content.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            for (c in 0 until state.cols) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .lightClickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.drop(c)
                                        },
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    for (r in 0 until state.rows) {
                                        val idx = r * state.cols + c
                                        val owner = state.cells[idx]
                                        val isWin = idx in state.winningCells
                                        val isLast = idx == state.lastMoveCell

                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                                .padding(2.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            when (owner) {
                                                1 -> {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .clip(CircleShape)
                                                            .background(content)
                                                            .then(
                                                                if (isWin || isLast) {
                                                                    Modifier.border(2.dp, bg, CircleShape)
                                                                } else Modifier,
                                                            ),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (isWin) {
                                                            Text(
                                                                text = "\u2605",
                                                                color = bg,
                                                                fontSize = 14.sp,
                                                                fontWeight = FontWeight.Bold,
                                                            )
                                                        }
                                                    }
                                                }
                                                2 -> {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .clip(CircleShape)
                                                            .background(if (isWin) content.copy(alpha = 0.25f) else bg)
                                                            .border(
                                                                width = if (isWin || isLast) 3.dp else 2.dp,
                                                                color = content,
                                                                shape = CircleShape,
                                                            ),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (isWin) {
                                                            Text(
                                                                text = "\u2605",
                                                                color = content,
                                                                fontSize = 14.sp,
                                                                fontWeight = FontWeight.Bold,
                                                            )
                                                        } else {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(8.dp)
                                                                    .clip(CircleShape)
                                                                    .background(content.copy(alpha = 0.7f)),
                                                            )
                                                        }
                                                    }
                                                }
                                                else -> {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .clip(CircleShape)
                                                            .border(1.dp, content.copy(alpha = 0.22f), CircleShape),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    LightText(
                        text = "Tap any column to drop your piece",
                        variant = LightTextVariant.Superfine,
                        lighten = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                    )

                    PnpFooterControls(
                        leftLabel = "Undo",
                        leftEnabled = canUndo,
                        onLeftClick = { viewModel.undo() },
                        rightLabel = "New Game",
                        onRightClick = { viewModel.newGame() },
                    )
                }
            }
        }
    }
}

// =============================================================================
// 2. DOTS & BOXES (2–4P Pass & Play)
// =============================================================================

class DotsAndBoxesViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(DotsAndBoxesEngine.newGame(boxGridSize = 4, playerCount = 2))
    val state: StateFlow<DotsAndBoxesState> = _state.asStateFlow()

    private val undoStack = ArrayDeque<DotsAndBoxesState>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private var loaded = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        if (!loaded) {
            loaded = true
            viewModelScope.launch {
                repository.loadRawState(PassAndPlayStorageKeys.DOTS_AND_BOXES)?.let { raw ->
                    runCatching {
                        PassAndPlayStorageKeys.json.decodeFromString<DotsAndBoxesState>(raw)
                    }.getOrNull()?.let { _state.value = it }
                }
            }
        }
    }

    fun claimH(row: Int, col: Int) {
        val current = _state.value
        val next = DotsAndBoxesEngine.claimHorizontalEdge(current, row, col) ?: return
        pushUndo(current)
        _state.value = next
        persist(next)
    }

    fun claimV(row: Int, col: Int) {
        val current = _state.value
        val next = DotsAndBoxesEngine.claimVerticalEdge(current, row, col) ?: return
        pushUndo(current)
        _state.value = next
        persist(next)
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        _canUndo.value = undoStack.isNotEmpty()
        _state.value = prev
        persist(prev)
    }

    fun newGame(gridSize: Int = _state.value.boxGridSize, players: Int = _state.value.playerCount) {
        undoStack.clear()
        _canUndo.value = false
        val fresh = DotsAndBoxesEngine.newGame(gridSize, players)
        _state.value = fresh
        persist(fresh)
    }

    private fun pushUndo(snapshot: DotsAndBoxesState) {
        undoStack.addLast(snapshot)
        while (undoStack.size > 40) undoStack.removeFirst()
        _canUndo.value = true
    }

    private fun persist(next: DotsAndBoxesState) {
        viewModelScope.launch {
            repository.saveRawState(
                PassAndPlayStorageKeys.DOTS_AND_BOXES,
                PassAndPlayStorageKeys.json.encodeToString(next),
            )
        }
    }
}

class DotsAndBoxesScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, DotsAndBoxesViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<DotsAndBoxesViewModel>
        get() = DotsAndBoxesViewModel::class.java

    override fun createViewModel() = DotsAndBoxesViewModel(repository)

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
        val canUndo by viewModel.canUndo.collectAsState()
        val haptic = LocalHapticFeedback.current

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
                        center = LightTopBarCenter.Text("Dots & Boxes"),
                    )

                    // Player Scores Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (p in 1..state.playerCount) {
                            val isCur = !state.isGameOver && state.turn == p
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isCur) content else Color.Transparent)
                                    .border(
                                        1.dp,
                                        if (isCur) content else content.copy(alpha = 0.3f),
                                        RoundedCornerShape(6.dp),
                                    )
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "P$p: ${state.scoreFor(p)}",
                                    color = if (isCur) bg else content,
                                    fontSize = 13.sp,
                                    fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }

                    // Interactive Dot & Edge Grid
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val n = state.boxGridSize
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f),
                        ) {
                            val dotSlot = 18.dp
                            val cellSlot = (maxWidth - dotSlot * (n + 1)) / n

                            Column(modifier = Modifier.fillMaxSize()) {
                                for (r in 0..n) {
                                    // Dot + Horizontal Edge Row
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(dotSlot),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        for (c in 0..n) {
                                            Box(
                                                modifier = Modifier.size(dotSlot),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(content),
                                                )
                                            }
                                            if (c < n) {
                                                val owner = state.horizontalEdges[r * n + c]
                                                Box(
                                                    modifier = Modifier
                                                        .width(cellSlot)
                                                        .height(dotSlot)
                                                        .lightClickable {
                                                            if (owner == 0) {
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                viewModel.claimH(r, c)
                                                            }
                                                        },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(if (owner != 0) 4.dp else 1.5.dp)
                                                            .background(
                                                                if (owner != 0) content
                                                                else content.copy(alpha = 0.20f),
                                                            ),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Vertical Edge + Box Row
                                    if (r < n) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(cellSlot),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            for (c in 0..n) {
                                                val owner = state.verticalEdges[r * (n + 1) + c]
                                                Box(
                                                    modifier = Modifier
                                                        .width(dotSlot)
                                                        .height(cellSlot)
                                                        .lightClickable {
                                                            if (owner == 0) {
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                viewModel.claimV(r, c)
                                                            }
                                                        },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxHeight()
                                                            .width(if (owner != 0) 4.dp else 1.5.dp)
                                                            .background(
                                                                if (owner != 0) content
                                                                else content.copy(alpha = 0.20f),
                                                            ),
                                                    )
                                                }
                                                if (c < n) {
                                                    val boxOwner = state.boxes[r * n + c]
                                                    Box(
                                                        modifier = Modifier
                                                            .size(cellSlot)
                                                            .background(
                                                                if (boxOwner != 0) content.copy(alpha = 0.14f)
                                                                else Color.Transparent,
                                                            ),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (boxOwner != 0) {
                                                            Text(
                                                                text = "P$boxOwner",
                                                                color = content,
                                                                fontSize = if (n >= 5) 14.sp else 17.sp,
                                                                fontWeight = FontWeight.Bold,
                                                            )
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

                    LightText(
                        text = state.statusText,
                        variant = LightTextVariant.Detail,
                        lighten = !state.isGameOver,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                    )

                    PnpFooterControls(
                        leftLabel = "Undo",
                        leftEnabled = canUndo,
                        onLeftClick = { viewModel.undo() },
                        centerLabel = "${state.playerCount}P · ${state.boxGridSize}×${state.boxGridSize}",
                        onCenterClick = {
                            val nextPlayers = if (state.playerCount >= 4) 2 else state.playerCount + 1
                            val nextSize = if (nextPlayers == 2) {
                                when (state.boxGridSize) {
                                    3 -> 4
                                    4 -> 5
                                    else -> 3
                                }
                            } else {
                                state.boxGridSize
                            }
                            viewModel.newGame(gridSize = nextSize, players = nextPlayers)
                        },
                        rightLabel = "New",
                        onRightClick = { viewModel.newGame() },
                    )
                }
            }
        }
    }
}

// =============================================================================
// 3. WORD IMPOSTER (3–8P Pass & Play Party Deduction Game)
// =============================================================================

class ImposterViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(ImposterGameState())
    val state: StateFlow<ImposterGameState> = _state.asStateFlow()

    private var loaded = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        if (!loaded) {
            loaded = true
            viewModelScope.launch {
                repository.loadRawState(PassAndPlayStorageKeys.WORD_IMPOSTER)?.let { raw ->
                    runCatching {
                        PassAndPlayStorageKeys.json.decodeFromString<ImposterGameState>(raw)
                    }.getOrNull()?.let { restored ->
                        // Re-shield if left open on SHOW_ROLE
                        _state.value = if (restored.phase == ImposterPhase.SHOW_ROLE) {
                            restored.copy(phase = ImposterPhase.PASS_TO_PLAYER)
                        } else {
                            restored
                        }
                    }
                }
            }
        }
    }

    fun setPlayerCount(count: Int) {
        val safe = count.coerceIn(3, 8)
        val maxImp = if (safe >= 5) 2 else 1
        _state.value = _state.value.copy(
            playerCount = safe,
            imposterCount = _state.value.imposterCount.coerceAtMost(maxImp),
        )
    }

    fun setImposterCount(count: Int) {
        val maxImp = if (_state.value.playerCount >= 5) 2 else 1
        _state.value = _state.value.copy(imposterCount = count.coerceIn(1, maxImp))
    }

    fun setCategory(cat: String) {
        _state.value = _state.value.copy(selectedCategory = cat)
    }

    fun toggleHint() {
        _state.value = _state.value.copy(showCategoryHint = !_state.value.showCategoryHint)
    }

    fun startRound() {
        val next = ImposterEngine.startRound(_state.value)
        _state.value = next
        persist(next)
    }

    fun showRole() {
        val next = ImposterEngine.showCurrentRole(_state.value)
        _state.value = next
        persist(next)
    }

    fun hideAndAdvance() {
        val next = ImposterEngine.hideAndAdvance(_state.value)
        _state.value = next
        persist(next)
    }

    fun toggleEliminated(idx: Int) {
        val next = ImposterEngine.toggleEliminated(_state.value, idx)
        _state.value = next
        persist(next)
    }

    fun revealImposter() {
        val next = ImposterEngine.revealResults(_state.value)
        _state.value = next
        persist(next)
    }

    fun backToSetup() {
        val next = _state.value.copy(phase = ImposterPhase.SETUP)
        _state.value = next
        persist(next)
    }

    private fun persist(next: ImposterGameState) {
        viewModelScope.launch {
            repository.saveRawState(
                PassAndPlayStorageKeys.WORD_IMPOSTER,
                PassAndPlayStorageKeys.json.encodeToString(next),
            )
        }
    }
}

class ImposterScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, ImposterViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<ImposterViewModel>
        get() = ImposterViewModel::class.java

    override fun createViewModel() = ImposterViewModel(repository)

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

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val state by viewModel.state.collectAsState()
        val haptic = LocalHapticFeedback.current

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
                        center = LightTopBarCenter.Text("Word Imposter"),
                    )

                    when (state.phase) {
                        ImposterPhase.SETUP -> {
                            LightScrollView(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                            ) {
                                Spacer(modifier = Modifier.height(6.dp))
                                LightText(
                                    text = "Everyone gets the secret word except the Imposter. Give 1-word clues, then vote!",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(14.dp))

                                LightText(text = "PLAYERS", variant = LightTextVariant.Superfine, lighten = true)
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    (3..8).forEach { count ->
                                        PnpActionPill(
                                            label = "$count",
                                            selected = state.playerCount == count,
                                            onClick = { viewModel.setPlayerCount(count) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))
                                LightText(text = "IMPOSTERS & HINT", variant = LightTextVariant.Superfine, lighten = true)
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PnpActionPill(
                                        label = "1 Imposter",
                                        selected = state.imposterCount == 1,
                                        onClick = { viewModel.setImposterCount(1) },
                                        modifier = Modifier.weight(1f),
                                    )
                                    PnpActionPill(
                                        label = "2 Imposters",
                                        selected = state.imposterCount == 2,
                                        enabled = state.playerCount >= 5,
                                        onClick = { viewModel.setImposterCount(2) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                PnpActionPill(
                                    label = if (state.showCategoryHint) "Imposter Category Hint: ON" else "Imposter Category Hint: OFF",
                                    selected = state.showCategoryHint,
                                    onClick = { viewModel.toggleHint() },
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                Spacer(modifier = Modifier.height(14.dp))
                                LightText(text = "CATEGORY", variant = LightTextVariant.Superfine, lighten = true)
                                Spacer(modifier = Modifier.height(6.dp))
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ImposterEngine.categories.forEach { cat ->
                                        PnpActionPill(
                                            label = cat,
                                            selected = state.selectedCategory == cat,
                                            onClick = { viewModel.setCategory(cat) },
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(18.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(content)
                                        .lightClickable { viewModel.startRound() }
                                        .padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Start Round",
                                        color = bg,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }

                        ImposterPhase.PASS_TO_PLAYER -> {
                            val playerNum = state.revealPlayerIndex + 1
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 22.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LightText(
                                    text = "PLAYER $playerNum OF ${state.playerCount}",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LightText(
                                    text = "Pass to Player $playerNum",
                                    variant = LightTextVariant.Heading,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LightText(
                                    text = "Make sure nobody else is looking.",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(26.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(content)
                                        .lightClickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.showRole()
                                        }
                                        .padding(vertical = 16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Tap to Peek",
                                        color = bg,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        ImposterPhase.SHOW_ROLE -> {
                            val playerNum = state.revealPlayerIndex + 1
                            val isImposter = state.revealPlayerIndex in state.imposterIndices
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 22.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LightText(
                                    text = "PLAYER $playerNum",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(2.dp, content, RoundedCornerShape(12.dp))
                                        .padding(vertical = 24.dp, horizontal = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    if (isImposter) {
                                        Text(
                                            text = "IMPOSTER",
                                            color = content,
                                            fontSize = 28.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        LightText(
                                            text = if (state.showCategoryHint) {
                                                "Category hint: ${state.secretCategory}"
                                            } else {
                                                "Blend in and guess the word!"
                                            },
                                            variant = LightTextVariant.Detail,
                                            lighten = true,
                                        )
                                    } else {
                                        LightText(
                                            text = "SECRET WORD · ${state.secretCategory.uppercase()}",
                                            variant = LightTextVariant.Superfine,
                                            lighten = true,
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = state.secretWord,
                                            color = content,
                                            fontSize = 28.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(24.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(content)
                                        .lightClickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.hideAndAdvance()
                                        }
                                        .padding(vertical = 15.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val isLast = state.revealPlayerIndex == state.playerCount - 1
                                    Text(
                                        text = if (isLast) "Hide & Start Discussion" else "Hide & Pass Next",
                                        color = bg,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        ImposterPhase.DISCUSS -> {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                            ) {
                                Spacer(modifier = Modifier.height(8.dp))
                                LightText(
                                    text = "Player ${state.starterPlayerIndex + 1} gives the first clue!",
                                    variant = LightTextVariant.Subheading,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                LightText(
                                    text = "Go around giving 1-word clues. Tap a player to mark them voted out.",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(14.dp))

                                FlowRow(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    maxItemsInEachRow = 2,
                                ) {
                                    for (idx in 0 until state.playerCount) {
                                        val eliminated = idx in state.eliminatedIndices
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.47f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(
                                                    1.dp,
                                                    if (eliminated) content.copy(alpha = 0.25f) else content.copy(alpha = 0.7f),
                                                    RoundedCornerShape(8.dp),
                                                )
                                                .lightClickable { viewModel.toggleEliminated(idx) }
                                                .padding(vertical = 12.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "Player ${idx + 1}",
                                                color = if (eliminated) content.copy(alpha = 0.38f) else content,
                                                fontSize = 16.sp,
                                                textDecoration = if (eliminated) TextDecoration.LineThrough else TextDecoration.None,
                                            )
                                        }
                                    }
                                }

                                PnpFooterControls(
                                    leftLabel = "Setup",
                                    onLeftClick = { viewModel.backToSetup() },
                                    rightLabel = "Reveal Imposter",
                                    onRightClick = { viewModel.revealImposter() },
                                )
                            }
                        }

                        ImposterPhase.REVEALED -> {
                            val imposterNames = state.imposterIndices.joinToString(" & ") { "Player ${it + 1}" }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 22.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LightText(
                                    text = if (state.imposterIndices.size > 1) "THE IMPOSTERS WERE" else "THE IMPOSTER WAS",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = imposterNames,
                                    color = content,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                LightText(
                                    text = "SECRET WORD (${state.secretCategory})",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                LightText(
                                    text = state.secretWord,
                                    variant = LightTextVariant.Heading,
                                )
                                Spacer(modifier = Modifier.height(26.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    PnpActionPill(
                                        label = "Setup",
                                        onClick = { viewModel.backToSetup() },
                                        modifier = Modifier.weight(1f),
                                    )
                                    PnpActionPill(
                                        label = "Next Round",
                                        selected = true,
                                        onClick = { viewModel.startRound() },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
