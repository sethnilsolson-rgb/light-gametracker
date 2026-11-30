package com.setholson.gametracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.setholson.gametracker.model.DiceConfig
import com.setholson.gametracker.model.DiceRollRecord
import com.setholson.gametracker.model.RollBucketStat
import com.setholson.gametracker.model.RollStatsCalculator
import com.setholson.gametracker.model.SavedScoreboardSession
import com.setholson.gametracker.model.ScoreboardBonusDef
import com.setholson.gametracker.model.ScoreboardPreset
import com.setholson.gametracker.model.ScoreboardState
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.lightClickable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

// -----------------------------------------------------------------------------
// 1. Game Awards / Bonuses Overlay (Catan Longest Road, Largest Army, etc.)
// -----------------------------------------------------------------------------

@Composable
internal fun ScoreboardAwardsOverlay(
    state: ScoreboardState,
    bonuses: List<ScoreboardBonusDef>,
    onToggleBonus: (ScoreboardBonusDef, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val bg = LightThemeTokens.colors.background
    val content = LightThemeTokens.colors.content

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg.copy(alpha = 0.98f))
            .padding(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            OverlayHeader(
                title = "${state.gameName} Awards",
                onDone = onDismiss,
            )

            Spacer(modifier = Modifier.height(6.dp))
            LightText(
                text = "Tap a player to assign or transfer an award. Tap again to remove.",
                variant = LightTextVariant.Detail,
                lighten = true,
            )
            Spacer(modifier = Modifier.height(12.dp))

            LightScrollView(modifier = Modifier.weight(1f).fillMaxWidth()) {
                bonuses.forEach { bonus ->
                    val holders = state.activeBonuses[bonus.id].orEmpty()
                    val holderNames = state.players
                        .filter { it.id in holders }
                        .joinToString(", ") { it.name }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LightText(
                                text = "${bonus.label} (+${bonus.points})",
                                variant = LightTextVariant.Subheading,
                            )
                            LightText(
                                text = holderNames.ifBlank { "Unclaimed" },
                                variant = LightTextVariant.Detail,
                                lighten = holderNames.isBlank(),
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        state.players.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEach { player ->
                                    val active = player.id in holders
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .background(
                                                if (active) content else bg,
                                                RoundedCornerShape(5.dp),
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = content.copy(alpha = if (active) 1f else 0.45f),
                                                shape = RoundedCornerShape(5.dp),
                                            )
                                            .lightClickable { onToggleBonus(bonus, player.id) }
                                            .padding(vertical = 10.dp, horizontal = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (active) "${player.name} ✓" else player.name,
                                            fontSize = 13.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                            color = if (active) bg else content,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = content.copy(alpha = 0.2f),
                        modifier = Modifier.padding(bottom = 14.dp),
                    )
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 2. Game-Aware Dice Roller + Physical Manual Input Overlay
// -----------------------------------------------------------------------------

@Composable
internal fun ScoreboardDiceOverlay(
    state: ScoreboardState,
    rolls: List<DiceRollRecord>,
    selectedRollerId: Int?,
    autoAdvanceRoller: Boolean,
    onSelectRoller: (Int?) -> Unit,
    onToggleAutoAdvance: () -> Unit,
    onChangeDiceConfig: (DiceConfig) -> Unit,
    onRollVirtual: () -> Unit,
    onLogManualRoll: (Int) -> Unit,
    onUndoLastRoll: () -> Unit,
    onOpenStats: () -> Unit,
    onDismiss: () -> Unit,
    initialManualMode: Boolean = false,
) {
    val bg = LightThemeTokens.colors.background
    val content = LightThemeTokens.colors.content
    val dice = state.diceConfig
    var manualMode by remember(initialManualMode) { mutableStateOf(initialManualMode) }
    var showDiceConfig by remember { mutableStateOf(false) }
    var manualSum by remember(dice) {
        mutableIntStateOf(((dice.minSum + dice.maxSum) / 2).coerceIn(dice.minSum, dice.maxSum))
    }
    val latestRoll = rolls.lastOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg.copy(alpha = 0.98f))
            .padding(14.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header: Dice (2d6) | Stats | Done
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LightText(text = "Dice (${dice.label})", variant = LightTextVariant.Subheading)
                    CompactPill(
                        label = if (showDiceConfig) "Hide" else "Set",
                        selected = showDiceConfig,
                        onClick = { showDiceConfig = !showDiceConfig },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactPill(
                        label = if (rolls.isEmpty()) "Stats" else "Stats (${rolls.size})",
                        selected = false,
                        onClick = onOpenStats,
                    )
                    CompactPill(label = "Done", selected = false, onClick = onDismiss)
                }
            }

            // Optional collapsible Dice Config (1–6 dice, d4–d20)
            if (showDiceConfig) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LightText(text = "Count:", variant = LightTextVariant.Detail, lighten = true)
                    (1..6).forEach { n ->
                        CompactPill(
                            label = "$n",
                            selected = dice.diceCount == n,
                            onClick = { onChangeDiceConfig(dice.copy(diceCount = n)) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LightText(text = "Sides:", variant = LightTextVariant.Detail, lighten = true)
                    listOf(4, 6, 8, 10, 12, 20).forEach { s ->
                        CompactPill(
                            label = "d$s",
                            selected = dice.sides == s,
                            onClick = { onChangeDiceConfig(dice.copy(sides = s)) },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Mode switcher: Roll | Log Physical
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ModeSegmentButton(
                    label = "Roll ${dice.label}",
                    selected = !manualMode,
                    modifier = Modifier.weight(1f),
                    onClick = { manualMode = false },
                )
                ModeSegmentButton(
                    label = "Log Physical",
                    selected = manualMode,
                    modifier = Modifier.weight(1f),
                    onClick = { manualMode = true },
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Roller selector (who is rolling) + Auto-Next toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state.players.forEach { p ->
                    CompactPill(
                        label = p.name.take(10),
                        selected = selectedRollerId == p.id,
                        onClick = { onSelectRoller(p.id) },
                    )
                }
                CompactPill(
                    label = if (autoAdvanceRoller) "Next: On" else "Next: Off",
                    selected = autoAdvanceRoller,
                    onClick = onToggleAutoAdvance,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            LightScrollView(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (!manualMode) {
                    // Virtual Dice Display
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, content.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                            .padding(vertical = 14.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (latestRoll != null) {
                            Text(
                                text = "${latestRoll.total}",
                                fontSize = 54.sp,
                                fontWeight = FontWeight.Light,
                                color = content,
                            )
                            if (latestRoll.diceValues.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    latestRoll.diceValues.forEach { die ->
                                        Box(
                                            modifier = Modifier
                                                .border(1.dp, content.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                text = "$die",
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = content,
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            val tag = buildString {
                                if (latestRoll.playerName.isNotBlank()) append(latestRoll.playerName)
                                if (latestRoll.isManual) {
                                    if (isNotEmpty()) append(" • ")
                                    append("Physical")
                                }
                            }
                            if (tag.isNotBlank()) {
                                LightText(text = tag, variant = LightTextVariant.Detail, lighten = true)
                            }
                        } else {
                            Text(
                                text = "—",
                                fontSize = 44.sp,
                                fontWeight = FontWeight.Light,
                                color = content.copy(alpha = 0.5f),
                            )
                            LightText(
                                text = "Ready to roll ${dice.label}",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(content, RoundedCornerShape(6.dp))
                            .lightClickable(onClick = onRollVirtual)
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Roll ${dice.label}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = bg,
                        )
                    }
                } else {
                    // Physical Dice Manual Entry
                    val span = dice.maxSum - dice.minSum + 1
                    LightText(
                        text = "TAP PHYSICAL ROLL TOTAL (${dice.label})",
                        variant = LightTextVariant.Detail,
                        lighten = true,
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    if (span <= 16) {
                        // Fast 1-tap grid (perfect for 2d6: 2..12, 1d6: 1..6, 2d8, etc.)
                        val values = (dice.minSum..dice.maxSum).toList()
                        values.chunked(4).forEach { rowVals ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                rowVals.forEach { v ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .border(
                                                width = if (dice.diceCount == 2 && dice.sides == 6 && v == 7) 1.5.dp else 1.dp,
                                                color = content.copy(alpha = if (v == 7 && dice.diceCount == 2 && dice.sides == 6) 0.9f else 0.5f),
                                                shape = RoundedCornerShape(5.dp),
                                            )
                                            .lightClickable { onLogManualRoll(v) }
                                            .padding(vertical = 11.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "$v",
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = content,
                                        )
                                    }
                                }
                                repeat(4 - rowVals.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        // Stepper for larger ranges (e.g. 5d6, 6d6, 2d20)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OverlayStepBtn("−5", Modifier.weight(1f)) {
                                manualSum = (manualSum - 5).coerceIn(dice.minSum, dice.maxSum)
                            }
                            OverlayStepBtn("−1", Modifier.weight(1f)) {
                                manualSum = (manualSum - 1).coerceIn(dice.minSum, dice.maxSum)
                            }
                            Text(
                                text = "$manualSum",
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Medium,
                                color = content,
                                modifier = Modifier.padding(horizontal = 10.dp),
                            )
                            OverlayStepBtn("+1", Modifier.weight(1f)) {
                                manualSum = (manualSum + 1).coerceIn(dice.minSum, dice.maxSum)
                            }
                            OverlayStepBtn("+5", Modifier.weight(1f)) {
                                manualSum = (manualSum + 5).coerceIn(dice.minSum, dice.maxSum)
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(content, RoundedCornerShape(6.dp))
                                .lightClickable { onLogManualRoll(manualSum) }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Log Roll ($manualSum)",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = bg,
                            )
                        }
                    }
                }

                // Recent Rolls + Undo
                if (rolls.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = content.copy(alpha = 0.2f))
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val recentStr = rolls.takeLast(6).reversed().joinToString("  ·  ") { r ->
                            val who = r.playerName.take(4).ifBlank { "" }
                            if (who.isNotBlank()) "${r.total}($who)" else "${r.total}"
                        }
                        LightText(
                            text = "Recent: $recentStr",
                            variant = LightTextVariant.Detail,
                            lighten = true,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        )
                        CompactPill(label = "Undo", selected = false, onClick = onUndoLastRoll)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 3. Save, Resume & New Game Sessions Overlay
// -----------------------------------------------------------------------------

@Composable
internal fun SavedGamesOverlay(
    currentSessionId: String,
    currentState: ScoreboardState,
    currentRollCount: Int,
    sessions: List<SavedScoreboardSession>,
    onNewGame: (ScoreboardPreset) -> Unit,
    onFinishCurrentGame: () -> Unit,
    onResumeSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onOpenCombinedStats: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bg = LightThemeTokens.colors.background
    val content = LightThemeTokens.colors.content
    val dateFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }
    var showNewPresetPicker by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg.copy(alpha = 0.98f))
            .padding(14.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            OverlayHeader(
                title = if (showNewPresetPicker) "Start New Game" else "Saved Games",
                onDone = {
                    if (showNewPresetPicker) showNewPresetPicker = false else onDismiss()
                },
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (showNewPresetPicker) {
                LightText(
                    text = "Your current game stays saved automatically.",
                    variant = LightTextVariant.Detail,
                    lighten = true,
                )
                Spacer(modifier = Modifier.height(10.dp))
                LightScrollView(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    ScoreboardPreset.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            pair.forEach { preset ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(1.dp, content.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                        .lightClickable {
                                            showNewPresetPicker = false
                                            onNewGame(preset)
                                        }
                                        .padding(vertical = 10.dp, horizontal = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = preset.label,
                                        fontSize = 12.sp,
                                        color = content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            } else {
                // Quick Actions for Current Game
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OverlayStepBtn("New Game", Modifier.weight(1f)) {
                        showNewPresetPicker = true
                    }
                    OverlayStepBtn("Finish & Stats", Modifier.weight(1f)) {
                        onFinishCurrentGame()
                    }
                }
                if (sessions.size > 1) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OverlayStepBtn("Combine Roll Stats Across Games", Modifier.fillMaxWidth()) {
                        onOpenCombinedStats()
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                LightText(
                    text = "ALL SAVED GAMES (${sessions.size})",
                    variant = LightTextVariant.Detail,
                    lighten = true,
                )
                Spacer(modifier = Modifier.height(6.dp))

                LightScrollView(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (sessions.isEmpty()) {
                        LightText(
                            text = "Current game (${currentState.gameName}, $currentRollCount rolls) will appear here once updated.",
                            variant = LightTextVariant.Detail,
                            lighten = true,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    } else {
                        sessions.forEachIndexed { idx, session ->
                            val isActive = session.id == currentSessionId
                            val scoreLine = session.state.players.joinToString(" · ") {
                                "${it.name.take(7)} ${it.score}"
                            }
                            val statusTag = when {
                                isActive -> "ACTIVE"
                                session.isFinished -> "DONE"
                                else -> "SAVED"
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .lightClickable {
                                        if (!isActive) onResumeSession(session.id) else onDismiss()
                                    }
                                    .padding(vertical = 9.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LightText(
                                        text = session.gameName,
                                        variant = LightTextVariant.Subheading,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .background(
                                                if (isActive) content else bg,
                                                RoundedCornerShape(3.dp),
                                            )
                                            .border(
                                                1.dp,
                                                content.copy(alpha = if (isActive) 1f else 0.45f),
                                                RoundedCornerShape(3.dp),
                                            )
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = statusTag,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isActive) bg else content,
                                        )
                                    }
                                }
                                LightText(
                                    text = scoreLine,
                                    variant = LightTextVariant.Detail,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val rollText = if (session.rolls.size == 1) "1 roll" else "${session.rolls.size} rolls"
                                    LightText(
                                        text = "${dateFmt.format(Date(session.updatedAtMs))} • $rollText",
                                        variant = LightTextVariant.Detail,
                                        lighten = true,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        if (!isActive) {
                                            LightText(
                                                text = "Resume",
                                                variant = LightTextVariant.Detail,
                                                modifier = Modifier.lightClickable { onResumeSession(session.id) },
                                            )
                                        }
                                        LightText(
                                            text = "Delete",
                                            variant = LightTextVariant.Detail,
                                            lighten = true,
                                            modifier = Modifier.lightClickable { onDeleteSession(session.id) },
                                        )
                                    }
                                }
                            }
                            if (idx < sessions.lastIndex) {
                                HorizontalDivider(thickness = 0.5.dp, color = content.copy(alpha = 0.18f))
                            }
                        }
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 4. Roll Distribution Overlay (Bar Chart + Line Graph + By Player + Combine)
// -----------------------------------------------------------------------------

private enum class StatsViewTab(val label: String) {
    CHART("Chart"),
    GRAPH("Graph"),
    PLAYERS("By Player"),
}

@Composable
internal fun RollStatsOverlay(
    currentSession: SavedScoreboardSession,
    allSessions: List<SavedScoreboardSession>,
    startInCombineMode: Boolean = false,
    onOpenDice: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bg = LightThemeTokens.colors.background
    val content = LightThemeTokens.colors.content
    val dateFmt = remember { SimpleDateFormat("MMM d", Locale.getDefault()) }

    // Ensure current session is represented even if not yet persisted into allSessions
    val mergedSessions = remember(currentSession, allSessions) {
        val byId = LinkedHashMap<String, SavedScoreboardSession>()
        byId[currentSession.id] = currentSession
        allSessions.forEach { if (it.id != currentSession.id) byId[it.id] = it }
        byId.values.toList()
    }

    var selectedIds by remember(currentSession.id, startInCombineMode) {
        mutableStateOf(
            if (startInCombineMode) {
                mergedSessions
                    .filter { it.gameName.equals(currentSession.gameName, ignoreCase = true) }
                    .map { it.id }
                    .toSet()
                    .ifEmpty { setOf(currentSession.id) }
            } else {
                setOf(currentSession.id)
            }
        )
    }
    var showCombinePicker by remember(startInCombineMode) { mutableStateOf(startInCombineMode) }
    var activeTab by remember { mutableStateOf(StatsViewTab.CHART) }
    var selectedPlayerFilter by remember { mutableStateOf<String?>(null) }

    val activeSessions = remember(mergedSessions, selectedIds) {
        mergedSessions.filter { it.id in selectedIds }.ifEmpty { listOf(currentSession) }
    }
    val report = remember(activeSessions, selectedPlayerFilter, currentSession.state.diceConfig) {
        RollStatsCalculator.computeDistribution(
            sessions = activeSessions,
            fallbackDice = currentSession.state.diceConfig,
            playerNameFilter = selectedPlayerFilter,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg.copy(alpha = 0.98f))
            .padding(14.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val scopeLabel = if (activeSessions.size == 1) {
                    "Roll Stats (${report.diceConfig.label})"
                } else {
                    "${activeSessions.size} Games (${report.diceConfig.label})"
                }
                LightText(
                    text = scopeLabel,
                    variant = LightTextVariant.Subheading,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactPill(
                        label = if (showCombinePicker) "View" else "Combine",
                        selected = showCombinePicker,
                        onClick = { showCombinePicker = !showCombinePicker },
                    )
                    CompactPill(label = "Done", selected = false, onClick = onDismiss)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (showCombinePicker) {
                // Multi-Game Selector (e.g., combine 20 Catan games!)
                val sameGameSessions = mergedSessions.filter {
                    it.gameName.equals(currentSession.gameName, ignoreCase = true)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CompactPill(
                        label = "This Game",
                        selected = selectedIds == setOf(currentSession.id),
                        onClick = { selectedIds = setOf(currentSession.id) },
                    )
                    if (sameGameSessions.size > 1) {
                        val sameIds = sameGameSessions.map { it.id }.toSet()
                        CompactPill(
                            label = "All ${currentSession.gameName.substringBefore(" (")} (${sameIds.size})",
                            selected = selectedIds == sameIds,
                            onClick = { selectedIds = sameIds },
                        )
                    }
                    if (mergedSessions.size > sameGameSessions.size) {
                        val allIds = mergedSessions.map { it.id }.toSet()
                        CompactPill(
                            label = "All (${allIds.size})",
                            selected = selectedIds == allIds,
                            onClick = { selectedIds = allIds },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                LightText(
                    text = "SELECT GAMES TO COMBINE (${selectedIds.size} SELECTED)",
                    variant = LightTextVariant.Detail,
                    lighten = true,
                )
                Spacer(modifier = Modifier.height(6.dp))

                LightScrollView(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    mergedSessions.forEachIndexed { idx, s ->
                        val checked = s.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .lightClickable {
                                    selectedIds = if (checked && selectedIds.size > 1) {
                                        selectedIds - s.id
                                    } else {
                                        selectedIds + s.id
                                    }
                                }
                                .padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(20.dp)
                                    .height(20.dp)
                                    .background(if (checked) content else bg, RoundedCornerShape(3.dp))
                                    .border(1.dp, content.copy(alpha = 0.7f), RoundedCornerShape(3.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (checked) {
                                    Text(
                                        text = "✓",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = bg,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                val titleSuffix = if (s.id == currentSession.id) " (Current)" else ""
                                LightText(
                                    text = "${s.gameName}$titleSuffix",
                                    variant = LightTextVariant.Paragraph,
                                )
                                val rLbl = if (s.rolls.size == 1) "1 roll" else "${s.rolls.size} rolls"
                                LightText(
                                    text = "${dateFmt.format(Date(s.updatedAtMs))} • $rLbl • ${s.state.players.size}P",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                            }
                        }
                        if (idx < mergedSessions.lastIndex) {
                            HorizontalDivider(thickness = 0.5.dp, color = content.copy(alpha = 0.16f))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(content, RoundedCornerShape(6.dp))
                        .lightClickable { showCombinePicker = false }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "View Distribution (${activeSessions.sumOf { it.rolls.size }} rolls)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = bg,
                    )
                }
            } else {
                // View Tabs: Chart | Graph | By Player
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatsViewTab.entries.forEach { tab ->
                        ModeSegmentButton(
                            label = tab.label,
                            selected = activeTab == tab,
                            modifier = Modifier.weight(1f),
                            onClick = { activeTab = tab },
                        )
                    }
                }

                // Player Filter Strip (for Chart & Graph)
                if (activeTab != StatsViewTab.PLAYERS && report.playerSummaries.size > 1) {
                    Spacer(modifier = Modifier.height(7.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CompactPill(
                            label = "All (${activeSessions.sumOf { it.rolls.size }})",
                            selected = selectedPlayerFilter == null,
                            onClick = { selectedPlayerFilter = null },
                        )
                        report.playerSummaries.forEach { ps ->
                            CompactPill(
                                label = "${ps.playerName.take(9)} (${ps.rollCount})",
                                selected = selectedPlayerFilter.equals(ps.playerName, ignoreCase = true),
                                onClick = {
                                    selectedPlayerFilter =
                                        if (selectedPlayerFilter.equals(ps.playerName, ignoreCase = true)) {
                                            null
                                        } else {
                                            ps.playerName
                                        }
                                },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (report.totalRolls == 0) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            LightText(
                                text = "No Rolls Logged Yet",
                                variant = LightTextVariant.Subheading,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            LightText(
                                text = "Use the Dice roller or log physical dice rolls to build a chart & graph.",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            CompactPill(
                                label = "Open Dice Roller",
                                selected = true,
                                onClick = onOpenDice,
                            )
                        }
                    }
                } else {
                    // Compact Summary Strip
                    val avgFmt = String.format(Locale.US, "%.1f", report.average)
                    val summaryParts = buildList {
                        add("${report.totalRolls} rolls")
                        if (report.manualRolls > 0) add("${report.manualRolls} physical")
                        add("Avg $avgFmt")
                        report.hottestSum?.let { add("Hot: $it") }
                    }.joinToString(" • ")
                    LightText(text = summaryParts, variant = LightTextVariant.Detail, lighten = true)
                    Spacer(modifier = Modifier.height(8.dp))

                    when (activeTab) {
                        StatsViewTab.CHART -> {
                            RollBarChartView(
                                buckets = report.buckets,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                        }
                        StatsViewTab.GRAPH -> {
                            RollLineGraphView(
                                buckets = report.buckets,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                        }
                        StatsViewTab.PLAYERS -> {
                            LightScrollView(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                report.playerSummaries.forEachIndexed { idx, ps ->
                                    val pAvg = String.format(Locale.US, "%.1f", ps.average)
                                    val is2d6 = report.diceConfig.diceCount == 2 && report.diceConfig.sides == 6
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .lightClickable {
                                                selectedPlayerFilter = ps.playerName
                                                activeTab = StatsViewTab.CHART
                                            }
                                            .padding(vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            LightText(
                                                text = ps.playerName,
                                                variant = LightTextVariant.Subheading,
                                            )
                                            val line = buildString {
                                                append("${ps.rollCount} rolls • Avg $pAvg")
                                                ps.mostRolledSum?.let { append(" • Top: $it (${ps.mostRolledCount}×)") }
                                                if (is2d6) append(" • 7s: ${ps.sevensCount}")
                                            }
                                            LightText(
                                                text = line,
                                                variant = LightTextVariant.Detail,
                                                lighten = true,
                                                modifier = Modifier.padding(top = 2.dp),
                                            )
                                        }
                                        LightText(
                                            text = "Chart →",
                                            variant = LightTextVariant.Detail,
                                        )
                                    }
                                    if (idx < report.playerSummaries.lastIndex) {
                                        HorizontalDivider(thickness = 0.5.dp, color = content.copy(alpha = 0.18f))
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
private fun RollBarChartView(
    buckets: List<RollBucketStat>,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    val maxPct = max(
        1.0,
        buckets.maxOfOrNull { max(it.actualPercent, it.expectedPercent) } ?: 1.0,
    )

    LightScrollView(modifier = modifier) {
        buckets.forEach { b ->
            val actualFrac = (b.actualPercent / maxPct).toFloat().coerceIn(0f, 1f)
            val expectedFrac = (b.expectedPercent / maxPct).toFloat().coerceIn(0f, 1f)
            val pctText = "${b.actualPercent.roundToInt()}%"

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${b.sumValue}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(26.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(14.dp)
                        .border(0.5.dp, content.copy(alpha = 0.25f), RoundedCornerShape(2.dp)),
                ) {
                    // Subtle expected-value marker line inside the track
                    if (expectedFrac > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(expectedFrac)
                                .background(content.copy(alpha = 0.15f), RoundedCornerShape(2.dp)),
                        )
                    }
                    if (actualFrac > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(actualFrac)
                                .background(content, RoundedCornerShape(2.dp)),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${b.count} ($pctText)",
                    fontSize = 11.sp,
                    color = content.copy(alpha = 0.85f),
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(56.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        LightText(
            text = "Solid bar = Actual • Shaded band = Expected probability",
            variant = LightTextVariant.Detail,
            lighten = true,
        )
        Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
private fun RollLineGraphView(
    buckets: List<RollBucketStat>,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    val maxPct = max(
        10.0,
        ((buckets.maxOfOrNull { max(it.actualPercent, it.expectedPercent) } ?: 20.0) * 1.15),
    )

    Column(modifier = modifier) {
        // Legend + peak Y label
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LightText(
                text = "Peak ${maxPct.roundToInt()}%",
                variant = LightTextVariant.Detail,
                lighten = true,
            )
            LightText(
                text = "─── Actual   --- Expected",
                variant = LightTextVariant.Detail,
                lighten = true,
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Crisp Monochrome Canvas Line Graph
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .border(1.dp, content.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                .padding(horizontal = 10.dp, vertical = 12.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (buckets.size < 2) return@Canvas
                val w = size.width
                val h = size.height
                val stepX = w / (buckets.size - 1).toFloat()

                // Horizontal reference grid lines (25%, 50%, 75%)
                val gridColor = content.copy(alpha = 0.14f)
                listOf(0.25f, 0.5f, 0.75f, 1.0f).forEach { frac ->
                    val y = h * frac
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1f,
                    )
                }

                // Expected theoretical curve (dashed)
                val expectedPath = Path()
                buckets.forEachIndexed { i, b ->
                    val x = i * stepX
                    val y = h - ((b.expectedPercent / maxPct).toFloat().coerceIn(0f, 1f) * h)
                    if (i == 0) expectedPath.moveTo(x, y) else expectedPath.lineTo(x, y)
                }
                drawPath(
                    path = expectedPath,
                    color = content.copy(alpha = 0.55f),
                    style = Stroke(
                        width = 2.5f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                    ),
                )

                // Actual roll distribution line (solid + dots)
                val actualPath = Path()
                buckets.forEachIndexed { i, b ->
                    val x = i * stepX
                    val y = h - ((b.actualPercent / maxPct).toFloat().coerceIn(0f, 1f) * h)
                    if (i == 0) actualPath.moveTo(x, y) else actualPath.lineTo(x, y)
                }
                drawPath(
                    path = actualPath,
                    color = content,
                    style = Stroke(
                        width = 4f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                val dotRadius = if (buckets.size <= 15) 5.5f else 3.5f
                buckets.forEachIndexed { i, b ->
                    val x = i * stepX
                    val y = h - ((b.actualPercent / maxPct).toFloat().coerceIn(0f, 1f) * h)
                    drawCircle(
                        color = content,
                        radius = dotRadius,
                        center = Offset(x, y),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // X-axis sum labels
        val labelStep = when {
            buckets.size <= 13 -> 1
            buckets.size <= 25 -> 2
            else -> max(3, buckets.size / 8)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            buckets.forEachIndexed { idx, b ->
                val show = idx % labelStep == 0 || idx == buckets.lastIndex
                if (show) {
                    Text(
                        text = "${b.sumValue}",
                        fontSize = 10.sp,
                        color = content.copy(alpha = 0.8f),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

// -----------------------------------------------------------------------------
// Shared Minimalist Overlay Primitives
// -----------------------------------------------------------------------------

@Composable
private fun OverlayHeader(
    title: String,
    onDone: () -> Unit,
) {
    val content = LightThemeTokens.colors.content
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        LightText(
            text = title,
            variant = LightTextVariant.Subheading,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        )
        Box(
            modifier = Modifier
                .border(1.dp, content.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                .lightClickable(onClick = onDone)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            LightText(text = "Done", variant = LightTextVariant.Detail)
        }
    }
}

@Composable
private fun CompactPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val content = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background
    Box(
        modifier = Modifier
            .background(if (selected) content else bg, RoundedCornerShape(4.dp))
            .border(
                width = 1.dp,
                color = content.copy(alpha = if (selected) 1f else 0.5f),
                shape = RoundedCornerShape(4.dp),
            )
            .lightClickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) bg else content,
            maxLines = 1,
        )
    }
}

@Composable
private fun ModeSegmentButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val content = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background
    Box(
        modifier = modifier
            .background(if (selected) content else bg, RoundedCornerShape(5.dp))
            .border(
                width = 1.dp,
                color = content.copy(alpha = if (selected) 1f else 0.45f),
                shape = RoundedCornerShape(5.dp),
            )
            .lightClickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) bg else content,
            maxLines = 1,
        )
    }
}

@Composable
private fun OverlayStepBtn(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .border(
                width = 1.dp,
                color = LightThemeTokens.colors.content.copy(alpha = 0.55f),
                shape = RoundedCornerShape(5.dp),
            )
            .lightClickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        LightText(text = label, variant = LightTextVariant.Detail)
    }
}
