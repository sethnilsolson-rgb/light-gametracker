package com.setholson.gametracker.data

import com.setholson.gametracker.db.CachedMtgCardEntity
import com.setholson.gametracker.db.GameDatabase
import com.setholson.gametracker.db.SavedGameStateEntity
import com.setholson.gametracker.model.MoodSwingsState
import com.setholson.gametracker.model.MtgCardDetail
import com.setholson.gametracker.model.MtgCardRuling
import com.setholson.gametracker.model.MtgTableState
import com.setholson.gametracker.model.QuickGameShortcut
import com.setholson.gametracker.model.SavedScoreboardSession
import com.setholson.gametracker.model.ScoreboardState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

class GameRepository(
    private val database: GameDatabase,
    @Volatile private var filesDir: File? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun attachFilesDir(dir: File?) {
        if (dir != null) filesDir = dir
    }

    fun filesDirOrNull(): File? = filesDir

    fun syncBackupMirrorAsync() {
        if (filesDir == null) return
        ioScope.launch {
            runCatching { GameTrackerBackup.syncSharedBackupMirror(this@GameRepository) }
        }
    }

    private fun normalizeCardKey(name: String): String =
        name.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")

    // -------------------------------------------------------------------------
    // Persistent MTG & Scoreboard States (zero battery cost, survives restarts)
    // -------------------------------------------------------------------------

    suspend fun loadMtgState(): MtgTableState? = withContext(Dispatchers.IO) {
        val raw = database.gameDao().getStateJson(KEY_MTG_STATE) ?: return@withContext null
        runCatching { json.decodeFromString<MtgTableState>(raw) }.getOrNull()
    }

    suspend fun saveMtgState(state: MtgTableState) = withContext(Dispatchers.IO) {
        runCatching {
            database.gameDao().saveState(
                SavedGameStateEntity(KEY_MTG_STATE, json.encodeToString(state))
            )
            syncBackupMirrorAsync()
        }
    }

    suspend fun loadScoreboardState(): ScoreboardState? = withContext(Dispatchers.IO) {
        val raw = database.gameDao().getStateJson(KEY_SCOREBOARD_STATE) ?: return@withContext null
        runCatching { json.decodeFromString<ScoreboardState>(raw) }.getOrNull()
    }

    suspend fun saveScoreboardState(state: ScoreboardState) = withContext(Dispatchers.IO) {
        runCatching {
            database.gameDao().saveState(
                SavedGameStateEntity(KEY_SCOREBOARD_STATE, json.encodeToString(state))
            )
            syncBackupMirrorAsync()
        }
    }

    // -------------------------------------------------------------------------
    // Multi-Game Saved Scoreboard Sessions (with Dice Roll History)
    // -------------------------------------------------------------------------

    suspend fun listScoreboardSessions(): List<SavedScoreboardSession> = withContext(Dispatchers.IO) {
        val indexRaw = database.gameDao().getStateJson(KEY_SCOREBOARD_SESSION_INDEX)
        val ids = if (indexRaw != null) {
            runCatching { json.decodeFromString<List<String>>(indexRaw) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        ids.mapNotNull { id ->
            val raw = database.gameDao().getStateJson(sessionKey(id)) ?: return@mapNotNull null
            runCatching { json.decodeFromString<SavedScoreboardSession>(raw) }.getOrNull()
        }.sortedByDescending { it.updatedAtMs }
    }

    suspend fun getActiveScoreboardSessionId(): String? = withContext(Dispatchers.IO) {
        database.gameDao().getStateJson(KEY_SCOREBOARD_ACTIVE_SESSION_ID)?.takeIf { it.isNotBlank() }
    }

    suspend fun setActiveScoreboardSessionId(sessionId: String) = withContext(Dispatchers.IO) {
        runCatching {
            database.gameDao().saveState(SavedGameStateEntity(KEY_SCOREBOARD_ACTIVE_SESSION_ID, sessionId))
            syncBackupMirrorAsync()
        }
    }

    suspend fun loadScoreboardSession(sessionId: String): SavedScoreboardSession? = withContext(Dispatchers.IO) {
        val raw = database.gameDao().getStateJson(sessionKey(sessionId)) ?: return@withContext null
        runCatching { json.decodeFromString<SavedScoreboardSession>(raw) }.getOrNull()
    }

    suspend fun saveScoreboardSession(session: SavedScoreboardSession) = withContext(Dispatchers.IO) {
        runCatching {
            database.gameDao().saveState(
                SavedGameStateEntity(sessionKey(session.id), json.encodeToString(session))
            )
            database.gameDao().saveState(
                SavedGameStateEntity(KEY_SCOREBOARD_STATE, json.encodeToString(session.state))
            )
            val indexRaw = database.gameDao().getStateJson(KEY_SCOREBOARD_SESSION_INDEX)
            val existingIds = if (indexRaw != null) {
                runCatching { json.decodeFromString<List<String>>(indexRaw) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val nextIds = (listOf(session.id) + existingIds).distinct().take(100)
            database.gameDao().saveState(
                SavedGameStateEntity(KEY_SCOREBOARD_SESSION_INDEX, json.encodeToString(nextIds))
            )
            syncBackupMirrorAsync()
        }
    }

    suspend fun deleteScoreboardSession(sessionId: String) = withContext(Dispatchers.IO) {
        runCatching {
            database.gameDao().deleteState(sessionKey(sessionId))
            val indexRaw = database.gameDao().getStateJson(KEY_SCOREBOARD_SESSION_INDEX)
            val existingIds = if (indexRaw != null) {
                runCatching { json.decodeFromString<List<String>>(indexRaw) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val nextIds = existingIds.filterNot { it == sessionId }
            database.gameDao().saveState(
                SavedGameStateEntity(KEY_SCOREBOARD_SESSION_INDEX, json.encodeToString(nextIds))
            )
            val activeId = database.gameDao().getStateJson(KEY_SCOREBOARD_ACTIVE_SESSION_ID)
            if (activeId == sessionId) {
                database.gameDao().saveState(
                    SavedGameStateEntity(KEY_SCOREBOARD_ACTIVE_SESSION_ID, nextIds.firstOrNull().orEmpty())
                )
            }
            syncBackupMirrorAsync()
        }
    }

    private fun sessionKey(id: String): String = "scoreboard_session_$id"

    suspend fun loadMoodSwingsState(): MoodSwingsState? = withContext(Dispatchers.IO) {
        val raw = database.gameDao().getStateJson(KEY_MOOD_SWINGS_STATE) ?: return@withContext null
        runCatching { json.decodeFromString<MoodSwingsState>(raw) }.getOrNull()
    }

    suspend fun saveMoodSwingsState(state: MoodSwingsState) = withContext(Dispatchers.IO) {
        runCatching {
            database.gameDao().saveState(
                SavedGameStateEntity(KEY_MOOD_SWINGS_STATE, json.encodeToString(state))
            )
            syncBackupMirrorAsync()
        }
    }

    suspend fun loadQuickRowShortcut(slot: Int): QuickGameShortcut = withContext(Dispatchers.IO) {
        val key = if (slot == 1) KEY_QUICK_ROW_1 else KEY_QUICK_ROW_2
        val fallback = if (slot == 1) QuickGameShortcut.DEFAULT_SLOT_1_ID else QuickGameShortcut.DEFAULT_SLOT_2_ID
        val stored = runCatching { database.gameDao().getStateJson(key) }.getOrNull()
        QuickGameShortcut.resolve(stored, fallback)
    }

    suspend fun saveQuickRowShortcut(slot: Int, shortcutId: String) = withContext(Dispatchers.IO) {
        val key = if (slot == 1) KEY_QUICK_ROW_1 else KEY_QUICK_ROW_2
        runCatching {
            database.gameDao().saveState(SavedGameStateEntity(key, shortcutId))
            syncBackupMirrorAsync()
        }
    }

    // -------------------------------------------------------------------------
    // MTG Card & Official Rulings (Offline Cache First -> Scryfall On Demand)
    // -------------------------------------------------------------------------

    suspend fun getRecentCachedCards(): List<MtgCardDetail> = withContext(Dispatchers.IO) {
        database.gameDao().getRecentCards().map { it.toDetail() }
    }

    suspend fun autocompleteCardNames(query: String): List<String> = withContext(Dispatchers.IO) {
        val key = normalizeCardKey(query)
        if (key.length < 2) return@withContext emptyList()
        val localNames = database.gameDao().getAllCachedCardNames()
        ScryfallService.suggestCardNames(query = query, localCachedNames = localNames, limit = 12)
    }

    suspend fun lookupCard(query: String, forceRefresh: Boolean = false): Result<MtgCardDetail> =
        withContext(Dispatchers.IO) {
            val key = normalizeCardKey(query)
            if (key.isBlank()) return@withContext Result.failure(IllegalArgumentException("Enter a card name."))

            if (!forceRefresh) {
                database.gameDao().getCardExact(key)?.let { cached ->
                    return@withContext Result.success(cached.toDetail())
                }
            }

            val remote = ScryfallService.fetchCardWithRulings(query)
            remote.onSuccess { detail ->
                val entity = CachedMtgCardEntity(
                    nameKey = normalizeCardKey(detail.name),
                    displayName = detail.name,
                    manaCost = detail.manaCost,
                    typeLine = detail.typeLine,
                    oracleText = detail.oracleText,
                    powerToughness = detail.powerToughness.orEmpty(),
                    rulingsJson = json.encodeToString(detail.rulings),
                )
                database.gameDao().upsertCard(entity)
                syncBackupMirrorAsync()
            }
            remote
        }

    // -------------------------------------------------------------------------
    // Light Phone Dashboard / Cloud Backup Export & Deduplicated Restore
    // -------------------------------------------------------------------------

    suspend fun getAllCachedCardsCountSync(): Int = withContext(Dispatchers.IO) {
        runCatching { database.gameDao().getAllCachedCards().size }.getOrDefault(0)
    }

    suspend fun exportBackupSnapshotSync(): GameTrackerBackupDto = withContext(Dispatchers.IO) {
        val dao = database.gameDao()
        val states = dao.getAllStates().map {
            SavedGameStateBackupDto(
                stateKey = it.stateKey,
                payloadJson = it.payloadJson,
                updatedAt = it.updatedAt,
            )
        }
        val cards = dao.getAllCachedCards().map {
            CachedMtgCardBackupDto(
                nameKey = it.nameKey,
                displayName = it.displayName,
                manaCost = it.manaCost,
                typeLine = it.typeLine,
                oracleText = it.oracleText,
                powerToughness = it.powerToughness,
                rulingsJson = it.rulingsJson,
                cachedAt = it.cachedAt,
            )
        }
        GameTrackerBackupDto(
            formatVersion = 1,
            exportedAtEpochMs = System.currentTimeMillis(),
            savedStates = states,
            cachedCards = cards,
        )
    }

    suspend fun importBackupDto(dto: GameTrackerBackupDto): GameTrackerBackupImportResult =
        withContext(Dispatchers.IO) {
            val dao = database.gameDao()
            val existingStates = dao.getAllStates().associateBy { it.stateKey }.toMutableMap()
            val existingCards = dao.getAllCachedCards().associateBy { it.nameKey }

            var sessionsRestored = 0
            var statesRestored = 0
            var cardsRestored = 0

            for (incoming in dto.savedStates) {
                if (incoming.stateKey == KEY_SCOREBOARD_SESSION_INDEX) continue

                val local = existingStates[incoming.stateKey]
                if (incoming.stateKey.startsWith("scoreboard_session_")) {
                    val incomingSession = runCatching {
                        json.decodeFromString<SavedScoreboardSession>(incoming.payloadJson)
                    }.getOrNull() ?: continue
                    val localSession = local?.let {
                        runCatching { json.decodeFromString<SavedScoreboardSession>(it.payloadJson) }.getOrNull()
                    }
                    val shouldWrite = localSession == null ||
                        incomingSession.updatedAtMs > localSession.updatedAtMs ||
                        (incomingSession.updatedAtMs == localSession.updatedAtMs &&
                            incomingSession.rolls.size > localSession.rolls.size)
                    if (shouldWrite) {
                        val entity = SavedGameStateEntity(
                            stateKey = incoming.stateKey,
                            payloadJson = incoming.payloadJson,
                            updatedAt = maxOf(incoming.updatedAt, incomingSession.updatedAtMs),
                        )
                        dao.saveState(entity)
                        existingStates[incoming.stateKey] = entity
                        sessionsRestored++
                    }
                } else {
                    val shouldWrite = local == null ||
                        (incoming.updatedAt > local.updatedAt && incoming.payloadJson != local.payloadJson)
                    if (shouldWrite) {
                        val entity = SavedGameStateEntity(
                            stateKey = incoming.stateKey,
                            payloadJson = incoming.payloadJson,
                            updatedAt = incoming.updatedAt,
                        )
                        dao.saveState(entity)
                        existingStates[incoming.stateKey] = entity
                        statesRestored++
                    }
                }
            }

            // Rebuild scoreboard_sessions_index as the deduplicated union of all saved sessions
            val allSessionPairs = existingStates.values
                .filter { it.stateKey.startsWith("scoreboard_session_") }
                .mapNotNull { entity ->
                    runCatching { json.decodeFromString<SavedScoreboardSession>(entity.payloadJson) }
                        .getOrNull()
                        ?.let { it.id to it.updatedAtMs }
                }
                .sortedByDescending { it.second }
                .map { it.first }
                .distinct()
                .take(100)
            if (allSessionPairs.isNotEmpty()) {
                dao.saveState(
                    SavedGameStateEntity(
                        stateKey = KEY_SCOREBOARD_SESSION_INDEX,
                        payloadJson = json.encodeToString(allSessionPairs),
                    )
                )
            }

            for (incomingCard in dto.cachedCards) {
                val key = normalizeCardKey(incomingCard.nameKey.ifBlank { incomingCard.displayName })
                if (key.isBlank()) continue
                val localCard = existingCards[key]
                val shouldWrite = localCard == null ||
                    (incomingCard.cachedAt > localCard.cachedAt &&
                        (incomingCard.rulingsJson != localCard.rulingsJson ||
                            incomingCard.oracleText != localCard.oracleText))
                if (shouldWrite) {
                    dao.upsertCard(
                        CachedMtgCardEntity(
                            nameKey = key,
                            displayName = incomingCard.displayName,
                            manaCost = incomingCard.manaCost,
                            typeLine = incomingCard.typeLine,
                            oracleText = incomingCard.oracleText,
                            powerToughness = incomingCard.powerToughness,
                            rulingsJson = incomingCard.rulingsJson,
                            cachedAt = incomingCard.cachedAt,
                        )
                    )
                    cardsRestored++
                }
            }

            GameTrackerBackupImportResult(
                sessionsRestored = sessionsRestored,
                statesRestored = statesRestored,
                cardsRestored = cardsRestored,
            )
        }

    private fun CachedMtgCardEntity.toDetail(): MtgCardDetail {
        val parsedRulings = runCatching {
            json.decodeFromString<List<MtgCardRuling>>(rulingsJson)
        }.getOrDefault(emptyList())
        return MtgCardDetail(
            name = displayName,
            manaCost = manaCost,
            typeLine = typeLine,
            oracleText = oracleText,
            powerToughness = powerToughness.ifBlank { null },
            rulings = parsedRulings,
            fromOfflineCache = true,
        )
    }

    companion object {
        const val DATABASE_NAME = "light_gametracker.db"
        private const val KEY_MTG_STATE = "mtg_table_state"
        private const val KEY_SCOREBOARD_STATE = "scoreboard_state"
        private const val KEY_SCOREBOARD_SESSION_INDEX = "scoreboard_sessions_index"
        private const val KEY_SCOREBOARD_ACTIVE_SESSION_ID = "scoreboard_active_session_id"
        private const val KEY_MOOD_SWINGS_STATE = "mood_swings_state"
        private const val KEY_QUICK_ROW_1 = "home_quick_row_1"
        private const val KEY_QUICK_ROW_2 = "home_quick_row_2"

        @Volatile
        private var instance: GameRepository? = null

        fun peekInstance(): GameRepository? = instance

        fun getInstance(
            filesDir: File? = null,
            dbProvider: () -> GameDatabase,
        ): GameRepository {
            val existing = instance
            if (existing != null) {
                existing.attachFilesDir(filesDir)
                return existing
            }
            return synchronized(this) {
                val created = instance ?: GameRepository(dbProvider(), filesDir).also { instance = it }
                created.attachFilesDir(filesDir)
                created
            }
        }
    }
}
