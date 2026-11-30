package com.setholson.gametracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.setholson.gametracker.data.GameRepository
import com.setholson.gametracker.db.GameDatabase
import com.setholson.gametracker.model.MoodSwingsState
import com.setholson.gametracker.model.MtgTableState
import com.setholson.gametracker.model.SavedScoreboardSession
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.buildDatabase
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

class HomeViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _savedMtg = MutableStateFlow<MtgTableState?>(null)
    val savedMtg: StateFlow<MtgTableState?> = _savedMtg.asStateFlow()

    private val _savedMoodSwings = MutableStateFlow<MoodSwingsState?>(null)
    val savedMoodSwings: StateFlow<MoodSwingsState?> = _savedMoodSwings.asStateFlow()

    private val _latestScoreboard = MutableStateFlow<SavedScoreboardSession?>(null)
    val latestScoreboard: StateFlow<SavedScoreboardSession?> = _latestScoreboard.asStateFlow()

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

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val savedMtg by viewModel.savedMtg.collectAsState()
        val savedMoodSwings by viewModel.savedMoodSwings.collectAsState()
        val latestScoreboard by viewModel.latestScoreboard.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()

        val activeMtg = savedMtg?.takeIf { m ->
            m.players.any { it.life != m.startingLife }
        }
        val activeMoodSwings = savedMoodSwings?.takeIf { ms ->
            ms.winnerId == null && (ms.roundNumber > 1 || ms.players.any { it.currentRoundScore > 0 })
        }

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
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
                        modifier = Modifier.padding(bottom = 0.25f.gridUnitsAsDp()),
                    )

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = sidePad),
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))

                        // Active Resume shortcut if a non-MTG game is mid-session (MTG itself already resumes on tap)
                        if (latestScoreboard != null) {
                            val sess = latestScoreboard!!
                            val summary = sess.state.players.joinToString(" · ") { "${it.name.take(7)} ${it.score}" }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = sidePad, top = 6.dp, bottom = 12.dp)
                                    .lightClickable {
                                        navigateTo(screenFactory = { act ->
                                            ScoreboardScreen(act, initialSessionId = sess.id)
                                        })
                                    },
                            ) {
                                LightText(
                                    text = "CONTINUE",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                                LightText(
                                    text = sess.gameName,
                                    variant = LightTextVariant.Subheading,
                                )
                                LightText(
                                    text = summary,
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = content.copy(alpha = 0.2f),
                                modifier = Modifier.padding(end = sidePad),
                            )
                        } else if (activeMoodSwings != null) {
                            val summary = activeMoodSwings.players.joinToString(" · ") {
                                "${it.name.take(8)} ${it.roundWins}W"
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = sidePad, top = 6.dp, bottom = 12.dp)
                                    .lightClickable {
                                        navigateTo(screenFactory = { act -> MoodSwingsScreen(act) })
                                    },
                            ) {
                                LightText(
                                    text = "CONTINUE · R${activeMoodSwings.roundNumber}",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                                LightText(
                                    text = "Mood Swings",
                                    variant = LightTextVariant.Subheading,
                                )
                                LightText(
                                    text = summary,
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = content.copy(alpha = 0.2f),
                                modifier = Modifier.padding(end = sidePad),
                            )
                        }

                        // 1. Magic
                        val magicSubtitle = activeMtg?.let { m ->
                            m.players.joinToString(" · ") { "${it.name.take(7)} ${it.life}" }
                        } ?: "Life counter · 2–6 players"
                        HubRow(
                            title = "Magic",
                            subtitle = magicSubtitle,
                            badge = activeMtg?.let { "${it.playerCount}P" },
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    MtgTrackerScreen(act, presetPlayers = null, presetLife = null)
                                })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        // 2. Other Games (Mood Swings, Catan, Nertz, Ticket to Ride, Yahtzee, etc.)
                        HubRow(
                            title = "Other Games",
                            subtitle = "Mood Swings, Catan, Nertz & more",
                            onClick = {
                                navigateTo(screenFactory = { act -> OtherGamesScreen(act) })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        // 3. Chess Clock
                        HubRow(
                            title = "Chess Clock",
                            subtitle = "2-player tap timer",
                            onClick = {
                                navigateTo(screenFactory = { act -> ChessClockScreen(act) })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        // 4. More (MTG Rulings, Dice & Coin, Roll Stats History, Theme)
                        HubRow(
                            title = "More",
                            subtitle = "Rulings · Dice · Stats · Display",
                            onClick = {
                                navigateTo(screenFactory = { act -> MoreToolsScreen(act) })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}
