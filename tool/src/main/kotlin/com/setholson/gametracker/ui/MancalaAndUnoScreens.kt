package com.setholson.gametracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.alpha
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
import com.setholson.gametracker.games.MancalaEngine
import com.setholson.gametracker.games.MancalaGameState
import com.setholson.gametracker.games.UnoCard
import com.setholson.gametracker.games.UnoColor
import com.setholson.gametracker.games.UnoEngine
import com.setholson.gametracker.games.UnoGameState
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
// MANCALA (2P Pass & Play — Portrait Vertical Tabletop Board)
// =============================================================================

class MancalaViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(MancalaGameState())
    val state: StateFlow<MancalaGameState> = _state.asStateFlow()

    private val undoStack = ArrayDeque<MancalaGameState>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private var loaded = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        if (!loaded) {
            loaded = true
            viewModelScope.launch {
                repository.loadRawState(PassAndPlayStorageKeys.MANCALA)?.let { raw ->
                    runCatching {
                        PassAndPlayStorageKeys.json.decodeFromString<MancalaGameState>(raw)
                    }.getOrNull()?.let { restored ->
                        _state.value = restored
                    }
                }
            }
        }
    }

    fun sowPit(pitIndex: Int) {
        val current = _state.value
        val next = MancalaEngine.sow(current, pitIndex) ?: return
        undoStack.addLast(current)
        while (undoStack.size > 40) undoStack.removeFirst()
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
        val fresh = MancalaGameState()
        _state.value = fresh
        persist(fresh)
    }

    private fun persist(next: MancalaGameState) {
        viewModelScope.launch {
            repository.saveRawState(
                PassAndPlayStorageKeys.MANCALA,
                PassAndPlayStorageKeys.json.encodeToString(next),
            )
        }
    }
}

class MancalaScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, MancalaViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<MancalaViewModel>
        get() = MancalaViewModel::class.java

    override fun createViewModel() = MancalaViewModel(repository)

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
        var confirmNew by remember { mutableStateOf(false) }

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
                        center = LightTopBarCenter.Text("Mancala"),
                    )

                    // Status Banner
                    LightText(
                        text = state.banner,
                        variant = LightTextVariant.Detail,
                        lighten = state.winner == null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                    )

                    // Top: Player 2 Store (Index 13)
                    MancalaStoreBar(
                        label = "PLAYER 2 STORE",
                        count = state.p2Store,
                        isTurn = state.winner == null && state.turn == 2,
                        wasLanded = state.lastLandedPit == 13,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    )

                    // Column headers showing flow direction
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        LightText(
                            text = "P1 PITS  \u2193",
                            variant = LightTextVariant.Superfine,
                            lighten = state.turn != 1,
                        )
                        LightText(
                            text = "\u2191  P2 PITS",
                            variant = LightTextVariant.Superfine,
                            lighten = state.turn != 2,
                        )
                    }

                    // 6 Opposite Pit Rows (Left: P1 0..5 going down; Right: P2 12..7 going up)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        for (row in 0..5) {
                            val p1Idx = row
                            val p2Idx = 12 - row
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                MancalaPitCell(
                                    seeds = state.pits[p1Idx],
                                    playable = MancalaEngine.isPlayablePit(state, p1Idx),
                                    isActiveSide = state.winner == null && state.turn == 1,
                                    highlight = state.lastLandedPit == p1Idx || state.lastMovedPit == p1Idx,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.sowPit(p1Idx)
                                    },
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                                MancalaPitCell(
                                    seeds = state.pits[p2Idx],
                                    playable = MancalaEngine.isPlayablePit(state, p2Idx),
                                    isActiveSide = state.winner == null && state.turn == 2,
                                    highlight = state.lastLandedPit == p2Idx || state.lastMovedPit == p2Idx,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.sowPit(p2Idx)
                                    },
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                            }
                        }
                    }

                    // Bottom: Player 1 Store (Index 6)
                    MancalaStoreBar(
                        label = "PLAYER 1 STORE",
                        count = state.p1Store,
                        isTurn = state.winner == null && state.turn == 1,
                        wasLanded = state.lastLandedPit == 6,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    )

                    PnpFooterControls(
                        leftLabel = "Undo",
                        leftEnabled = canUndo,
                        onLeftClick = { viewModel.undo() },
                        rightLabel = if (confirmNew) "Confirm?" else "New Game",
                        onRightClick = {
                            if (state.lastMovedPit == null || state.winner != null || confirmNew) {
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
private fun MancalaStoreBar(
    label: String,
    count: Int,
    isTurn: Boolean,
    wasLanded: Boolean,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isTurn) content.copy(alpha = 0.14f) else Color.Transparent)
            .border(
                width = if (isTurn || wasLanded) 1.5.dp else 1.dp,
                color = if (isTurn) content else content.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LightText(
                text = label,
                variant = LightTextVariant.Detail,
                lighten = !isTurn,
            )
            if (isTurn) {
                Spacer(modifier = Modifier.width(8.dp))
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
        Text(
            text = count.toString(),
            color = content,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun MancalaPitCell(
    seeds: Int,
    playable: Boolean,
    isActiveSide: Boolean,
    highlight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    val borderColor = when {
        playable -> content
        highlight -> content.copy(alpha = 0.65f)
        isActiveSide -> content.copy(alpha = 0.32f)
        else -> content.copy(alpha = 0.22f)
    }
    val fillColor = when {
        highlight -> content.copy(alpha = 0.18f)
        playable -> content.copy(alpha = 0.08f)
        else -> Color.Transparent
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(fillColor)
            .border(if (playable) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
            .then(if (playable) Modifier.lightClickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = seeds.toString(),
            color = if (seeds > 0) content else content.copy(alpha = 0.3f),
            fontSize = 22.sp,
            fontWeight = if (playable) FontWeight.Bold else FontWeight.Normal,
        )
        // Visual seed dots (up to 8 shown directly)
        val dotCount = seeds.coerceAtMost(8)
        if (dotCount > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(dotCount) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(content.copy(alpha = if (playable) 0.85f else 0.45f)),
                    )
                }
                if (seeds > 8) {
                    Text(
                        text = "+",
                        color = content.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

// =============================================================================
// UNO (2–6P Pass & Play with Privacy Handoff Screen)
// =============================================================================

class UnoViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow<UnoGameState?>(null)
    val state: StateFlow<UnoGameState?> = _state.asStateFlow()

    private val _setupPlayers = MutableStateFlow(3)
    val setupPlayers: StateFlow<Int> = _setupPlayers.asStateFlow()

    private var loaded = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        if (!loaded) {
            loaded = true
            viewModelScope.launch {
                repository.loadRawState(PassAndPlayStorageKeys.UNO)?.let { raw ->
                    runCatching {
                        PassAndPlayStorageKeys.json.decodeFromString<UnoGameState>(raw)
                    }.getOrNull()?.let { restored ->
                        // Always re-shield hand on resume so nobody accidentally sees cards!
                        _state.value = if (restored.winnerIndex == null) {
                            restored.copy(awaitingReveal = true)
                        } else {
                            restored
                        }
                        _setupPlayers.value = restored.players.size
                    }
                }
            }
        }
    }

    fun setSetupPlayers(count: Int) {
        _setupPlayers.value = count.coerceIn(2, 6)
    }

    fun startNewGame(playerCount: Int = _setupPlayers.value) {
        val fresh = UnoEngine.newGame(playerCount)
        _setupPlayers.value = playerCount.coerceIn(2, 6)
        _state.value = fresh
        persist(fresh)
    }

    fun backToSetup() {
        _state.value = null
        viewModelScope.launch { repository.deleteRawState(PassAndPlayStorageKeys.UNO) }
    }

    fun revealHand() {
        val cur = _state.value ?: return
        val next = UnoEngine.revealCurrentPlayer(cur)
        _state.value = next
        persist(next)
    }

    fun playCard(cardId: Int) {
        val cur = _state.value ?: return
        val next = UnoEngine.playCard(cur, cardId) ?: return
        _state.value = next
        persist(next)
    }

    fun chooseWildColor(color: UnoColor) {
        val cur = _state.value ?: return
        val next = UnoEngine.chooseWildColor(cur, color) ?: return
        _state.value = next
        persist(next)
    }

    fun cancelWildPicker() {
        val cur = _state.value ?: return
        _state.value = cur.copy(pendingWildCardId = null)
    }

    fun drawCard() {
        val cur = _state.value ?: return
        val next = UnoEngine.drawOne(cur)
        _state.value = next
        persist(next)
    }

    fun passTurn() {
        val cur = _state.value ?: return
        val next = UnoEngine.passAfterDraw(cur)
        _state.value = next
        persist(next)
    }

    fun callUno() {
        val cur = _state.value ?: return
        val next = UnoEngine.callUno(cur)
        _state.value = next
        persist(next)
    }

    fun catchUno() {
        val cur = _state.value ?: return
        val next = UnoEngine.catchForgottenUno(cur)
        _state.value = next
        persist(next)
    }

    private fun persist(next: UnoGameState) {
        viewModelScope.launch {
            repository.saveRawState(
                PassAndPlayStorageKeys.UNO,
                PassAndPlayStorageKeys.json.encodeToString(next),
            )
        }
    }
}

class UnoScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, UnoViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<UnoViewModel>
        get() = UnoViewModel::class.java

    override fun createViewModel() = UnoViewModel(repository)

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
        val setupPlayers by viewModel.setupPlayers.collectAsState()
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
                        center = LightTopBarCenter.Text("Uno"),
                    )

                    val game = state
                    when {
                        game == null -> {
                            // Setup Screen
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LightText(text = "Pass & Play Uno", variant = LightTextVariant.Heading)
                                Spacer(modifier = Modifier.height(6.dp))
                                LightText(
                                    text = "Privacy screen hides hands between turns.",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(22.dp))
                                LightText(text = "PLAYERS", variant = LightTextVariant.Superfine, lighten = true)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    (2..6).forEach { count ->
                                        PnpActionPill(
                                            label = "${count}P",
                                            selected = setupPlayers == count,
                                            onClick = { viewModel.setSetupPlayers(count) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(24.dp))
                                PnpActionPill(
                                    label = "Deal Cards",
                                    selected = true,
                                    onClick = { viewModel.startNewGame(setupPlayers) },
                                    modifier = Modifier.fillMaxWidth().height(46.dp),
                                )
                            }
                        }

                        game.winnerIndex != null -> {
                            // Round Winner Screen
                            val winner = game.players[game.winnerIndex]
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LightText(text = "ROUND WINNER", variant = LightTextVariant.Superfine, lighten = true)
                                Spacer(modifier = Modifier.height(6.dp))
                                LightText(text = winner.name, variant = LightTextVariant.Heading)
                                Spacer(modifier = Modifier.height(6.dp))
                                LightText(
                                    text = "+${game.winningPoints} pts from remaining hands",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(18.dp))
                                game.players.forEach { p ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        LightText(text = p.name, variant = LightTextVariant.Detail)
                                        LightText(
                                            text = if (p.hand.isEmpty()) "Winner" else "${p.hand.size} cards (${p.hand.sumOf { it.value.points }} pts)",
                                            variant = LightTextVariant.Detail,
                                            lighten = p.hand.isNotEmpty(),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(22.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    PnpActionPill(
                                        label = "Players",
                                        onClick = { viewModel.backToSetup() },
                                        modifier = Modifier.weight(1f),
                                    )
                                    PnpActionPill(
                                        label = "Deal Again",
                                        selected = true,
                                        onClick = { viewModel.startNewGame(game.players.size) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        game.awaitingReveal -> {
                            // Privacy Handoff Screen
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 22.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LightText(
                                    text = "PASS PHONE TO",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                LightText(
                                    text = game.currentPlayer.name,
                                    variant = LightTextVariant.Heading,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                LightText(
                                    text = game.lastAction,
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                LightText(
                                    text = "Top: ${game.activeColor.symbol} ${game.activeColor.label} ${game.topDiscard.value.shortLabel}  ·  ${game.currentPlayer.hand.size} cards",
                                    variant = LightTextVariant.Detail,
                                )
                                Spacer(modifier = Modifier.height(26.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(content)
                                        .lightClickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.revealHand()
                                        }
                                        .padding(vertical = 16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Tap to Show Hand",
                                        color = bg,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                                PnpActionPill(
                                    label = "New Setup",
                                    onClick = { viewModel.backToSetup() },
                                )
                            }
                        }

                        else -> {
                            // Active Player Turn
                            val curPlayer = game.currentPlayer
                            val dirArrow = if (game.direction == 1) "\u21BB" else "\u21BA"

                            // Opponents / Turn Order Strip
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LightText(text = dirArrow, variant = LightTextVariant.Detail)
                                game.players.forEachIndexed { idx, p ->
                                    val isCur = idx == game.currentPlayerIndex
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (isCur) content else Color.Transparent)
                                            .border(
                                                1.dp,
                                                if (isCur) content else content.copy(alpha = 0.28f),
                                                RoundedCornerShape(5.dp),
                                            )
                                            .padding(vertical = 3.dp, horizontal = 3.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "P${p.id}:${p.hand.size}",
                                            color = if (isCur) bg else content,
                                            fontSize = 11.sp,
                                            fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            // Center Play Table: Draw Pile + Active Top Discard
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Draw Pile Card
                                val canDraw = game.drawnCardIdThisTurn == null
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(92.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (canDraw) content.copy(alpha = 0.08f) else Color.Transparent)
                                        .border(
                                            width = if (canDraw) 1.5.dp else 1.dp,
                                            color = if (canDraw) content else content.copy(alpha = 0.25f),
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .then(
                                            if (canDraw) {
                                                Modifier.lightClickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    viewModel.drawCard()
                                                }
                                            } else Modifier,
                                        ),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = if (canDraw) "DRAW" else "DRAWN",
                                        color = if (canDraw) content else content.copy(alpha = 0.4f),
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    LightText(
                                        text = "${game.drawPile.size} left",
                                        variant = LightTextVariant.Superfine,
                                        lighten = true,
                                    )
                                }

                                // Top Discard Card
                                UnoTableCard(
                                    card = game.topDiscard,
                                    activeColor = game.activeColor,
                                    modifier = Modifier
                                        .weight(1.35f)
                                        .height(92.dp),
                                )
                            }

                            // Status & Special Actions Row (UNO shout, Catch UNO, Pass after draw)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LightText(
                                    text = game.lastAction,
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                    modifier = Modifier.weight(1f),
                                )
                                if (game.vulnerableUnoPlayerId != null && game.vulnerableUnoPlayerId != curPlayer.id) {
                                    PnpActionPill(
                                        label = "Catch UNO +2",
                                        selected = true,
                                        onClick = { viewModel.catchUno() },
                                    )
                                }
                                if (curPlayer.hand.size <= 2 && !curPlayer.calledUno) {
                                    PnpActionPill(
                                        label = "UNO!",
                                        selected = true,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            viewModel.callUno()
                                        },
                                    )
                                }
                                if (game.drawnCardIdThisTurn != null) {
                                    PnpActionPill(
                                        label = "Pass",
                                        onClick = { viewModel.passTurn() },
                                    )
                                }
                            }

                            // Current Player's Hand (Scrollable Grid)
                            LightScrollView(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp),
                            ) {
                                Spacer(modifier = Modifier.height(6.dp))
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    maxItemsInEachRow = 4,
                                ) {
                                    val sortedHand = curPlayer.hand.sortedWith(
                                        compareBy<UnoCard> { it.color.ordinal }.thenBy { it.value.ordinal },
                                    )
                                    sortedHand.forEach { card ->
                                        val playable = UnoEngine.canPlayCard(game, card)
                                        UnoHandCardChip(
                                            card = card,
                                            playable = playable,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                viewModel.playCard(card.id)
                                            },
                                            modifier = Modifier.width(74.dp),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                        }
                    }
                }

                // Wild Color Picker Overlay
                if (state?.pendingWildCardId != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(bg.copy(alpha = 0.90f))
                            .lightClickable { viewModel.cancelWildPicker() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth(0.84f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .border(1.5.dp, content, RoundedCornerShape(10.dp))
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LightText(text = "Choose Color", variant = LightTextVariant.Subheading)
                            Spacer(modifier = Modifier.height(12.dp))
                            val pairs = listOf(
                                UnoColor.RED to UnoColor.BLUE,
                                UnoColor.GREEN to UnoColor.YELLOW,
                            )
                            pairs.forEach { (c1, c2) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    listOf(c1, c2).forEach { color ->
                                        val accent = unoColorAccent(color, content)
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(accent.copy(alpha = 0.16f))
                                                .border(2.dp, accent, RoundedCornerShape(8.dp))
                                                .lightClickable { viewModel.chooseWildColor(color) }
                                                .padding(vertical = 14.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "${color.symbol} ${color.label}",
                                                color = content,
                                                fontSize = 15.sp,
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
}

private fun unoColorAccent(color: UnoColor, fallback: Color): Color = when (color) {
    UnoColor.RED -> Color(0xFFFF5A5F)
    UnoColor.BLUE -> Color(0xFF4DA3FF)
    UnoColor.GREEN -> Color(0xFF4CD97B)
    UnoColor.YELLOW -> Color(0xFFFFD447)
    UnoColor.WILD -> fallback
}

@Composable
private fun UnoTableCard(
    card: UnoCard,
    activeColor: UnoColor,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    val accent = unoColorAccent(activeColor, content)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.18f))
            .border(2.dp, accent, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "${activeColor.symbol} ${activeColor.label.uppercase()}",
            color = accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = card.value.shortLabel,
            color = content,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "TOP CARD",
            color = content.copy(alpha = 0.55f),
            fontSize = 10.sp,
        )
    }
}

@Composable
private fun UnoHandCardChip(
    card: UnoCard,
    playable: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    val accent = unoColorAccent(card.color, content)

    Column(
        modifier = modifier
            .height(82.dp)
            .alpha(if (playable) 1f else 0.36f)
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = if (playable) 0.18f else 0.06f))
            .border(
                width = if (playable) 2.dp else 1.dp,
                color = if (playable) accent else content.copy(alpha = 0.35f),
                shape = RoundedCornerShape(8.dp),
            )
            .then(if (playable) Modifier.lightClickable(onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "${card.color.symbol} ${card.color.badge}",
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = card.value.shortLabel,
            color = content,
            fontSize = if (card.value.shortLabel.length > 2) 15.sp else 24.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = if (playable) "PLAY" else "",
            color = content.copy(alpha = 0.7f),
            fontSize = 9.sp,
            maxLines = 1,
        )
    }
}
