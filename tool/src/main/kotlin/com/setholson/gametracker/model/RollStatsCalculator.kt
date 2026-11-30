package com.setholson.gametracker.model

import java.util.Locale
import kotlin.math.pow

data class RollBucketStat(
    val sumValue: Int,
    val count: Int,
    val actualPercent: Double,
    val expectedPercent: Double,
)

data class PlayerRollSummary(
    val playerName: String,
    val rollCount: Int,
    val average: Double,
    val mostRolledSum: Int?,
    val mostRolledCount: Int,
    val sevensCount: Int,
)

data class RollDistributionReport(
    val diceConfig: DiceConfig,
    val totalRolls: Int,
    val manualRolls: Int,
    val average: Double,
    val minObserved: Int?,
    val maxObserved: Int?,
    val buckets: List<RollBucketStat>,
    val playerSummaries: List<PlayerRollSummary>,
    val hottestSum: Int?,
    val coldestSum: Int?,
)

/**
 * Pure-Kotlin logic for:
 * 1. Toggling / transferring game-specific bonus awards (e.g., Catan Longest Road +2 & Largest Army +2)
 * 2. Computing exact theoretical NdS dice distributions via dynamic programming
 * 3. Aggregating roll distributions across single games, filtered by player, or combined across N games
 */
object RollStatsCalculator {

    /**
     * Toggles [bonus] for [playerId] on [state]:
     * - If [playerId] already holds [bonus], removes it and subtracts [bonus.points].
     * - If [bonus.mutuallyExclusive] is true and another player holds it, transfers the bonus
     *   by subtracting [bonus.points] from the previous holder and adding [bonus.points] to [playerId].
     * - Otherwise simply grants [bonus] and adds [bonus.points] to [playerId].
     */
    fun toggleBonus(
        state: ScoreboardState,
        bonus: ScoreboardBonusDef,
        playerId: Int,
    ): ScoreboardState {
        if (state.players.none { it.id == playerId }) return state
        val currentHolders = state.activeBonuses[bonus.id].orEmpty()
        val alreadyHolds = playerId in currentHolders

        val deltas = HashMap<Int, Int>()
        val nextHolders: List<Int> = when {
            alreadyHolds -> {
                deltas[playerId] = -bonus.points
                currentHolders.filterNot { it == playerId }
            }
            bonus.mutuallyExclusive -> {
                currentHolders.forEach { prevId ->
                    deltas[prevId] = (deltas[prevId] ?: 0) - bonus.points
                }
                deltas[playerId] = (deltas[playerId] ?: 0) + bonus.points
                listOf(playerId)
            }
            else -> {
                deltas[playerId] = bonus.points
                (currentHolders + playerId).distinct()
            }
        }

        val nextBonuses = state.activeBonuses.toMutableMap()
        if (nextHolders.isEmpty()) {
            nextBonuses.remove(bonus.id)
        } else {
            nextBonuses[bonus.id] = nextHolders
        }

        val updatedPlayers = state.players.map { p ->
            val d = deltas[p.id]
            if (d != null && d != 0) {
                p.copy(score = p.score + d, lastDelta = d)
            } else {
                p
            }
        }

        return state.copy(
            players = updatedPlayers,
            activeBonuses = nextBonuses,
        )
    }

    /**
     * Returns exact theoretical probabilities (0.0..1.0) for each sum of [diceCount] dice with [sides] faces.
     */
    fun expectedProbabilities(diceCount: Int, sides: Int): Map<Int, Double> {
        val n = diceCount.coerceIn(1, 10)
        val s = sides.coerceIn(2, 20)
        var ways = DoubleArray(1) { 1.0 }
        repeat(n) {
            val next = DoubleArray(ways.size + s)
            for (sum in ways.indices) {
                val c = ways[sum]
                if (c == 0.0) continue
                for (face in 1..s) {
                    next[sum + face] += c
                }
            }
            ways = next
        }
        val totalOutcomes = s.toDouble().pow(n.toDouble())
        val out = LinkedHashMap<Int, Double>()
        for (sum in n..(n * s)) {
            out[sum] = ways[sum] / totalOutcomes
        }
        return out
    }

    /**
     * Combines rolls across one or more [sessions], optionally filtered to [playerNameFilter]
     * (case-insensitive trimmed match) and matching [targetDice] if multiple dice configs exist.
     */
    fun computeDistribution(
        sessions: List<SavedScoreboardSession>,
        fallbackDice: DiceConfig = DiceConfig(2, 6),
        playerNameFilter: String? = null,
    ): RollDistributionReport {
        val allRolls = sessions.flatMap { it.rolls }
        return computeFromRolls(
            rolls = allRolls,
            fallbackDice = fallbackDice,
            playerNameFilter = playerNameFilter,
        )
    }

    fun computeFromRolls(
        rolls: List<DiceRollRecord>,
        fallbackDice: DiceConfig = DiceConfig(2, 6),
        playerNameFilter: String? = null,
    ): RollDistributionReport {
        // Choose dominant DiceConfig from the selected rolls (or fallback if empty)
        val dominantDice = rolls
            .groupingBy { DiceConfig(it.diceCount.coerceAtLeast(1), it.sides.coerceAtLeast(2)) }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?: fallbackDice

        val matchingDiceRolls = rolls.filter {
            it.diceCount == dominantDice.diceCount && it.sides == dominantDice.sides
        }

        // Player summaries are computed across ALL matching-dice rolls so the player list stays visible
        val playerSummaries = matchingDiceRolls
            .groupBy { normalizePlayerName(it.playerName) }
            .map { (name, pRolls) ->
                val countBySum = pRolls.groupingBy { it.total }.eachCount()
                val top = countBySum.maxWithOrNull(
                    compareBy<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key }
                )
                PlayerRollSummary(
                    playerName = name,
                    rollCount = pRolls.size,
                    average = pRolls.map { it.total }.average(),
                    mostRolledSum = top?.key,
                    mostRolledCount = top?.value ?: 0,
                    sevensCount = countBySum[7] ?: 0,
                )
            }
            .sortedWith(
                compareByDescending<PlayerRollSummary> { it.rollCount }
                    .thenBy { it.playerName.lowercase(Locale.US) }
            )

        val normFilter = playerNameFilter?.trim()?.takeIf { it.isNotEmpty() }
        val filtered = if (normFilter != null) {
            matchingDiceRolls.filter {
                normalizePlayerName(it.playerName).equals(normFilter, ignoreCase = true)
            }
        } else {
            matchingDiceRolls
        }

        val expected = expectedProbabilities(dominantDice.diceCount, dominantDice.sides)
        val counts = filtered.groupingBy { it.total }.eachCount()
        val total = filtered.size

        val buckets = (dominantDice.minSum..dominantDice.maxSum).map { sum ->
            val c = counts[sum] ?: 0
            val actualPct = if (total > 0) (c.toDouble() / total.toDouble()) * 100.0 else 0.0
            val expPct = (expected[sum] ?: 0.0) * 100.0
            RollBucketStat(
                sumValue = sum,
                count = c,
                actualPercent = actualPct,
                expectedPercent = expPct,
            )
        }

        val hottest = if (total > 0) {
            buckets.maxWithOrNull(compareBy<RollBucketStat> { it.count }.thenBy { it.sumValue })?.sumValue
        } else null
        val coldest = if (total > 0) {
            buckets.minWithOrNull(compareBy<RollBucketStat> { it.count }.thenBy { it.sumValue })?.sumValue
        } else null

        return RollDistributionReport(
            diceConfig = dominantDice,
            totalRolls = total,
            manualRolls = filtered.count { it.isManual },
            average = if (total > 0) filtered.map { it.total }.average() else 0.0,
            minObserved = filtered.minOfOrNull { it.total },
            maxObserved = filtered.maxOfOrNull { it.total },
            buckets = buckets,
            playerSummaries = playerSummaries,
            hottestSum = hottest,
            coldestSum = coldest,
        )
    }

    private fun normalizePlayerName(raw: String): String =
        raw.trim().ifBlank { "Unassigned" }
}
