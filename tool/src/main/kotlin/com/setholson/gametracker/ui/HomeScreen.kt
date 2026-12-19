package com.setholson.gametracker.ui

import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.setholson.gametracker.GameTrackerEntryPoint
import com.setholson.gametracker.data.GameRepository
import com.setholson.gametracker.data.GameTrackerBackup
import com.setholson.gametracker.data.GameTrackerBackupMirrorStatus
import com.setholson.gametracker.db.GameDatabase
import com.setholson.gametracker.model.MoodSwingsState
import com.setholson.gametracker.model.MtgTableState
import com.setholson.gametracker.model.QuickGameShortcut
import com.setholson.gametracker.model.QuickGameTargetKind
import com.setholson.gametracker.model.SavedScoreboardSession
import com.setholson.gametracker.model.ScoreboardPreset
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class HomeViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _savedMtg = MutableStateFlow<MtgTableState?>(null)
    val savedMtg: StateFlow<MtgTableState?> = _savedMtg.asStateFlow()

    private val _savedMoodSwings = MutableStateFlow<MoodSwingsState?>(null)
    val savedMoodSwings: StateFlow<MoodSwingsState?> = _savedMoodSwings.asStateFlow()

    private val _latestScoreboard = MutableStateFlow<SavedScoreboardSession?>(null)
    val latestScoreboard: StateFlow<SavedScoreboardSession?> = _latestScoreboard.asStateFlow()

    private val _resumableSessions = MutableStateFlow<List<SavedScoreboardSession>>(emptyList())
    val resumableSessions: StateFlow<List<SavedScoreboardSession>> = _resumableSessions.asStateFlow()

    private val _cachedCardCount = MutableStateFlow(0)
    val cachedCardCount: StateFlow<Int> = _cachedCardCount.asStateFlow()

    private val _totalLoggedRolls = MutableStateFlow(0)
    val totalLoggedRolls: StateFlow<Int> = _totalLoggedRolls.asStateFlow()

    private val _savedGameCount = MutableStateFlow(0)
    val savedGameCount: StateFlow<Int> = _savedGameCount.asStateFlow()

    private val _quickRow1 = MutableStateFlow(
        QuickGameShortcut.resolve(null, QuickGameShortcut.DEFAULT_SLOT_1_ID)
    )
    val quickRow1: StateFlow<QuickGameShortcut> = _quickRow1.asStateFlow()

    private val _quickRow2 = MutableStateFlow(
        QuickGameShortcut.resolve(null, QuickGameShortcut.DEFAULT_SLOT_2_ID)
    )
    val quickRow2: StateFlow<QuickGameShortcut> = _quickRow2.asStateFlow()

    private val _backupStatus = MutableStateFlow(GameTrackerBackupMirrorStatus())
    val backupStatus: StateFlow<GameTrackerBackupMirrorStatus> = _backupStatus.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private var appliedDefaultOledDark = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        if (!appliedDefaultOledDark) {
            appliedDefaultOledDark = true
            LightThemeController.setDarkTheme()
        }
        viewModelScope.launch {
            refreshLoadedState()
            syncDashboardBackupInternal(silent = true)
        }
    }

    fun onDashboardDataUpdated() {
        viewModelScope.launch {
            syncDashboardBackupInternal(silent = true)
        }
    }

    fun syncDashboardBackup() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            syncDashboardBackupInternal(silent = false)
        }
    }

    private suspend fun syncDashboardBackupInternal(silent: Boolean) {
        _isSyncing.value = true
        try {
            val result = GameTrackerBackup.syncWithDashboard(repository)
            refreshLoadedState()
            _backupStatus.value = GameTrackerBackup.getMirrorStatus(repository)
            if (result.hasChanges) {
                _syncMessage.value = result.summaryText()
            } else if (!silent) {
                _syncMessage.value = "Synced to Light Phone Dashboard"
            }
        } catch (_: Exception) {
            if (!silent) {
                _syncMessage.value = "Dashboard sync failed"
            }
        } finally {
            _isSyncing.value = false
        }
    }

    private suspend fun refreshLoadedState() {
        _savedMtg.value = repository.loadMtgState()
        _savedMoodSwings.value = repository.loadMoodSwingsState()
        val sessions = repository.listScoreboardSessions()
        val activeSessions = sessions.filter { s ->
            !s.isFinished && (s.rolls.isNotEmpty() || s.state.players.any { it.score != 0 })
        }
        _resumableSessions.value = activeSessions
        _latestScoreboard.value = activeSessions.firstOrNull()
        _savedGameCount.value = sessions.size
        _totalLoggedRolls.value = sessions.sumOf { it.rolls.size }
        _cachedCardCount.value = repository.getAllCachedCardsCountSync()
        _quickRow1.value = repository.loadQuickRowShortcut(1)
        _quickRow2.value = repository.loadQuickRowShortcut(2)
        _backupStatus.value = GameTrackerBackup.getMirrorStatus(repository)
    }

    fun toggleTheme() {
        if (LightThemeController.isDarkTheme) {
            LightThemeController.setLightTheme()
        } else {
            LightThemeController.setDarkTheme()
        }
    }
}

@InitialScreen
class HomeScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, HomeViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance(
        dbProvider = {
            lightContext.buildDatabase(
                GameDatabase::class.java,
                GameRepository.DATABASE_NAME,
            ) {
                fallbackToDestructiveMigration(true)
            }
        },
        filesDir = lightContext.filesDir,
    )

    override val viewModelClass: Class<HomeViewModel>
        get() = HomeViewModel::class.java

    private val isForegroundFlow = MutableStateFlow(true)
    private val wheelBridge = WheelHardwareBridge()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (wheelBridge.onKeyDown(keyCode, event)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
        if (wheelBridge.onKeyMultiple(keyCode, repeatCount)) return true
        return super.onKeyMultiple(keyCode, repeatCount, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (wheelBridge.onKeyUp(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    override fun createViewModel() = HomeViewModel(repository)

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

    private fun openQuickShortcut(shortcut: QuickGameShortcut) {
        when (shortcut.kind) {
            QuickGameTargetKind.MOOD_SWINGS -> {
                navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
            }
            QuickGameTargetKind.SCOREBOARD_PRESET -> {
                val preset = shortcut.preset ?: return
                navigateTo(screenFactory = { act -> ScoreboardScreen(act, initialPreset = preset) })
            }
            QuickGameTargetKind.DICE_COIN -> {
                navigateTo(screenFactory = { act -> DiceCoinScreen(act) })
            }
            QuickGameTargetKind.MTG_RULINGS -> {
                navigateTo(screenFactory = { act -> MtgRulingsScreen(act) })
            }
        }
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val savedMtg by viewModel.savedMtg.collectAsState()
        val savedMoodSwings by viewModel.savedMoodSwings.collectAsState()
        val latestScoreboard by viewModel.latestScoreboard.collectAsState()
        val resumableSessions by viewModel.resumableSessions.collectAsState()
        val cachedCardCount by viewModel.cachedCardCount.collectAsState()
        val totalLoggedRolls by viewModel.totalLoggedRolls.collectAsState()
        val savedGameCount by viewModel.savedGameCount.collectAsState()
        val quickRow1 by viewModel.quickRow1.collectAsState()
        val quickRow2 by viewModel.quickRow2.collectAsState()
        val backupStatus by viewModel.backupStatus.collectAsState()
        val syncMessage by viewModel.syncMessage.collectAsState()
        val isSyncing by viewModel.isSyncing.collectAsState()
        val usbUpdateCount by GameTrackerEntryPoint.usbUpdateCount.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val isDark = LightThemeController.isDarkTheme
        val haptic = LocalHapticFeedback.current

        LaunchedEffect(usbUpdateCount) {
            if (usbUpdateCount > 0L) {
                viewModel.onDashboardDataUpdated()
            }
        }

        val activeMtg = savedMtg?.takeIf { m ->
            m.players.any { it.life != m.startingLife }
        }
        val activeMoodSwings = savedMoodSwings?.takeIf { ms ->
            ms.winnerId == null && (ms.roundNumber > 1 || ms.players.any { it.currentRoundScore > 0 })
        }

        val orderedPresets = remember {
            buildList {
                add(ScoreboardPreset.CATAN)
                add(ScoreboardPreset.NERTZ)
                add(ScoreboardPreset.TICKET_TO_RIDE)
                add(ScoreboardPreset.YAHTZEE)
                ScoreboardPreset.entries.forEach { p ->
                    if (p !in this && p != ScoreboardPreset.FREE) add(p)
                }
                add(ScoreboardPreset.FREE)
            }
        }
        val extraSavedSessions = remember(resumableSessions, latestScoreboard) {
            resumableSessions.filterNot { it.id == latestScoreboard?.id }.take(4)
        }

        val homeScrollState = rememberScrollState()
        val coroutineScope = rememberCoroutineScope()
        val density = LocalDensity.current

        val wheelModeActive by WheelModeSession.active.collectAsState()
        var wheelIndex by remember { mutableIntStateOf(0) }

        LaunchedEffect(wheelModeActive) {
            wheelBridge.captureTurns = wheelModeActive
        }

        val wheelItems = remember(latestScoreboard, activeMoodSwings, activeMtg, quickRow1, quickRow2) {
            buildList {
                when {
                    latestScoreboard != null -> add(
                        WheelDialItem("resume_sb", "Resume: ${latestScoreboard!!.gameName}", "Return to active scoreboard", "Live"),
                    )
                    activeMoodSwings != null -> add(
                        WheelDialItem("resume_ms", "Resume: Mood Swings", "Round ${activeMoodSwings.roundNumber}", "Live"),
                    )
                    activeMtg != null -> add(
                        WheelDialItem("resume_mtg", "Resume: Magic (${activeMtg.playerCount}P)", "Active life table", "Live"),
                    )
                }
                add(WheelDialItem("start", "Start Game", "Pick any board or card game", "→"))
                add(WheelDialItem("mtg", "Magic", activeMtg?.let { "${it.playerCount}P active" } ?: "2–6P life counter", "→"))
                add(WheelDialItem("q1", quickRow1.title, "Quick Row #1", "→"))
                add(WheelDialItem("q2", quickRow2.title, "Quick Row #2", "→"))
                add(WheelDialItem("more_games", "More Games", "All games & presets", "→"))
                add(WheelDialItem("clock", "Chess Clock", "2-player game timer", "→"))
                add(WheelDialItem("dice", "Dice & Coin", "Virtual dice & coin flip", "→"))
                add(WheelDialItem("rulings", "MTG Rulings", "Search card rules", "→"))
            }
        }

        fun activateWheelItem(item: WheelDialItem) {
            // Stay in Wheel Mode across navigation!
            when (item.id) {
                "resume_sb" -> latestScoreboard?.let { sess ->
                    navigateTo(screenFactory = { act -> ScoreboardScreen(act, initialSessionId = sess.id) })
                }
                "resume_ms" -> navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
                "resume_mtg", "mtg" -> navigateTo(screenFactory = { act -> MtgTrackerScreen(act, null, null) })
                "start" -> navigateTo(screenFactory = { act -> StartGameScreen(act) })
                "q1" -> openQuickShortcut(quickRow1)
                "q2" -> openQuickShortcut(quickRow2)
                "more_games" -> navigateTo(screenFactory = { act -> OtherGamesScreen(act) })
                "clock" -> navigateTo(screenFactory = { act -> ChessClockScreen(act) })
                "dice" -> navigateTo(screenFactory = { act -> DiceCoinScreen(act) })
                "rulings" -> navigateTo(screenFactory = { act -> MtgRulingsScreen(act) })
            }
        }

        WheelGestureEffect(
            bridge = wheelBridge,
            onTurnUp = {
                if (wheelModeActive && wheelItems.isNotEmpty()) {
                    wheelIndex = (wheelIndex - 1).coerceAtLeast(0)
                }
            },
            onTurnDown = {
                if (wheelModeActive && wheelItems.isNotEmpty()) {
                    wheelIndex = (wheelIndex + 1).coerceAtMost(wheelItems.lastIndex)
                }
            },
            onSingleClick = {
                if (wheelModeActive && wheelItems.isNotEmpty()) {
                    activateWheelItem(wheelItems[wheelIndex.coerceIn(0, wheelItems.lastIndex)])
                }
            },
            onDoubleClick = {
                if (WheelModeSession.toggle()) {
                    wheelIndex = 0
                }
            },
        )

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val dividerColor = content.copy(alpha = 0.16f)
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        isForeground = isForeground,
                        center = LightTopBarCenter.Text("Game Tracker"),
                        modifier = Modifier.padding(bottom = 2.dp),
                    )

                    // Hybrid Home: pinned 5-row top screen above the fold + subtle peek divider +
                    // direct smooth scroll straight into all games, presets, tools & settings.
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        val peekHeight = 40.dp
                        val aboveFoldHeight = (maxHeight - peekHeight).coerceAtLeast(240.dp)
                        val scrollToAllPx = with(density) { aboveFoldHeight.roundToPx() }
                        val showScrollCue by remember(scrollToAllPx) {
                            derivedStateOf { homeScrollState.value < scrollToAllPx / 2 }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(homeScrollState)
                                .padding(horizontal = sidePad),
                        ) {
                            // Top Screen (5 crisp weighted rows — zero scroll needed for daily play)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(aboveFoldHeight),
                            ) {
                                // Row 1: Return to Game (if active) OR Start Game
                                when {
                                    latestScoreboard != null -> {
                                        val sess = latestScoreboard!!
                                        val summary = sess.state.players.joinToString(" · ") {
                                            "${it.name.take(7)} ${it.score}"
                                        }
                                        HomeCompactRow(
                                            topKicker = "RETURN TO GAME",
                                            title = sess.gameName,
                                            subtitle = summary,
                                            trailing = "\u2192",
                                            onClick = {
                                                navigateTo(screenFactory = { act ->
                                                    ScoreboardScreen(act, initialSessionId = sess.id)
                                                })
                                            },
                                            modifier = Modifier.weight(1.1f),
                                        )
                                    }
                                    activeMoodSwings != null -> {
                                        val summary = activeMoodSwings.players.joinToString(" · ") {
                                            "${it.name.take(8)} ${it.roundWins}W"
                                        }
                                        HomeCompactRow(
                                            topKicker = "RETURN TO GAME · R${activeMoodSwings.roundNumber}",
                                            title = "Mood Swings",
                                            subtitle = summary,
                                            trailing = "\u2192",
                                            onClick = {
                                                navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
                                            },
                                            modifier = Modifier.weight(1.1f),
                                        )
                                    }
                                    activeMtg != null -> {
                                        val summary = activeMtg.players.joinToString(" · ") {
                                            "${it.name.take(7)} ${it.life}"
                                        }
                                        HomeCompactRow(
                                            topKicker = "RETURN TO GAME",
                                            title = "Magic (${activeMtg.playerCount}P)",
                                            subtitle = summary,
                                            trailing = "\u2192",
                                            onClick = {
                                                navigateTo(screenFactory = { act ->
                                                    MtgTrackerScreen(act, presetPlayers = null, presetLife = null)
                                                })
                                            },
                                            modifier = Modifier.weight(1.1f),
                                        )
                                    }
                                    else -> {
                                        HomeCompactRow(
                                            topKicker = null,
                                            title = "Start Game",
                                            subtitle = null,
                                            trailing = "Pick a game \u2192",
                                            onClick = {
                                                navigateTo(screenFactory = { act -> StartGameScreen(act) })
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                                // Row 2: Magic
                                val magicTrailing = activeMtg?.let { "${it.playerCount}P active" } ?: "2–6P life"
                                HomeCompactRow(
                                    topKicker = null,
                                    title = "Magic",
                                    subtitle = null,
                                    trailing = magicTrailing,
                                    onClick = {
                                        navigateTo(screenFactory = { act ->
                                            MtgTrackerScreen(act, presetPlayers = null, presetLife = null)
                                        })
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                                // Row 3: Wildcard Quick Row #1 (tap to play, hold to customize)
                                HomeCompactRow(
                                    topKicker = null,
                                    title = quickRow1.title,
                                    subtitle = null,
                                    trailing = "Hold to edit",
                                    onClick = { openQuickShortcut(quickRow1) },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        navigateTo(screenFactory = { act ->
                                            QuickRowPickerScreen(act, slot = 1)
                                        })
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                                // Row 4: Wildcard Quick Row #2 (tap to play, hold to customize)
                                HomeCompactRow(
                                    topKicker = null,
                                    title = quickRow2.title,
                                    subtitle = null,
                                    trailing = "Hold to edit",
                                    onClick = { openQuickShortcut(quickRow2) },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        navigateTo(screenFactory = { act ->
                                            QuickRowPickerScreen(act, slot = 2)
                                        })
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                                // Row 5: Chess Clock
                                HomeCompactRow(
                                    topKicker = null,
                                    title = "Chess Clock",
                                    subtitle = null,
                                    trailing = "2P timer",
                                    onClick = {
                                        navigateTo(screenFactory = { act -> ChessClockScreen(act) })
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            // Subtle Peek Divider & Cue at bottom edge of screen 1
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = content.copy(alpha = 0.32f),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(peekHeight)
                                    .lightClickable {
                                        coroutineScope.launch {
                                            homeScrollState.animateScrollTo(scrollToAllPx)
                                        }
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                LightText(
                                    text = "ALL GAMES & TOOLS",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                )
                                LightText(
                                    text = if (showScrollCue) "Scroll ↓" else "Presets · Dice · Rulings",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                )
                            }

                            // Extra active saved sessions (if more than one live game)
                            if (extraSavedSessions.isNotEmpty()) {
                                LightText(
                                    text = "SAVED GAMES",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                )
                                extraSavedSessions.forEachIndexed { idx, sess ->
                                    val scores = sess.state.players.joinToString(" · ") {
                                        "${it.name.take(7)} ${it.score}"
                                    }
                                    HubRow(
                                        title = sess.gameName,
                                        subtitle = scores,
                                        badge = "Resume",
                                        onClick = {
                                            navigateTo(screenFactory = { act ->
                                                ScoreboardScreen(act, initialSessionId = sess.id)
                                            })
                                        },
                                    )
                                    if (idx < extraSavedSessions.lastIndex) {
                                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                                    }
                                }
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = content.copy(alpha = 0.24f),
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }

                            // ALL GAMES (Mood Swings + every scoreboard preset, 1 tap to launch)
                            LightText(
                                text = "GAMES",
                                variant = LightTextVariant.Superfine,
                                lighten = true,
                                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                            )
                            HubRow(
                                title = "Mood Swings",
                                subtitle = if (activeMoodSwings != null) {
                                    activeMoodSwings.players.joinToString(" · ") {
                                        "${it.name.take(8)} ${it.roundWins}W"
                                    }
                                } else {
                                    "2–4P or 2v2 · First to 3 rounds"
                                },
                                badge = activeMoodSwings?.let { "R${it.roundNumber}" },
                                onClick = {
                                    navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            orderedPresets.forEachIndexed { idx, preset ->
                                val note = buildList {
                                    preset.targetScore?.let { add("Goal $it") }
                                    if (preset.lowestWins) add("Low wins")
                                    add(preset.defaultDice.label)
                                    if (preset.bonuses.isNotEmpty()) {
                                        add(preset.bonuses.joinToString(", ") { it.shortBadge })
                                    }
                                }.joinToString(" · ")

                                HubRow(
                                    title = preset.label,
                                    subtitle = note,
                                    onClick = {
                                        navigateTo(screenFactory = { act ->
                                            ScoreboardScreen(act, initialPreset = preset)
                                        })
                                    },
                                )
                                if (idx < orderedPresets.lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                                }
                            }

                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = content.copy(alpha = 0.24f),
                                modifier = Modifier.padding(top = 4.dp),
                            )

                            // TOOLS & SETTINGS (everything previously in MoreToolsScreen)
                            LightText(
                                text = "TOOLS & SETTINGS",
                                variant = LightTextVariant.Superfine,
                                lighten = true,
                                modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                            )
                            HubRow(
                                title = "MTG Card & Rulings",
                                subtitle = if (cachedCardCount > 0) {
                                    "Oracle text, interactions & rules ($cachedCardCount cached)"
                                } else {
                                    "Oracle text, interactions & offline rules guide"
                                },
                                onClick = {
                                    navigateTo(screenFactory = { act -> MtgRulingsScreen(act) })
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            HubRow(
                                title = "Dice, Coin & First Player",
                                subtitle = "Coin flip, D4–D20 & turn order",
                                onClick = {
                                    navigateTo(screenFactory = { act -> DiceCoinScreen(act) })
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            val statsSubtitle = if (totalLoggedRolls > 0) {
                                "$totalLoggedRolls rolls across $savedGameCount saved ${if (savedGameCount == 1) "game" else "games"}"
                            } else {
                                "Roll charts, graphs & multi-game history"
                            }
                            HubRow(
                                title = "Roll Stats History",
                                subtitle = statsSubtitle,
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        ScoreboardScreen(act, initialOverlay = ScoreboardOverlay.STATS_COMBINE)
                                    })
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            HubRow(
                                title = "Quick Row 1",
                                subtitle = quickRow1.title,
                                badge = "Edit",
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        QuickRowPickerScreen(act, slot = 1)
                                    })
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            HubRow(
                                title = "Quick Row 2",
                                subtitle = quickRow2.title,
                                badge = "Edit",
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        QuickRowPickerScreen(act, slot = 2)
                                    })
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            HubRow(
                                title = "Display",
                                subtitle = if (isDark) "OLED Dark (Battery Saver)" else "Light Mode",
                                badge = if (isDark) "Dark" else "Light",
                                onClick = { viewModel.toggleTheme() },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            val syncTimeLabel = remember(backupStatus.lastSyncedEpochMs) {
                                backupStatus.lastSyncedEpochMs?.let { ts ->
                                    java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.US)
                                        .format(java.util.Date(ts))
                                }
                            }
                            val dashboardSubtitle = when {
                                isSyncing -> "Syncing games & roll history…"
                                backupStatus.hasPendingImport -> "Import ready · ${backupStatus.countsSummary()}"
                                syncTimeLabel != null -> "${backupStatus.countsSummary()} · Synced $syncTimeLabel"
                                else -> "Auto-synced to LightOS Cloud & Dashboard"
                            }
                            HubRow(
                                title = "Light Phone Dashboard",
                                subtitle = dashboardSubtitle,
                                badge = when {
                                    isSyncing -> "Syncing"
                                    backupStatus.hasPendingImport -> "Import"
                                    else -> "Sync"
                                },
                                onClick = { viewModel.syncDashboardBackup() },
                            )
                            if (!syncMessage.isNullOrBlank()) {
                                LightText(
                                    text = syncMessage.orEmpty(),
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                    modifier = Modifier.padding(bottom = 6.dp),
                                )
                            } else {
                                LightText(
                                    text = "Back up or restore saved games, dice stats & MTG cache via Light Phone Dashboard.",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                    modifier = Modifier.padding(bottom = 6.dp),
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                }

                if (wheelModeActive) {
                    WheelModeScaffold(
                        title = "Game Tracker",
                        stepHint = "WHEEL MODE · 2× TO EXIT",
                        items = wheelItems,
                        selectedIndex = wheelIndex,
                        onSelectIndex = { wheelIndex = it },
                        onActivate = { activateWheelItem(it) },
                        onBack = { WheelModeSession.set(false) },
                        onExit = { WheelModeSession.set(false) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeCompactRow(
    title: String,
    topKicker: String?,
    subtitle: String?,
    trailing: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = null,
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    } else {
        Modifier.lightClickable(onClick = onClick)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clickModifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            if (!topKicker.isNullOrBlank()) {
                LightText(
                    text = topKicker,
                    variant = LightTextVariant.Superfine,
                    lighten = true,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LightText(
                text = title,
                variant = LightTextVariant.Paragraph,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                LightText(
                    text = subtitle,
                    variant = LightTextVariant.Superfine,
                    lighten = true,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        if (!trailing.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            LightText(
                text = trailing,
                variant = LightTextVariant.Superfine,
                lighten = true,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
