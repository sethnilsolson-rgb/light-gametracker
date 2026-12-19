package com.setholson.gametracker.data

import com.setholson.gametracker.GameTrackerEntryPoint
import com.setholson.gametracker.model.MoodSwingsState
import com.setholson.gametracker.model.MtgTableState
import com.setholson.gametracker.model.QuickGameShortcut
import com.setholson.gametracker.model.SavedScoreboardSession
import com.thelightphone.toolmanager.LightFileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class SavedGameStateBackupDto(
    val stateKey: String,
    val payloadJson: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class CachedMtgCardBackupDto(
    val nameKey: String,
    val displayName: String,
    val manaCost: String = "",
    val typeLine: String = "",
    val oracleText: String = "",
    val powerToughness: String = "",
    val rulingsJson: String = "[]",
    val cachedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class GameTrackerBackupDto(
    val formatVersion: Int = 1,
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val savedStates: List<SavedGameStateBackupDto> = emptyList(),
    val cachedCards: List<CachedMtgCardBackupDto> = emptyList(),
)

data class GameTrackerBackupMirrorStatus(
    val savedGamesCount: Int = 0,
    val totalRollsCount: Int = 0,
    val cachedCardsCount: Int = 0,
    val hasActiveMtg: Boolean = false,
    val hasActiveMoodSwings: Boolean = false,
    val lastSyncedEpochMs: Long? = null,
    val hasPendingImport: Boolean = false,
) {
    fun countsSummary(): String {
        val parts = mutableListOf<String>()
        if (savedGamesCount > 0) parts += "$savedGamesCount game${if (savedGamesCount == 1) "" else "s"}"
        if (totalRollsCount > 0) parts += "$totalRollsCount roll${if (totalRollsCount == 1) "" else "s"}"
        if (cachedCardsCount > 0) parts += "$cachedCardsCount MTG card${if (cachedCardsCount == 1) "" else "s"}"
        if (hasActiveMtg) parts += "MTG active"
        if (hasActiveMoodSwings) parts += "Mood Swings"
        return if (parts.isEmpty()) "No saved games yet" else parts.joinToString(" · ")
    }
}

data class GameTrackerBackupImportResult(
    val sessionsRestored: Int = 0,
    val statesRestored: Int = 0,
    val cardsRestored: Int = 0,
    val filesProcessed: Int = 0,
) {
    val hasChanges: Boolean
        get() = sessionsRestored > 0 || statesRestored > 0 || cardsRestored > 0

    operator fun plus(other: GameTrackerBackupImportResult): GameTrackerBackupImportResult =
        GameTrackerBackupImportResult(
            sessionsRestored = sessionsRestored + other.sessionsRestored,
            statesRestored = statesRestored + other.statesRestored,
            cardsRestored = cardsRestored + other.cardsRestored,
            filesProcessed = filesProcessed + other.filesProcessed,
        )

    fun summaryText(): String {
        val parts = mutableListOf<String>()
        if (sessionsRestored > 0) parts += "$sessionsRestored game${if (sessionsRestored == 1) "" else "s"}"
        if (statesRestored > 0) parts += "$statesRestored table state${if (statesRestored == 1) "" else "s"}"
        if (cardsRestored > 0) parts += "$cardsRestored MTG card${if (cardsRestored == 1) "" else "s"}"
        return if (parts.isEmpty()) {
            "Backup checked — already up to date"
        } else {
            "Restored " + parts.joinToString(", ")
        }
    }
}

/**
 * Portable JSON + Markdown + ZIP backup and Light Phone Dashboard / LightOS Cloud Backup
 * synchronization for Game Tracker (saved scoreboard games, dice roll history, active MTG table,
 * Mood Swings match, custom Home quick rows, and cached MTG card rulings).
 */
object GameTrackerBackup {

    const val BACKUP_JSON_NAME = "gametracker_backup.json"
    const val BACKUP_MD_NAME = "GameTracker_Summary.md"
    internal const val MIRROR_META_NAME = "gametracker_backup_mirror.meta"

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val compactJson = Json { ignoreUnknownKeys = true }
    private val importMutex = Mutex()
    private val mirrorMutex = Mutex()

    fun sharedRoot(filesDir: File): File =
        File(filesDir, LightFileProvider.SHARED_DIR).apply { if (!exists()) mkdirs() }

    fun backupDir(filesDir: File): File =
        File(sharedRoot(filesDir), GameTrackerEntryPoint.BACKUP_RELATIVE_DIR).apply { if (!exists()) mkdirs() }

    fun importDir(filesDir: File): File =
        File(sharedRoot(filesDir), GameTrackerEntryPoint.IMPORT_RELATIVE_DIR).apply { if (!exists()) mkdirs() }

    /**
     * Stored directly inside [filesDir] (NOT under `files/shared/`) so LightOS Cloud Backup
     * never mirrors this digest file. If a fresh install restores `gametracker_backup/gametracker_backup.json`
     * from LightOS Cloud Backup or a user replaces it via Dashboard, the digest won't match and
     * we auto-restore BEFORE syncing local state back out.
     */
    fun mirrorMetaFile(filesDir: File): File = File(filesDir, MIRROR_META_NAME)

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun hasExternalMirrorUpdate(filesDir: File): Boolean {
        val mirrorJson = File(backupDir(filesDir), BACKUP_JSON_NAME)
        if (!mirrorJson.isFile || mirrorJson.length() == 0L) return false
        val expectedHash = runCatching {
            mirrorMetaFile(filesDir).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.trim()
        }.getOrNull()
        val actualHash = runCatching { sha256Hex(mirrorJson.readBytes()) }.getOrNull() ?: return false
        return expectedHash == null || expectedHash != actualHash
    }

    fun cleanOldExportZips(filesDir: File, exportSubdir: String) {
        val dir = File(sharedRoot(filesDir), exportSubdir)
        if (!dir.isDirectory) return
        dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".zip", ignoreCase = true) }
            ?.forEach { runCatching { it.delete() } }
    }

    fun encodeBackupJson(dto: GameTrackerBackupDto): String = json.encodeToString(dto)

    fun decodeBackupJson(raw: String): GameTrackerBackupDto? =
        runCatching { json.decodeFromString<GameTrackerBackupDto>(raw) }.getOrNull()

    fun formatSummaryMarkdown(dto: GameTrackerBackupDto): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val statesByKey = dto.savedStates.associateBy { it.stateKey }

        val sessions = dto.savedStates
            .filter { it.stateKey.startsWith("scoreboard_session_") }
            .mapNotNull { runCatching { compactJson.decodeFromString<SavedScoreboardSession>(it.payloadJson) }.getOrNull() }
            .sortedByDescending { it.updatedAtMs }

        val mtg = statesByKey["mtg_table_state"]?.let {
            runCatching { compactJson.decodeFromString<MtgTableState>(it.payloadJson) }.getOrNull()
        }
        val moodSwings = statesByKey["mood_swings_state"]?.let {
            runCatching { compactJson.decodeFromString<MoodSwingsState>(it.payloadJson) }.getOrNull()
        }
        val row1 = QuickGameShortcut.resolve(statesByKey["home_quick_row_1"]?.payloadJson, QuickGameShortcut.DEFAULT_SLOT_1_ID)
        val row2 = QuickGameShortcut.resolve(statesByKey["home_quick_row_2"]?.payloadJson, QuickGameShortcut.DEFAULT_SLOT_2_ID)

        val totalRolls = sessions.sumOf { it.rolls.size }

        return buildString {
            appendLine("# Light Game Tracker Backup")
            appendLine()
            appendLine("- Exported: ${dateFmt.format(Date(dto.exportedAtEpochMs))}")
            appendLine("- Saved Games: ${sessions.size} ($totalRolls logged dice rolls)")
            appendLine("- Cached MTG Cards: ${dto.cachedCards.size}")
            appendLine("- Home Quick Rows: 1. ${row1.title} · 2. ${row2.title}")
            appendLine()

            if (sessions.isNotEmpty()) {
                appendLine("## Saved Scoreboard Games")
                appendLine()
                sessions.forEach { session ->
                    val status = if (session.isFinished) "Finished" else "In Progress"
                    val scores = session.state.players.joinToString(", ") { "${it.name}: ${it.score}" }
                    val rollNote = if (session.rolls.isNotEmpty()) " · ${session.rolls.size} rolls" else ""
                    appendLine("- **${session.title}** (${session.gameName}, $status$rollNote) — $scores")
                }
                appendLine()
            }

            if (mtg != null) {
                appendLine("## Active MTG Table")
                appendLine()
                appendLine("- Starting Life: ${mtg.startingLife} (${mtg.playerCount} players)")
                mtg.players.forEach { p ->
                    val extras = buildList {
                        if (p.poison > 0) add("Poison ${p.poison}")
                        if (p.commanderCasts > 0) add("Cmdr Casts ${p.commanderCasts}")
                    }.joinToString(" · ")
                    val suffix = if (extras.isNotEmpty()) " ($extras)" else ""
                    appendLine("- ${p.name}: ${p.life} life$suffix")
                }
                appendLine()
            }

            if (moodSwings != null) {
                appendLine("## Mood Swings Match")
                appendLine()
                appendLine("- Mode: ${moodSwings.mode.label} · Round ${moodSwings.roundNumber} (First to ${moodSwings.targetWins})")
                moodSwings.players.forEach { p ->
                    appendLine("- ${p.name}: ${p.roundWins} wins · Current round score ${p.currentRoundScore}")
                }
                appendLine()
            }

            if (dto.cachedCards.isNotEmpty()) {
                appendLine("## Cached MTG Cards (${dto.cachedCards.size})")
                appendLine()
                dto.cachedCards.sortedBy { it.displayName.lowercase(Locale.US) }.forEach { card ->
                    val mana = if (card.manaCost.isNotBlank()) " ${card.manaCost}" else ""
                    appendLine("- **${card.displayName}**$mana — ${card.typeLine}")
                }
            }
        }.trimEnd() + "\n"
    }

    fun exportZipBytes(dto: GameTrackerBackupDto): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            val readme = buildString {
                appendLine("Light Game Tracker — Portable Backup")
                appendLine("====================================")
                appendLine()
                appendLine("Contents:")
                appendLine("  - $BACKUP_JSON_NAME : Lossless backup of all saved games, dice roll stats, MTG table, Mood Swings, Home shortcuts, and cached MTG cards.")
                appendLine("  - $BACKUP_MD_NAME   : Human-readable summary of your saved games and scores.")
                appendLine()
                appendLine("To restore on any Light Phone:")
                appendLine("  1. Open the Light Phone Dashboard -> Game Tracker -> Restore / Import Backup.")
                appendLine("  2. Upload this .zip (or $BACKUP_JSON_NAME).")
                appendLine("  3. Open Game Tracker on your phone — everything merges automatically without duplicates.")
            }
            zos.putNextEntry(ZipEntry("README.txt"))
            zos.write(readme.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(BACKUP_JSON_NAME))
            zos.write(encodeBackupJson(dto).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(BACKUP_MD_NAME))
            zos.write(formatSummaryMarkdown(dto).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    suspend fun importFromZipBytes(
        bytes: ByteArray,
        repo: GameRepository,
    ): GameTrackerBackupImportResult = withContext(Dispatchers.IO) {
        var jsonText: String? = null
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val name = entry.name.substringAfterLast('/')
                        if (name.equals(BACKUP_JSON_NAME, ignoreCase = true) ||
                            (jsonText == null && name.endsWith(".json", ignoreCase = true))
                        ) {
                            jsonText = zis.readBytes().toString(Charsets.UTF_8)
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        val dto = jsonText?.let { decodeBackupJson(it) } ?: return@withContext GameTrackerBackupImportResult()
        repo.importBackupDto(dto).copy(filesProcessed = 1)
    }

    suspend fun restoreFromMirrorIfNeeded(repo: GameRepository): GameTrackerBackupImportResult =
        withContext(Dispatchers.IO) {
            val filesDir = repo.filesDirOrNull() ?: return@withContext GameTrackerBackupImportResult()
            importMutex.withLock {
                if (!hasExternalMirrorUpdate(filesDir)) {
                    return@withLock GameTrackerBackupImportResult()
                }
                val mirrorJson = File(backupDir(filesDir), BACKUP_JSON_NAME)
                val raw = runCatching { mirrorJson.readText(Charsets.UTF_8) }.getOrNull()
                    ?: return@withLock GameTrackerBackupImportResult()
                val dto = decodeBackupJson(raw) ?: return@withLock GameTrackerBackupImportResult()
                val imported = repo.importBackupDto(dto)
                imported.copy(filesProcessed = if (imported.hasChanges) 1 else 0)
            }
        }

    suspend fun importPendingDashboardFiles(repo: GameRepository): GameTrackerBackupImportResult =
        withContext(Dispatchers.IO) {
            val filesDir = repo.filesDirOrNull() ?: return@withContext GameTrackerBackupImportResult()
            importMutex.withLock {
                val dir = importDir(filesDir)
                val files = dir.listFiles()
                    ?.filter { it.isFile && !it.name.startsWith(".") }
                    ?.sortedBy { it.lastModified() }
                    ?: return@withLock GameTrackerBackupImportResult()

                var total = GameTrackerBackupImportResult()
                for (file in files) {
                    val lower = file.name.lowercase(Locale.US)
                    val res = when {
                        lower.endsWith(".zip") -> {
                            val bytes = runCatching { file.readBytes() }.getOrNull()
                            if (bytes != null) importFromZipBytes(bytes, repo) else GameTrackerBackupImportResult()
                        }
                        lower.endsWith(".json") -> {
                            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                            val dto = raw?.let { decodeBackupJson(it) }
                            if (dto != null) repo.importBackupDto(dto).copy(filesProcessed = 1)
                            else GameTrackerBackupImportResult()
                        }
                        else -> GameTrackerBackupImportResult()
                    }
                    if (res.filesProcessed > 0) {
                        runCatching { file.delete() }
                    }
                    total += res
                }
                total
            }
        }

    suspend fun syncSharedBackupMirror(repo: GameRepository) = withContext(Dispatchers.IO) {
        val filesDir = repo.filesDirOrNull() ?: return@withContext
        mirrorMutex.withLock {
            runCatching {
                val dir = backupDir(filesDir)
                val dto = repo.exportBackupSnapshotSync()
                val jsonBytes = encodeBackupJson(dto).toByteArray(Charsets.UTF_8)
                val mdBytes = formatSummaryMarkdown(dto).toByteArray(Charsets.UTF_8)

                writeAtomic(File(dir, BACKUP_JSON_NAME), jsonBytes)
                writeAtomic(File(dir, BACKUP_MD_NAME), mdBytes)
                writeAtomic(mirrorMetaFile(filesDir), sha256Hex(jsonBytes).toByteArray(Charsets.UTF_8))
            }
        }
    }

    /**
     * Full Dashboard sync cycle:
     * 1. Auto-restore from LightOS Cloud Backup / externally edited `gametracker_backup.json` FIRST.
     * 2. Process any `.zip` / `.json` uploads dropped into `import/`.
     * 3. Refresh the shared `gametracker_backup/` mirror + internal SHA-256 meta digest.
     */
    suspend fun syncWithDashboard(repo: GameRepository): GameTrackerBackupImportResult {
        val cloudRestored = restoreFromMirrorIfNeeded(repo)
        val imported = importPendingDashboardFiles(repo)
        syncSharedBackupMirror(repo)
        return cloudRestored + imported
    }

    suspend fun getMirrorStatus(repo: GameRepository): GameTrackerBackupMirrorStatus =
        withContext(Dispatchers.IO) {
            val sessions = runCatching { repo.listScoreboardSessions() }.getOrDefault(emptyList())
            val totalRolls = sessions.sumOf { it.rolls.size }
            val cachedCards = runCatching { repo.getAllCachedCardsCountSync() }.getOrDefault(0)
            val mtg = runCatching { repo.loadMtgState() }.getOrNull()
            val hasActiveMtg = mtg?.players?.any { it.life != mtg.startingLife } == true
            val ms = runCatching { repo.loadMoodSwingsState() }.getOrNull()
            val hasActiveMs = ms != null && ms.winnerId == null &&
                (ms.roundNumber > 1 || ms.players.any { it.currentRoundScore > 0 })

            val filesDir = repo.filesDirOrNull()
            val mirrorJson = filesDir?.let { File(backupDir(it), BACKUP_JSON_NAME) }
            val lastSynced = mirrorJson?.takeIf { it.isFile && it.length() > 0L }?.lastModified()
            val hasPending = filesDir?.let { dir ->
                val importFiles = importDir(dir).listFiles()?.any { f ->
                    f.isFile && !f.name.startsWith(".") &&
                        (f.name.endsWith(".zip", ignoreCase = true) || f.name.endsWith(".json", ignoreCase = true))
                } == true
                importFiles || hasExternalMirrorUpdate(dir)
            } ?: false

            GameTrackerBackupMirrorStatus(
                savedGamesCount = sessions.size,
                totalRollsCount = totalRolls,
                cachedCardsCount = cachedCards,
                hasActiveMtg = hasActiveMtg,
                hasActiveMoodSwings = hasActiveMs,
                lastSyncedEpochMs = lastSynced,
                hasPendingImport = hasPending,
            )
        }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        target.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            runCatching { tmp.delete() }
        }
    }
}
