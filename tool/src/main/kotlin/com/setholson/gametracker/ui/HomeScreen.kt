package com.setholson.gametracker.ui

import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.setholson.gametracker.data.GameRepository
import com.setholson.gametracker.db.GameDatabase
import com.setholson.gametracker.model.MoodSwingsState
import com.setholson.gametracker.model.MtgTableState
import com.setholson.gametracker.model.QuickGameShortcut
import com.setholson.gametracker.model.QuickGameTargetKind
import com.setholson.gametracker.model.SavedScoreboardSession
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

    private val _quickRow1 = MutableStateFlow(
        QuickGameShortcut.resolve(null, QuickGameShortcut.DEFAULT_SLOT_1_ID)
    )
    val quickRow1: StateFlow<QuickGameShortcut> = _quickRow1.asStateFlow()

    private val _quickRow2 = MutableStateFlow(
        QuickGameShortcut.resolve(null, QuickGameShortcut.DEFAULT_SLOT_2_ID)
    )
    val quickRow2: StateFlow<QuickGameShortcut> = _quickRow2.asStateFlow()

    private var appliedDefaultOledDark = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        if (!appliedDefaultOledDark) {
            appliedDefaultOledDark = true
            LightThemeController.setDarkTheme()
        }
        viewModelScope.launch {
            _savedMtg.value = repository.loadMtgState()
            _savedMoodSwings.value = repository.loadMoodSwingsState()
            val sessions = repository.listScoreboardSessions()
            _latestScoreboard.value = sessions.firstOrNull { s ->
                !s.isFinished && (s.rolls.isNotEmpty() || s.state.players.any { it.score != 0 })
            }
            _quickRow1.value = repository.loadQuickRowShortcut(1)
            _quickRow2.value = repository.loadQuickRowShortcut(2)
        }
    }
}

@InitialScreen
class HomeScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, HomeViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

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
        val quickRow1 by viewModel.quickRow1.collectAsState()
        val quickRow2 by viewModel.quickRow2.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val haptic = LocalHapticFeedback.current

        val activeMtg = savedMtg?.takeIf { m ->
            m.players.any { it.life != m.startingLife }
        }
        val activeMoodSwings = savedMoodSwings?.takeIf { ms ->
            ms.winnerId == null && (ms.roundNumber > 1 || ms.players.any { it.currentRoundScore > 0 })
        }

        var wheelModeActive by remember { mutableStateOf(false) }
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
            wheelModeActive = false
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
                if (wheelModeActive) wheelModeActive = false
            },
            onTripleClick = {
                if (wheelModeActive) {
                    wheelModeActive = false
                } else {
                    wheelIndex = 0
                    wheelModeActive = true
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

                    // Exact 7-row, zero-scroll clean-line Home matching Gospel Library / E-Reader / Journal
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = sidePad),
                    ) {
                        // Row 1: Return to Game (if active) OR Start Game (opens quick game list)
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

                        // Row 5: More Games
                        HomeCompactRow(
                            topKicker = null,
                            title = "More Games",
                            subtitle = null,
                            trailing = "All games \u2192",
                            onClick = {
                                navigateTo(screenFactory = { act -> OtherGamesScreen(act) })
                            },
                            modifier = Modifier.weight(1f),
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                        // Row 6: Chess Clock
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
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                        // Row 7: More
                        HomeCompactRow(
                            topKicker = null,
                            title = "More",
                            subtitle = null,
                            trailing = "Rulings · Dice · Quick Rows",
                            onClick = {
                                navigateTo(screenFactory = { act -> MoreToolsScreen(act) })
                            },
                            modifier = Modifier.weight(1f),
                        )

                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }

                if (wheelModeActive) {
                    WheelModeScaffold(
                        title = "Game Tracker",
                        stepHint = "WHEEL MODE · LAUNCH GAME",
                        items = wheelItems,
                        selectedIndex = wheelIndex,
                        onSelectIndex = { wheelIndex = it },
                        onActivate = { activateWheelItem(it) },
                        onBack = { wheelModeActive = false },
                        onExit = { wheelModeActive = false },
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
