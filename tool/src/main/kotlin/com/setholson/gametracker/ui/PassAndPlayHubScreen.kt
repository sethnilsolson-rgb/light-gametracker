package com.setholson.gametracker.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.setholson.gametracker.data.GameRepository
import com.setholson.gametracker.db.GameDatabase
import com.setholson.gametracker.games.CheckersGameState
import com.setholson.gametracker.games.ChessGameState
import com.setholson.gametracker.games.ConnectFourState
import com.setholson.gametracker.games.DotsAndBoxesState
import com.setholson.gametracker.games.ImposterGameState
import com.setholson.gametracker.games.ImposterPhase
import com.setholson.gametracker.games.MancalaGameState
import com.setholson.gametracker.games.UnoGameState
import com.setholson.gametracker.model.PassAndPlayGame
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
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

internal object PassAndPlayStorageKeys {
    const val CHESS = "pnp_chess_v1"
    const val CHECKERS = "pnp_checkers_v1"
    const val MANCALA = "pnp_mancala_v1"
    const val UNO = "pnp_uno_v1"
    const val CONNECT_FOUR = "pnp_connect_four_v1"
    const val DOTS_AND_BOXES = "pnp_dots_and_boxes_v1"
    const val WORD_IMPOSTER = "pnp_word_imposter_v1"

    val json = Json { ignoreUnknownKeys = true }
}

internal fun createPassAndPlayScreen(
    activity: SealedLightActivity,
    game: PassAndPlayGame,
): SimpleLightScreen<*> = when (game) {
    PassAndPlayGame.CHESS -> ChessScreen(activity)
    PassAndPlayGame.CHECKERS -> CheckersScreen(activity)
    PassAndPlayGame.MANCALA -> MancalaScreen(activity)
    PassAndPlayGame.UNO -> UnoScreen(activity)
    PassAndPlayGame.CONNECT_FOUR -> ConnectFourScreen(activity)
    PassAndPlayGame.DOTS_AND_BOXES -> DotsAndBoxesScreen(activity)
    PassAndPlayGame.WORD_IMPOSTER -> ImposterScreen(activity)
}

class PassAndPlayHubViewModel(
    private val repository: GameRepository,
) : LightViewModel<Unit>() {

    private val _activeGames = MutableStateFlow<Set<PassAndPlayGame>>(emptySet())
    val activeGames: StateFlow<Set<PassAndPlayGame>> = _activeGames.asStateFlow()

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        viewModelScope.launch {
            val active = mutableSetOf<PassAndPlayGame>()
            repository.loadRawState(PassAndPlayStorageKeys.CHESS)?.let { raw ->
                runCatching { PassAndPlayStorageKeys.json.decodeFromString<ChessGameState>(raw) }
                    .getOrNull()
                    ?.takeIf { !it.isGameOver && it.moveCount > 0 }
                    ?.let { active.add(PassAndPlayGame.CHESS) }
            }
            repository.loadRawState(PassAndPlayStorageKeys.CHECKERS)?.let { raw ->
                runCatching { PassAndPlayStorageKeys.json.decodeFromString<CheckersGameState>(raw) }
                    .getOrNull()
                    ?.takeIf { it.winner == null && it.lastMoveFrom != null }
                    ?.let { active.add(PassAndPlayGame.CHECKERS) }
            }
            repository.loadRawState(PassAndPlayStorageKeys.MANCALA)?.let { raw ->
                runCatching { PassAndPlayStorageKeys.json.decodeFromString<MancalaGameState>(raw) }
                    .getOrNull()
                    ?.takeIf { it.winner == null && it.lastMovedPit != null }
                    ?.let { active.add(PassAndPlayGame.MANCALA) }
            }
            repository.loadRawState(PassAndPlayStorageKeys.UNO)?.let { raw ->
                runCatching { PassAndPlayStorageKeys.json.decodeFromString<UnoGameState>(raw) }
                    .getOrNull()
                    ?.takeIf { it.winnerIndex == null }
                    ?.let { active.add(PassAndPlayGame.UNO) }
            }
            repository.loadRawState(PassAndPlayStorageKeys.CONNECT_FOUR)?.let { raw ->
                runCatching { PassAndPlayStorageKeys.json.decodeFromString<ConnectFourState>(raw) }
                    .getOrNull()
                    ?.takeIf { it.winner == null && it.lastMoveCell != null }
                    ?.let { active.add(PassAndPlayGame.CONNECT_FOUR) }
            }
            repository.loadRawState(PassAndPlayStorageKeys.DOTS_AND_BOXES)?.let { raw ->
                runCatching { PassAndPlayStorageKeys.json.decodeFromString<DotsAndBoxesState>(raw) }
                    .getOrNull()
                    ?.takeIf { !it.isGameOver && (it.horizontalEdges.any { e -> e != 0 } || it.verticalEdges.any { e -> e != 0 }) }
                    ?.let { active.add(PassAndPlayGame.DOTS_AND_BOXES) }
            }
            repository.loadRawState(PassAndPlayStorageKeys.WORD_IMPOSTER)?.let { raw ->
                runCatching { PassAndPlayStorageKeys.json.decodeFromString<ImposterGameState>(raw) }
                    .getOrNull()
                    ?.takeIf { it.phase != ImposterPhase.SETUP && it.phase != ImposterPhase.REVEALED }
                    ?.let { active.add(PassAndPlayGame.WORD_IMPOSTER) }
            }
            _activeGames.value = active
        }
    }
}

class PassAndPlayHubScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, PassAndPlayHubViewModel>(sealedActivity) {

    private val repository = GameRepository.getInstance {
        lightContext.buildDatabase(
            GameDatabase::class.java,
            GameRepository.DATABASE_NAME,
        ) {
            fallbackToDestructiveMigration(true)
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<PassAndPlayHubViewModel>
        get() = PassAndPlayHubViewModel::class.java

    override fun createViewModel() = PassAndPlayHubViewModel(repository)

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
        val activeGames by viewModel.activeGames.collectAsState()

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
                        isForeground = isForeground,
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("Pass & Play"),
                        modifier = Modifier.padding(bottom = 2.dp),
                    )

                    // Exact 7-row zero-scroll list — one row per Pass & Play game
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = sidePad),
                    ) {
                        val games = PassAndPlayGame.entries
                        games.forEachIndexed { idx, game ->
                            val isActive = game in activeGames
                            HomeCompactRow(
                                topKicker = if (isActive) "IN PROGRESS" else null,
                                title = game.title,
                                subtitle = game.subtitle,
                                trailing = if (isActive) "Resume \u2192" else game.playersBadge,
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        createPassAndPlayScreen(act, game)
                                    })
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (idx < games.lastIndex) {
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun PnpActionPill(
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background
    val fillColor = when {
        selected -> content
        else -> Color.Transparent
    }
    val textColor = when {
        selected -> bg
        enabled -> content
        else -> content.copy(alpha = 0.35f)
    }
    val borderColor = when {
        selected -> content
        enabled -> content.copy(alpha = 0.55f)
        else -> content.copy(alpha = 0.22f)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(fillColor)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .then(if (enabled) Modifier.lightClickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Text(
            text = label,
            color = textColor,
            style = LightThemeTokens.typography.detail,
            maxLines = 1,
        )
    }
}

@Composable
internal fun PnpFooterControls(
    leftLabel: String,
    leftEnabled: Boolean = true,
    onLeftClick: () -> Unit,
    centerLabel: String? = null,
    centerSelected: Boolean = false,
    onCenterClick: (() -> Unit)? = null,
    rightLabel: String,
    onRightClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PnpActionPill(
            label = leftLabel,
            enabled = leftEnabled,
            onClick = onLeftClick,
            modifier = Modifier.weight(1f),
        )
        if (centerLabel != null && onCenterClick != null) {
            PnpActionPill(
                label = centerLabel,
                selected = centerSelected,
                onClick = onCenterClick,
                modifier = Modifier.weight(1f),
            )
        }
        PnpActionPill(
            label = rightLabel,
            onClick = onRightClick,
            modifier = Modifier.weight(1f),
        )
    }
}
