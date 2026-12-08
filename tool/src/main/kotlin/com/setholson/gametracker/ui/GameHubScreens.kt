package com.setholson.gametracker.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.setholson.gametracker.data.GameRepository
import com.setholson.gametracker.db.GameDatabase
import com.setholson.gametracker.model.MoodSwingsState
import com.setholson.gametracker.model.SavedScoreboardSession
import com.setholson.gametracker.model.ScoreboardPreset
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
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// -----------------------------------------------------------------------------
// Other Games Hub (Mood Swings + All Scoreboard Presets + Saved Games)
// -----------------------------------------------------------------------------

class OtherGamesViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _savedMoodSwings = MutableStateFlow<MoodSwingsState?>(null)
    val savedMoodSwings: StateFlow<MoodSwingsState?> = _savedMoodSwings.asStateFlow()

    private val _savedSessions = MutableStateFlow<List<SavedScoreboardSession>>(emptyList())
    val savedSessions: StateFlow<List<SavedScoreboardSession>> = _savedSessions.asStateFlow()

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _savedMoodSwings.value = repository.loadMoodSwingsState()
            _savedSessions.value = repository.listScoreboardSessions()
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            repository.deleteScoreboardSession(sessionId)
            _savedSessions.value = _savedSessions.value.filterNot { it.id == sessionId }
        }
    }
}

class OtherGamesScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, OtherGamesViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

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

    override val viewModelClass: Class<OtherGamesViewModel>
        get() = OtherGamesViewModel::class.java

    override fun createViewModel() = OtherGamesViewModel(repository)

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
        val savedMoodSwings by viewModel.savedMoodSwings.collectAsState()
        val savedSessions by viewModel.savedSessions.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()

        val activeMoodSwings = savedMoodSwings?.takeIf { ms ->
            ms.winnerId == null && (ms.roundNumber > 1 || ms.players.any { it.currentRoundScore > 0 })
        }
        val resumableSessions = savedSessions.filter { s ->
            !s.isFinished && (s.rolls.isNotEmpty() || s.state.players.any { it.score != 0 })
        }
        val orderedPresets = buildList {
            add(ScoreboardPreset.CATAN)
            add(ScoreboardPreset.NERTZ)
            add(ScoreboardPreset.TICKET_TO_RIDE)
            add(ScoreboardPreset.YAHTZEE)
            ScoreboardPreset.entries.forEach { p ->
                if (p !in this && p != ScoreboardPreset.FREE) add(p)
            }
            add(ScoreboardPreset.FREE)
        }

        val wheelModeActive by WheelModeSession.active.collectAsState()
        var wheelIndex by remember { mutableIntStateOf(0) }
        LaunchedEffect(wheelModeActive) { wheelBridge.captureTurns = wheelModeActive }

        val wheelItems = remember(resumableSessions, activeMoodSwings, orderedPresets) {
            buildList {
                add(WheelDialItem("back", "‹ Back to Home", "Return to Game Tracker"))
                resumableSessions.forEach { sess ->
                    add(WheelDialItem("res_${sess.id}", "Resume: ${sess.gameName}", "${sess.state.players.size}P saved", "Live"))
                }
                if (activeMoodSwings != null) {
                    add(WheelDialItem("ms", "Resume: Mood Swings", "Round ${activeMoodSwings.roundNumber}", "Live"))
                } else {
                    add(WheelDialItem("ms", "Mood Swings", "2–4P or 2v2", "→"))
                }
                orderedPresets.forEach { p ->
                    add(WheelDialItem("preset_${p.name}", p.label, p.targetScore?.let { "Goal $it" } ?: "Scoreboard", "→"))
                }
            }
        }

        fun activateOtherWheel(item: WheelDialItem) {
            when {
                item.id == "back" -> goBack()
                item.id.startsWith("res_") -> {
                    val id = item.id.removePrefix("res_")
                    navigateTo(screenFactory = { act -> ScoreboardScreen(act, initialSessionId = id) })
                }
                item.id == "ms" -> navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
                item.id.startsWith("preset_") -> {
                    val preset = ScoreboardPreset.entries.firstOrNull { it.name == item.id.removePrefix("preset_") } ?: return
                    navigateTo(screenFactory = { act -> ScoreboardScreen(act, initialPreset = preset) })
                }
            }
        }

        WheelGestureEffect(
            bridge = wheelBridge,
            onTurnUp = { if (wheelModeActive && wheelItems.isNotEmpty()) wheelIndex = (wheelIndex - 1).coerceAtLeast(0) },
            onTurnDown = { if (wheelModeActive && wheelItems.isNotEmpty()) wheelIndex = (wheelIndex + 1).coerceAtMost(wheelItems.lastIndex) },
            onSingleClick = {
                if (wheelModeActive && wheelItems.isNotEmpty()) {
                    activateOtherWheel(wheelItems[wheelIndex.coerceIn(0, wheelItems.lastIndex)])
                }
            },
            onDoubleClick = { if (WheelModeSession.toggle()) wheelIndex = 0 },
        )

        if (wheelModeActive) {
            LightTheme(colors = themeColors) {
                WheelModeScaffold(
                    title = "All Games",
                    stepHint = "WHEEL MODE · 2× TO EXIT",
                    items = wheelItems,
                    selectedIndex = wheelIndex,
                    onSelectIndex = { wheelIndex = it },
                    onActivate = ::activateOtherWheel,
                    onBack = { goBack() },
                    onExit = { WheelModeSession.set(false) },
                )
            }
            return
        }

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .swipeToBack { goBack() },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        isForeground = isForeground,
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("Other Games"),
                        modifier = Modifier.padding(bottom = 0.25f.gridUnitsAsDp()),
                    )

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = sidePad),
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))

                        // Active / Saved Games (only shown when there's something to pick back up)
                        if (activeMoodSwings != null || resumableSessions.isNotEmpty()) {
                            LightText(
                                text = "CONTINUE",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                modifier = Modifier.padding(end = sidePad, bottom = 4.dp),
                            )

                            activeMoodSwings?.let { ms ->
                                val summary = ms.players.joinToString(" · ") { "${it.name.take(8)} ${it.roundWins}W" }
                                HubRow(
                                    title = "Mood Swings",
                                    subtitle = summary,
                                    badge = "R${ms.roundNumber}",
                                    onClick = {
                                        navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
                                    },
                                    modifier = Modifier.padding(end = sidePad),
                                )
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = content.copy(alpha = 0.16f),
                                    modifier = Modifier.padding(end = sidePad),
                                )
                            }

                            resumableSessions.take(4).forEach { sess ->
                                val scores = sess.state.players.joinToString(" · ") { "${it.name.take(7)} ${it.score}" }
                                val meta = if (sess.rolls.isNotEmpty()) "$scores · ${sess.rolls.size} rolls" else scores
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = sidePad)
                                        .lightClickable {
                                            navigateTo(screenFactory = { act ->
                                                ScoreboardScreen(act, initialSessionId = sess.id)
                                            })
                                        }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        LightText(text = sess.gameName, variant = LightTextVariant.Subheading)
                                        LightText(
                                            text = meta,
                                            variant = LightTextVariant.Detail,
                                            lighten = true,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .lightClickable { viewModel.deleteSession(sess.id) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        LightText(text = "×", variant = LightTextVariant.Detail, lighten = true)
                                    }
                                }
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = content.copy(alpha = 0.16f),
                                    modifier = Modifier.padding(end = sidePad),
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))
                        }

                        // Start New Game List
                        LightText(
                            text = "START NEW GAME",
                            variant = LightTextVariant.Detail,
                            lighten = true,
                            modifier = Modifier.padding(end = sidePad, bottom = 4.dp),
                        )

                        HubRow(
                            title = "Mood Swings",
                            subtitle = "2–4P or 2v2 · First to 3 rounds",
                            onClick = {
                                navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.14f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        orderedPresets.forEachIndexed { idx, preset ->
                            val details = buildList {
                                preset.targetScore?.let { add("Goal $it") }
                                if (preset.lowestWins) add("Low wins")
                                add(preset.defaultDice.label)
                                if (preset.bonuses.isNotEmpty()) {
                                    add(preset.bonuses.joinToString(", ") { it.shortBadge })
                                }
                            }.joinToString(" · ")

                            HubRow(
                                title = preset.label,
                                subtitle = details,
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        ScoreboardScreen(act, initialPreset = preset)
                                    })
                                },
                                modifier = Modifier.padding(end = sidePad),
                            )
                            if (idx < orderedPresets.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = content.copy(alpha = 0.14f),
                                    modifier = Modifier.padding(end = sidePad),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Start Game Screen (Clean single-page picker with "More" at bottom)
// -----------------------------------------------------------------------------

class StartGameScreen(
    sealedActivity: SealedLightActivity,
) : SimpleLightScreen<Unit>(sealedActivity) {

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
        val wheelModeActive by WheelModeSession.active.collectAsState()
        var wheelIndex by remember { mutableIntStateOf(0) }
        LaunchedEffect(wheelModeActive) { wheelBridge.captureTurns = wheelModeActive }

        val wheelItems = remember {
            listOf(
                WheelDialItem("mtg", "Magic", "2–6P life counter", "→"),
                WheelDialItem("ms", "Mood Swings", "2–4P or 2v2", "→"),
                WheelDialItem("catan", "Catan", "Goal 10 · 2d6", "→"),
                WheelDialItem("nertz", "Nertz", "Goal 100", "→"),
                WheelDialItem("ttr", "Ticket to Ride", "Routes", "→"),
                WheelDialItem("yahtzee", "Yahtzee", "5d6", "→"),
                WheelDialItem("more", "More Games", "All ${ScoreboardPreset.entries.size} presets", "→"),
                WheelDialItem("back", "‹ Back to Home", "Return to Game Tracker"),
            )
        }

        fun activateStartWheel(item: WheelDialItem) {
            when (item.id) {
                "mtg" -> navigateTo(screenFactory = { act -> MtgTrackerScreen(act, null, null) })
                "ms" -> navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
                "catan" -> navigateTo(screenFactory = { act -> ScoreboardScreen(act, initialPreset = ScoreboardPreset.CATAN) })
                "nertz" -> navigateTo(screenFactory = { act -> ScoreboardScreen(act, initialPreset = ScoreboardPreset.NERTZ) })
                "ttr" -> navigateTo(screenFactory = { act -> ScoreboardScreen(act, initialPreset = ScoreboardPreset.TICKET_TO_RIDE) })
                "yahtzee" -> navigateTo(screenFactory = { act -> ScoreboardScreen(act, initialPreset = ScoreboardPreset.YAHTZEE) })
                "more" -> navigateTo(screenFactory = { act -> OtherGamesScreen(act) })
                "back" -> goBack()
            }
        }

        WheelGestureEffect(
            bridge = wheelBridge,
            onTurnUp = { if (wheelModeActive) wheelIndex = (wheelIndex - 1).coerceAtLeast(0) },
            onTurnDown = { if (wheelModeActive) wheelIndex = (wheelIndex + 1).coerceAtMost(wheelItems.lastIndex) },
            onSingleClick = { if (wheelModeActive) activateStartWheel(wheelItems[wheelIndex.coerceIn(0, wheelItems.lastIndex)]) },
            onDoubleClick = { if (WheelModeSession.toggle()) wheelIndex = 0 },
        )

        if (wheelModeActive) {
            LightTheme(colors = themeColors) {
                WheelModeScaffold(
                    title = "Start Game",
                    stepHint = "WHEEL MODE · 2× TO EXIT",
                    items = wheelItems,
                    selectedIndex = wheelIndex,
                    onSelectIndex = { wheelIndex = it },
                    onActivate = ::activateStartWheel,
                    onBack = { goBack() },
                    onExit = { WheelModeSession.set(false) },
                )
            }
            return
        }

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val dividerColor = content.copy(alpha = 0.16f)
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .swipeToBack { goBack() },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("Start Game"),
                        isForeground = isForeground,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = sidePad),
                    ) {
                        HomeCompactRow(
                            topKicker = null,
                            title = "Magic",
                            subtitle = null,
                            trailing = "2–6P life",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    MtgTrackerScreen(act, presetPlayers = null, presetLife = null)
                                })
                            },
                            modifier = Modifier.weight(1f),
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                        HomeCompactRow(
                            topKicker = null,
                            title = "Mood Swings",
                            subtitle = null,
                            trailing = "2–4P or 2v2",
                            onClick = {
                                navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
                            },
                            modifier = Modifier.weight(1f),
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                        val featuredPresets = listOf(
                            ScoreboardPreset.CATAN to "Goal 10 · 2d6",
                            ScoreboardPreset.NERTZ to "Goal 100",
                            ScoreboardPreset.TICKET_TO_RIDE to "Routes",
                            ScoreboardPreset.YAHTZEE to "5d6",
                        )
                        featuredPresets.forEach { (preset, note) ->
                            HomeCompactRow(
                                topKicker = null,
                                title = preset.label,
                                subtitle = null,
                                trailing = note,
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        ScoreboardScreen(act, initialPreset = preset)
                                    })
                                },
                                modifier = Modifier.weight(1f),
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        }

                        HomeCompactRow(
                            topKicker = null,
                            title = "More",
                            subtitle = null,
                            trailing = "All ${ScoreboardPreset.entries.size} games \u2192",
                            onClick = {
                                navigateTo(screenFactory = { act -> OtherGamesScreen(act) })
                            },
                            modifier = Modifier.weight(1f),
                        )

                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Quick Row Picker (Customize Wildcard Slot #1 or #2)
// -----------------------------------------------------------------------------

class QuickRowPickerViewModel(
    private val repository: GameRepository,
    private val slot: Int,
) : LightViewModel<Unit>() {

    private val _selectedId = MutableStateFlow("")
    val selectedId: StateFlow<String> = _selectedId.asStateFlow()

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        viewModelScope.launch {
            _selectedId.value = repository.loadQuickRowShortcut(slot).id
        }
    }

    fun selectShortcut(shortcutId: String, onDone: () -> Unit) {
        viewModelScope.launch {
            repository.saveQuickRowShortcut(slot, shortcutId)
            _selectedId.value = shortcutId
            onDone()
        }
    }
}

class QuickRowPickerScreen(
    sealedActivity: SealedLightActivity,
    private val slot: Int,
) : LightScreen<Unit, QuickRowPickerViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isWheelButtonKey(keyCode)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
        if (isWheelButtonKey(keyCode)) return true
        return super.onKeyMultiple(keyCode, repeatCount, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (isWheelButtonKey(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    override val viewModelClass: Class<QuickRowPickerViewModel>
        get() = QuickRowPickerViewModel::class.java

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

    override fun createViewModel() = QuickRowPickerViewModel(repository, slot)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val selectedId by viewModel.selectedId.collectAsState()
        val options = com.setholson.gametracker.model.QuickGameShortcut.allOptions()

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .swipeToBack { goBack() },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("Quick Row $slot"),
                        isForeground = isForeground,
                        modifier = Modifier.padding(bottom = 0.25f.gridUnitsAsDp()),
                    )

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = sidePad),
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))
                        options.forEachIndexed { idx, opt ->
                            val isSelected = opt.id == selectedId
                            HubRow(
                                title = opt.title,
                                subtitle = opt.subtitle,
                                badge = if (isSelected) "Active" else null,
                                onClick = {
                                    viewModel.selectShortcut(opt.id) { goBack() }
                                },
                                modifier = Modifier.padding(end = sidePad),
                            )
                            if (idx < options.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = content.copy(alpha = 0.14f),
                                    modifier = Modifier.padding(end = sidePad),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// More Hub (MTG Card & Rulings, Standalone Dice & Coin, Roll Stats, Quick Rows, Display)
// -----------------------------------------------------------------------------

class MoreToolsViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _cachedCardCount = MutableStateFlow(0)
    val cachedCardCount: StateFlow<Int> = _cachedCardCount.asStateFlow()

    private val _totalLoggedRolls = MutableStateFlow(0)
    val totalLoggedRolls: StateFlow<Int> = _totalLoggedRolls.asStateFlow()

    private val _savedGameCount = MutableStateFlow(0)
    val savedGameCount: StateFlow<Int> = _savedGameCount.asStateFlow()

    private val _quickRow1Title = MutableStateFlow("Catan (10 VP)")
    val quickRow1Title: StateFlow<String> = _quickRow1Title.asStateFlow()

    private val _quickRow2Title = MutableStateFlow("Mood Swings")
    val quickRow2Title: StateFlow<String> = _quickRow2Title.asStateFlow()

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        viewModelScope.launch {
            _cachedCardCount.value = repository.getRecentCachedCards().size
            val sessions = repository.listScoreboardSessions()
            _savedGameCount.value = sessions.size
            _totalLoggedRolls.value = sessions.sumOf { it.rolls.size }
            _quickRow1Title.value = repository.loadQuickRowShortcut(1).title
            _quickRow2Title.value = repository.loadQuickRowShortcut(2).title
        }
    }

    fun toggleTheme() {
        if (LightThemeController.isDarkTheme) {
            LightThemeController.setLightTheme()
        } else {
            LightThemeController.setDarkTheme()
        }
    }
}

class MoreToolsScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, MoreToolsViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isWheelButtonKey(keyCode)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
        if (isWheelButtonKey(keyCode)) return true
        return super.onKeyMultiple(keyCode, repeatCount, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (isWheelButtonKey(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    override val viewModelClass: Class<MoreToolsViewModel>
        get() = MoreToolsViewModel::class.java

    override fun createViewModel() = MoreToolsViewModel(repository)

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
        val cachedCardCount by viewModel.cachedCardCount.collectAsState()
        val totalLoggedRolls by viewModel.totalLoggedRolls.collectAsState()
        val savedGameCount by viewModel.savedGameCount.collectAsState()
        val quickRow1Title by viewModel.quickRow1Title.collectAsState()
        val quickRow2Title by viewModel.quickRow2Title.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val isDark = LightThemeController.isDarkTheme

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .swipeToBack { goBack() },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        isForeground = isForeground,
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("More"),
                        modifier = Modifier.padding(bottom = 0.25f.gridUnitsAsDp()),
                    )

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = sidePad),
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))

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
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        HubRow(
                            title = "Dice, Coin & First Player",
                            subtitle = "Coin flip, D4–D20 & turn order",
                            onClick = {
                                navigateTo(screenFactory = { act -> DiceCoinScreen(act) })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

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
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        HubRow(
                            title = "Quick Row 1",
                            subtitle = quickRow1Title,
                            badge = "Edit",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    QuickRowPickerScreen(act, slot = 1)
                                })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        HubRow(
                            title = "Quick Row 2",
                            subtitle = quickRow2Title,
                            badge = "Edit",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    QuickRowPickerScreen(act, slot = 2)
                                })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        HubRow(
                            title = "Display",
                            subtitle = if (isDark) "OLED Dark (Battery Saver)" else "Light Mode",
                            badge = if (isDark) "Dark" else "Light",
                            onClick = { viewModel.toggleTheme() },
                            modifier = Modifier.padding(end = sidePad),
                        )

                        Spacer(modifier = Modifier.height(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun HubRow(
    title: String,
    subtitle: String? = null,
    badge: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .lightClickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LightText(
                text = title,
                variant = LightTextVariant.Subheading,
                modifier = Modifier.weight(1f),
            )
            if (badge != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = LightThemeTokens.colors.content.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    LightText(text = badge, variant = LightTextVariant.Detail)
                }
            }
        }
        if (!subtitle.isNullOrBlank()) {
            LightText(
                text = subtitle,
                variant = LightTextVariant.Detail,
                lighten = true,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
