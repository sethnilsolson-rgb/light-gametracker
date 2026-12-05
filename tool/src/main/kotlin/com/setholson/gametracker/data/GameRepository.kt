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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

class GameRepository(
    private val database: GameDatabase,
) {
    private val json = Json { ignoreUnknownKeys = true }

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
        }
    }

    // -------------------------------------------------------------------------
    // Generic Pass & Play Game State Persistence
    // -------------------------------------------------------------------------

    suspend fun loadRawState(key: String): String? = withContext(Dispatchers.IO) {
        runCatching { database.gameDao().getStateJson(key) }.getOrNull()
    }

    suspend fun saveRawState(key: String, payload: String) = withContext(Dispatchers.IO) {
        runCatching {
            database.gameDao().saveState(SavedGameStateEntity(key, payload))
        }
    }

    suspend fun deleteRawState(key: String) = withContext(Dispatchers.IO) {
        runCatching {
            database.gameDao().deleteState(key)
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
            }
            remote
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

        fun getInstance(dbProvider: () -> GameDatabase): GameRepository {
            return instance ?: synchronized(this) {
                instance ?: GameRepository(dbProvider()).also { instance = it }
            }
        }
    }
}
