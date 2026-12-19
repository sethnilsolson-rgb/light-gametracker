package com.setholson.gametracker

import com.setholson.gametracker.data.MtgRulesGuide
import com.setholson.gametracker.model.MtgCardDetail
import com.setholson.gametracker.model.MtgTableState
import com.setholson.gametracker.model.ScorePlayer
import com.setholson.gametracker.model.ScoreboardState
import com.setholson.gametracker.model.defaultMtgPlayers
import com.setholson.gametracker.ui.formatClockMillis
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameTrackerTest {

    @Test
    fun detectInteractions_deathtouchAndTrample() {
        val cardA = MtgCardDetail(
            name = "Questing Beast",
            manaCost = "{2}{G}{G}",
            typeLine = "Legendary Creature — Beast",
            oracleText = "Vigilance, deathtouch, haste",
        )
        val cardB = MtgCardDetail(
            name = "Rancor",
            manaCost = "{G}",
            typeLine = "Enchantment — Aura",
            oracleText = "Enchanted creature gets +2/+0 and has trample.",
        )

        val topics = MtgRulesGuide.detectInteractions(cardA, cardB)
        assertTrue(topics.any { it.id == "deathtouch_trample" })
    }

    @Test
    fun detectInteractions_bloodMoonAndUrborg() {
        val bloodMoon = MtgCardDetail(
            name = "Blood Moon",
            manaCost = "{2}{R}",
            typeLine = "Enchantment",
            oracleText = "Nonbasic lands are Mountains.",
        )
        val urborg = MtgCardDetail(
            name = "Urborg, Tomb of Yawgmoth",
            manaCost = "",
            typeLine = "Legendary Land",
            oracleText = "Each land is a Swamp in addition to its other land types.",
        )

        val topics = MtgRulesGuide.detectInteractions(bloodMoon, urborg)
        assertEquals("layers_timestamps", topics.first().id)
    }

    @Test
    fun detectInteractions_indestructibleVsMinusCounters() {
        val indestructible = MtgCardDetail(
            name = "Blightsteel Colossus",
            manaCost = "{12}",
            typeLine = "Artifact Creature — Phyrexian Golem",
            oracleText = "Trample, infect, indestructible",
        )
        val toxicDeluge = MtgCardDetail(
            name = "Toxic Deluge",
            manaCost = "{2}{B}",
            typeLine = "Sorcery",
            oracleText = "As an additional cost to cast this spell, pay X life. All creatures get -X/-X until end of turn.",
        )

        val topics = MtgRulesGuide.detectInteractions(indestructible, toxicDeluge)
        assertTrue(topics.any { it.id == "indestructible" })
    }

    @Test
    fun searchTopics_findsMonarchAndProtection() {
        val monarchResults = MtgRulesGuide.searchTopics("monarch")
        assertTrue(monarchResults.any { it.id == "monarch_initiative" })

        val protectionResults = MtgRulesGuide.searchTopics("D.E.B.T.")
        assertTrue(protectionResults.any { it.id == "protection_debt" })
    }

    @Test
    fun mtgAndScoreboardStates_serializeRoundTrip() {
        val json = Json { ignoreUnknownKeys = true }
        val mtg = MtgTableState(
            playerCount = 4,
            startingLife = 40,
            players = defaultMtgPlayers(4, 40).mapIndexed { i, p ->
                if (i == 0) p.copy(life = 34, poison = 3, commanderDamage = mapOf(2 to 7)) else p
            },
            showPoison = true,
            showMonarch = true,
            showCommanderDamage = true,
            monarchPlayerId = 2,
            firstPlayerId = 3,
        )
        val encodedMtg = json.encodeToString(mtg)
        val decodedMtg = json.decodeFromString<MtgTableState>(encodedMtg)
        assertEquals(mtg, decodedMtg)

        val board = ScoreboardState(
            gameName = "Catan (10 VP)",
            targetScore = 10,
            lowestWins = false,
            players = listOf(ScorePlayer(1, "Seth", 7, 2), ScorePlayer(2, "Alex", 5, 1)),
        )
        val encodedBoard = json.encodeToString(board)
        val decodedBoard = json.decodeFromString<ScoreboardState>(encodedBoard)
        assertEquals(board, decodedBoard)
    }

    @Test
    fun formatClockMillis_formatsMinutesAndTenths() {
        assertEquals("5:00", formatClockMillis(300_000L))
        assertEquals("0:20", formatClockMillis(20_000L))
        assertEquals("0:19.5", formatClockMillis(19_500L))
        assertEquals("0:00.0", formatClockMillis(0L))
    }

    @Test
    fun customPlayersAndDayNight_preservedInModelsAndGuide() {
        val players = defaultMtgPlayers(
            count = 5,
            startingLife = 40,
            existingNames = mapOf(1 to "Seth", 2 to "Alex"),
        )
        assertEquals(5, players.size)
        assertEquals("Seth", players[0].name)
        assertEquals("Alex", players[1].name)
        assertEquals("Player 5", players[4].name)

        val dayNightResults = MtgRulesGuide.searchTopics("daybound")
        assertTrue(dayNightResults.any { it.id == "day_night" })
    }

    @Test
    fun moodSwings_resolvesTiebreakByTurnOrderAndHurtFeelingsByLatestTurn() {
        // 3-player game where Player 2 (index 1) went 1st:
        // Turn order: P2 (1st), P3 (2nd), P1 (3rd).
        // P1 and P3 tie for highest (12); P3 went earlier (2nd vs 3rd), so P3 wins the tiebreak!
        // P2 has the lowest (8), so P2 gets Hurt Feelings.
        val initial = com.setholson.gametracker.model.MoodSwingsState(
            mode = com.setholson.gametracker.model.MoodSwingsMode.THREE_PLAYER,
            roundNumber = 1,
            firstPlayerIndex = 1,
            players = listOf(
                com.setholson.gametracker.model.MoodSwingsPlayer(1, "Seth", roundWins = 0, currentRoundScore = 12),
                com.setholson.gametracker.model.MoodSwingsPlayer(2, "Alex", roundWins = 0, currentRoundScore = 8),
                com.setholson.gametracker.model.MoodSwingsPlayer(3, "Maya", roundWins = 0, currentRoundScore = 12),
            ),
        )

        val afterR1 = com.setholson.gametracker.model.resolveMoodSwingsRound(initial)
        assertEquals(2, afterR1.roundNumber)
        assertEquals(2, afterR1.firstPlayerIndex) // Maya (index 2) won -> goes 1st next round
        assertEquals(1, afterR1.players[2].roundWins)
        assertEquals(12, afterR1.players[0].currentRoundScore) // scores persist between rounds!
        assertEquals(8, afterR1.players[1].currentRoundScore)
        assertEquals(12, afterR1.players[2].currentRoundScore)
        assertEquals(2, afterR1.hurtFeelingsPlayerId) // Alex had lowest
        assertTrue(afterR1.history.first().wonByTiebreak)
        assertEquals("Alex", afterR1.history.first().hurtFeelingsName)

        // Round 2: Maya (index 2) is 1st -> order: Maya (1st), Seth (2nd), Alex (3rd).
        // Maya scores 15, Seth & Alex tie for lowest at 9 -> Alex went LATEST (3rd) so Alex gets Hurt Feelings!
        val r2Input = afterR1.copy(
            players = afterR1.players.map { p ->
                when (p.id) {
                    3 -> p.copy(currentRoundScore = 15)
                    else -> p.copy(currentRoundScore = 9)
                }
            },
        )
        val afterR2 = com.setholson.gametracker.model.resolveMoodSwingsRound(r2Input)
        assertEquals(2, afterR2.players[2].roundWins)
        assertEquals(2, afterR2.hurtFeelingsPlayerId) // Alex went 3rd (latest) among tied-for-lowest

        // Round 3: Maya wins 3rd round -> match winner!
        val r3Input = afterR2.copy(
            players = afterR2.players.map { p ->
                if (p.id == 3) p.copy(currentRoundScore = 20) else p.copy(currentRoundScore = 10)
            },
        )
        val afterR3 = com.setholson.gametracker.model.resolveMoodSwingsRound(r3Input)
        assertEquals(3, afterR3.winnerId)
        assertEquals(3, afterR3.players[2].roundWins)
        assertEquals(null, afterR3.hurtFeelingsPlayerId)
    }

    @Test
    fun moodSwings_2PlayerAnd2v2DoNotAssignHurtFeelings() {
        val twoPlayer = com.setholson.gametracker.model.MoodSwingsState(
            mode = com.setholson.gametracker.model.MoodSwingsMode.TWO_PLAYER,
            players = listOf(
                com.setholson.gametracker.model.MoodSwingsPlayer(1, "Seth", currentRoundScore = 14),
                com.setholson.gametracker.model.MoodSwingsPlayer(2, "Alex", currentRoundScore = 9),
            ),
        )
        val next = com.setholson.gametracker.model.resolveMoodSwingsRound(twoPlayer)
        assertEquals(1, next.players[0].roundWins)
        assertEquals(null, next.hurtFeelingsPlayerId)
    }

    @Test
    fun scryfallCandidateRanking_handlesTyposPartialWordsAndFiltersNoise() {
        val pool = listOf(
            "Lightning Helix",
            "Lightning Bolt",
            "Lightning Greaves",
            "Doubling Season",
            "Blood Moon",
            "Sword of Fire and Ice",
            "Sword of Feast and Famine",
            "Sol Ring",
            "Rhystic Study",
            "Unrelated Goblin",
        )

        // Typo in first word ("Lightening Bolt") ranks Lightning Bolt #1
        val boltMatches = com.setholson.gametracker.data.ScryfallService.rankCardCandidates(
            query = "Lightening Bolt",
            candidates = pool,
            remoteConfirmed = pool.toSet(),
        )
        assertEquals("Lightning Bolt", boltMatches.first())

        // Partial out-of-order words ("sword fire ice") ranks Sword of Fire and Ice #1
        val swordMatches = com.setholson.gametracker.data.ScryfallService.rankCardCandidates(
            query = "sword fire ice",
            candidates = pool,
            remoteConfirmed = pool.toSet(),
        )
        assertEquals("Sword of Fire and Ice", swordMatches.first())

        // Offline typo ("Blod Mon") finds Blood Moon and excludes unrelated cards
        val offlineMatches = com.setholson.gametracker.data.ScryfallService.rankCardCandidates(
            query = "Blod Mon",
            candidates = pool,
            remoteConfirmed = emptySet(),
        )
        assertEquals("Blood Moon", offlineMatches.first())
        assertTrue("Unrelated Goblin" !in offlineMatches)

        // Missing vowel typo ("Doublng Seson") finds Doubling Season
        val seasonMatches = com.setholson.gametracker.data.ScryfallService.rankCardCandidates(
            query = "Doublng Seson",
            candidates = pool,
            remoteConfirmed = pool.toSet(),
        )
        assertEquals("Doubling Season", seasonMatches.first())
    }

    @Test
    fun catanBonusesTransferAndToggleAccurately() {
        val longestRoad = com.setholson.gametracker.model.ScoreboardPreset.CATAN.bonuses.first { it.id == "longest_road" }
        val largestArmy = com.setholson.gametracker.model.ScoreboardPreset.CATAN.bonuses.first { it.id == "largest_army" }

        val initial = com.setholson.gametracker.model.ScoreboardState(
            gameName = com.setholson.gametracker.model.ScoreboardPreset.CATAN.label,
            targetScore = 10,
            players = listOf(
                com.setholson.gametracker.model.ScorePlayer(1, "Seth", score = 4),
                com.setholson.gametracker.model.ScorePlayer(2, "Luke", score = 5),
            ),
        )

        // Assign Longest Road (+2) to Seth
        val s1 = com.setholson.gametracker.model.RollStatsCalculator.toggleBonus(initial, longestRoad, 1)
        assertEquals(6, s1.players.first { it.id == 1 }.score)
        assertEquals(5, s1.players.first { it.id == 2 }.score)
        assertEquals(listOf(1), s1.activeBonuses["longest_road"])

        // Transfer Longest Road from Seth to Luke: Seth -2, Luke +2
        val s2 = com.setholson.gametracker.model.RollStatsCalculator.toggleBonus(s1, longestRoad, 2)
        assertEquals(4, s2.players.first { it.id == 1 }.score)
        assertEquals(7, s2.players.first { it.id == 2 }.score)
        assertEquals(listOf(2), s2.activeBonuses["longest_road"])

        // Grant Largest Army (+2) to Luke as well (now holds both -> 9 VP)
        val s3 = com.setholson.gametracker.model.RollStatsCalculator.toggleBonus(s2, largestArmy, 2)
        assertEquals(9, s3.players.first { it.id == 2 }.score)

        // Tapping Longest Road on Luke again removes it (-2 -> 7 VP)
        val s4 = com.setholson.gametracker.model.RollStatsCalculator.toggleBonus(s3, longestRoad, 2)
        assertEquals(7, s4.players.first { it.id == 2 }.score)
        assertEquals(null, s4.activeBonuses["longest_road"])
        assertEquals(listOf(2), s4.activeBonuses["largest_army"])
    }

    @Test
    fun rollStatsCalculator_computesExactProbabilitiesPlayerFilterAndMultiGameAggregation() {
        val probs2d6 = com.setholson.gametracker.model.RollStatsCalculator.expectedProbabilities(2, 6)
        assertEquals(11, probs2d6.size)
        assertTrue(kotlin.math.abs(probs2d6.values.sum() - 1.0) < 1e-9)
        assertTrue(kotlin.math.abs((probs2d6[7] ?: 0.0) - (6.0 / 36.0)) < 1e-9)
        assertTrue(kotlin.math.abs((probs2d6[2] ?: 0.0) - (1.0 / 36.0)) < 1e-9)

        val probs3d6 = com.setholson.gametracker.model.RollStatsCalculator.expectedProbabilities(3, 6)
        assertEquals(16, probs3d6.size)
        assertTrue(kotlin.math.abs(probs3d6.values.sum() - 1.0) < 1e-9)

        val baseState = com.setholson.gametracker.model.ScoreboardState(
            gameName = "Catan (10 VP)",
            diceConfig = com.setholson.gametracker.model.DiceConfig(2, 6),
        )
        val game1 = com.setholson.gametracker.model.SavedScoreboardSession(
            id = "g1",
            title = "Catan 1",
            gameName = "Catan (10 VP)",
            createdAtMs = 1000L,
            updatedAtMs = 2000L,
            isFinished = true,
            state = baseState,
            rolls = listOf(
                com.setholson.gametracker.model.DiceRollRecord(1, 1001, listOf(3, 4), 7, 2, 6, 1, "Seth", false),
                com.setholson.gametracker.model.DiceRollRecord(2, 1002, emptyList(), 8, 2, 6, 2, "Luke", true),
                com.setholson.gametracker.model.DiceRollRecord(3, 1003, listOf(5, 2), 7, 2, 6, 1, "Seth", false),
            ),
        )
        val game2 = com.setholson.gametracker.model.SavedScoreboardSession(
            id = "g2",
            title = "Catan 2",
            gameName = "Catan (10 VP)",
            createdAtMs = 3000L,
            updatedAtMs = 4000L,
            isFinished = true,
            state = baseState,
            rolls = listOf(
                com.setholson.gametracker.model.DiceRollRecord(4, 3001, listOf(4, 4), 8, 2, 6, 1, "Seth", false),
                com.setholson.gametracker.model.DiceRollRecord(5, 3002, emptyList(), 6, 2, 6, 2, "Luke", true),
            ),
        )

        // Combined across both Catan games
        val combined = com.setholson.gametracker.model.RollStatsCalculator.computeDistribution(listOf(game1, game2))
        assertEquals(5, combined.totalRolls)
        assertEquals(2, combined.manualRolls)
        assertEquals(2, combined.buckets.first { it.sumValue == 7 }.count)
        assertEquals(2, combined.buckets.first { it.sumValue == 8 }.count)
        assertEquals(1, combined.buckets.first { it.sumValue == 6 }.count)
        assertEquals(2, combined.playerSummaries.size)
        assertEquals("Seth", combined.playerSummaries[0].playerName)
        assertEquals(3, combined.playerSummaries[0].rollCount)
        assertEquals(2, combined.playerSummaries[0].sevensCount)

        // Filtered to Luke across combined games
        val lukeOnly = com.setholson.gametracker.model.RollStatsCalculator.computeDistribution(
            sessions = listOf(game1, game2),
            playerNameFilter = "Luke",
        )
        assertEquals(2, lukeOnly.totalRolls)
        assertEquals(2, lukeOnly.manualRolls)
        assertEquals(7.0, lukeOnly.average, 1e-9)
    }

    @Test
    fun wheelMultiClickClassifierDetectsDoubleClickImmediatelyAndSessionPersists() {
        val classifier = com.setholson.gametracker.ui.WheelMultiClickClassifier()
        assertTrue(classifier.onPress(1000L) is com.setholson.gametracker.ui.WheelPressDecision.ScheduleSingle)
        assertTrue(classifier.onPress(1180L) is com.setholson.gametracker.ui.WheelPressDecision.TriggerDoubleNow)
        com.setholson.gametracker.ui.WheelModeSession.set(true)
        assertTrue(com.setholson.gametracker.ui.WheelModeSession.isActive)
        com.setholson.gametracker.ui.WheelModeSession.set(false)
    }

    @Test
    fun dashboardManifestExposesAutoSyncedBackupImportAndExportJobWithHeaderText() {
        val manifest = GameTrackerEntryPoint.getToolManagerManifest()
        assertEquals("Game Tracker", manifest.title)
        assertEquals(3, manifest.roots.size)

        val backupNode = manifest.roots[0] as com.thelightphone.toolmanager.ClientLeafNode
        assertTrue(backupNode.canBeBackedUp)
        val backupSpec = backupNode.spec as com.thelightphone.toolmanager.FileBrowserSpec
        assertEquals("gametracker_backup", backupSpec.path)
        assertTrue(backupSpec.headerText?.isNotBlank() == true)

        val importNode = manifest.roots[1] as com.thelightphone.toolmanager.ClientLeafNode
        assertFalse(importNode.canBeBackedUp)
        val importSpec = importNode.spec as com.thelightphone.toolmanager.FileBrowserSpec
        assertEquals("import", importSpec.path)
        assertTrue(importSpec.headerText?.isNotBlank() == true)

        val exportNode = manifest.roots[2] as com.thelightphone.toolmanager.ClientLeafNode
        val exportSpec = exportNode.spec as com.thelightphone.toolmanager.JobSpec
        assertEquals(GAMETRACKER_EXPORT_JOB_KEY, exportSpec.path)
        assertTrue(exportSpec.headerText?.isNotBlank() == true)
    }

    @Test
    fun backupJsonMarkdownZipRoundTripAndCloudMirrorChangeDetection() {
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        val session = com.setholson.gametracker.model.SavedScoreboardSession(
            id = "catan_friday",
            title = "Friday Catan",
            gameName = "Catan (10 VP)",
            createdAtMs = 1000L,
            updatedAtMs = 5000L,
            isFinished = false,
            state = com.setholson.gametracker.model.ScoreboardState(
                sessionId = "catan_friday",
                gameName = "Catan (10 VP)",
                players = listOf(
                    com.setholson.gametracker.model.ScorePlayer(1, "Seth", 8),
                    com.setholson.gametracker.model.ScorePlayer(2, "Luke", 7),
                ),
            ),
            rolls = listOf(
                com.setholson.gametracker.model.DiceRollRecord(1, 2000L, listOf(4, 3), 7, 2, 6, 1, "Seth"),
            ),
        )
        val dto = com.setholson.gametracker.data.GameTrackerBackupDto(
            exportedAtEpochMs = 9999L,
            savedStates = listOf(
                com.setholson.gametracker.data.SavedGameStateBackupDto(
                    stateKey = "scoreboard_session_catan_friday",
                    payloadJson = json.encodeToString(com.setholson.gametracker.model.SavedScoreboardSession.serializer(), session),
                    updatedAt = 5000L,
                ),
            ),
            cachedCards = listOf(
                com.setholson.gametracker.data.CachedMtgCardBackupDto(
                    nameKey = "sol ring",
                    displayName = "Sol Ring",
                    manaCost = "{1}",
                    typeLine = "Artifact",
                    oracleText = "{T}: Add {C}{C}.",
                ),
            ),
        )

        val encoded = com.setholson.gametracker.data.GameTrackerBackup.encodeBackupJson(dto)
        val decoded = com.setholson.gametracker.data.GameTrackerBackup.decodeBackupJson(encoded)
        assertNotNull(decoded)
        val nonNullDecoded = requireNotNull(decoded)
        assertEquals(1, nonNullDecoded.savedStates.size)
        assertEquals("Sol Ring", nonNullDecoded.cachedCards.single().displayName)

        val md = com.setholson.gametracker.data.GameTrackerBackup.formatSummaryMarkdown(dto)
        assertTrue(md.contains("Friday Catan"))
        assertTrue(md.contains("Seth: 8"))
        assertTrue(md.contains("Sol Ring"))

        val zipBytes = com.setholson.gametracker.data.GameTrackerBackup.exportZipBytes(dto)
        assertTrue(zipBytes.isNotEmpty())
        val entries = mutableSetOf<String>()
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries += entry.name
                entry = zis.nextEntry
            }
        }
        assertTrue("README.txt" in entries)
        assertTrue(com.setholson.gametracker.data.GameTrackerBackup.BACKUP_JSON_NAME in entries)
        assertTrue(com.setholson.gametracker.data.GameTrackerBackup.BACKUP_MD_NAME in entries)

        // Cloud Backup external mirror detection via internal SHA-256 meta file
        val tmpDir = java.nio.file.Files.createTempDirectory("gametracker-backup-test").toFile()
        try {
            assertFalse(com.setholson.gametracker.data.GameTrackerBackup.hasExternalMirrorUpdate(tmpDir))
            val mirrorFile = java.io.File(
                com.setholson.gametracker.data.GameTrackerBackup.backupDir(tmpDir),
                com.setholson.gametracker.data.GameTrackerBackup.BACKUP_JSON_NAME,
            )
            mirrorFile.writeText(encoded)
            // No meta file yet -> simulates fresh install restored from LightOS Cloud Backup
            assertTrue(com.setholson.gametracker.data.GameTrackerBackup.hasExternalMirrorUpdate(tmpDir))

            // Writing matching digest clears external update flag
            com.setholson.gametracker.data.GameTrackerBackup.mirrorMetaFile(tmpDir)
                .writeText(com.setholson.gametracker.data.GameTrackerBackup.sha256Hex(mirrorFile.readBytes()))
            assertFalse(com.setholson.gametracker.data.GameTrackerBackup.hasExternalMirrorUpdate(tmpDir))

            // Editing mirror externally triggers auto-restore again
            mirrorFile.writeText("$encoded\n")
            assertTrue(com.setholson.gametracker.data.GameTrackerBackup.hasExternalMirrorUpdate(tmpDir))

            // Stale export ZIP cleanup
            val exportDir = java.io.File(
                com.setholson.gametracker.data.GameTrackerBackup.sharedRoot(tmpDir),
                GAMETRACKER_EXPORT_JOB_KEY,
            ).apply { mkdirs() }
            val oldZip = java.io.File(exportDir, "GameTracker-Backup-2026-01-01.zip").apply { writeBytes(zipBytes) }
            assertTrue(oldZip.exists())
            com.setholson.gametracker.data.GameTrackerBackup.cleanOldExportZips(tmpDir, GAMETRACKER_EXPORT_JOB_KEY)
            assertFalse(oldZip.exists())
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
