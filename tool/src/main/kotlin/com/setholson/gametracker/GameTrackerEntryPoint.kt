package com.setholson.gametracker

import android.util.Log
import com.setholson.gametracker.data.GameRepository
import com.setholson.gametracker.data.GameTrackerBackup
import com.setholson.gametracker.db.GameDatabase
import com.thelightphone.sdk.EntryPoint
import com.thelightphone.sdk.LightEntryPoint
import com.thelightphone.sdk.LightJob
import com.thelightphone.sdk.LightJobHandler
import com.thelightphone.sdk.LightJobResult
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.shared.LightServerData
import com.thelightphone.toolmanager.ClientLeafNode
import com.thelightphone.toolmanager.ClientToolManifest
import com.thelightphone.toolmanager.FileBrowserSpec
import com.thelightphone.toolmanager.JobSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val GAMETRACKER_EXPORT_JOB_KEY = "export-games"

@LightJob(GAMETRACKER_EXPORT_JOB_KEY)
val gameTrackerExportJob: LightJobHandler = { ctx, _ ->
    val repo = GameRepository.getInstance(
        dbProvider = {
            ctx.buildDatabase(
                GameDatabase::class.java,
                GameRepository.DATABASE_NAME,
            ) {
                fallbackToDestructiveMigration(true)
            }
        },
        filesDir = ctx.filesDir,
    )
    GameTrackerBackup.syncWithDashboard(repo)
    val snapshot = repo.exportBackupSnapshotSync()
    val zipBytes = GameTrackerBackup.exportZipBytes(snapshot)
    GameTrackerBackup.cleanOldExportZips(ctx.filesDir, GAMETRACKER_EXPORT_JOB_KEY)
    val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val fileName = "GameTracker-Backup-$dateStamp.zip"
    ctx.fileShare.writeBytes("$GAMETRACKER_EXPORT_JOB_KEY/$fileName", zipBytes)
    val sessionCount = snapshot.savedStates.count { it.stateKey.startsWith("scoreboard_session_") }
    LightJobResult.Success(
        outputFilePath = fileName,
        message = "Exported $sessionCount saved games, table states, and ${snapshot.cachedCards.size} cached MTG cards.",
    )
}

@EntryPoint
object GameTrackerEntryPoint : LightEntryPoint {
    const val BACKUP_RELATIVE_DIR = "gametracker_backup"
    const val IMPORT_RELATIVE_DIR = "import"

    private val _usbUpdateCount = MutableStateFlow(0L)
    val usbUpdateCount: StateFlow<Long> = _usbUpdateCount.asStateFlow()

    override suspend fun onToolCreate(serverData: StateFlow<LightServerData?>) {
        Log.d("GameTracker", "Game Tracker tool initialized")
    }

    override suspend fun onPushNotification(data: ByteArray) {
        // Game Tracker is an offline-first tabletop tool
    }

    override fun getToolManagerManifest(): ClientToolManifest = ClientToolManifest(
        title = "Game Tracker",
        roots = listOf(
            ClientLeafNode(
                FileBrowserSpec(
                    label = "Game Backup (Auto-Synced)",
                    path = BACKUP_RELATIVE_DIR,
                    headerText = "Automatically updated whenever you save games, roll dice, update scores, or look up MTG cards. Included in LightOS Cloud Backups — download gametracker_backup.json or readable GameTracker_Summary.md anytime.",
                ),
                canBeBackedUp = true,
            ),
            ClientLeafNode(
                FileBrowserSpec(
                    label = "Restore / Import Backup",
                    path = IMPORT_RELATIVE_DIR,
                    headerText = "Upload a GameTracker-Backup .zip or gametracker_backup.json here from the Light Phone Dashboard to restore saved scoreboard games, dice roll history, active MTG/Mood Swings tables, Home shortcuts, and cached MTG cards (merges cleanly without duplicates).",
                ),
                canBeBackedUp = false,
            ),
            ClientLeafNode(
                JobSpec(
                    label = "Export Full Backup (.zip)",
                    path = GAMETRACKER_EXPORT_JOB_KEY,
                    headerText = "Packages all saved games, dice roll stats, active MTG and Mood Swings tables, Home Quick Row shortcuts, and cached MTG rulings into a portable .zip (JSON + Markdown summary) ready to download from the Light Phone Dashboard.",
                    buttonText = "Export Backup ZIP",
                ),
            ),
        ),
    )

    override suspend fun onToolManagerDataUpdate() {
        super.onToolManagerDataUpdate()
        GameRepository.peekInstance()?.let { repo ->
            GameTrackerBackup.syncWithDashboard(repo)
        }
        _usbUpdateCount.value = System.currentTimeMillis()
    }
}
