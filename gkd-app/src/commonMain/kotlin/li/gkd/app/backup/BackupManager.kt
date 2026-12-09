package li.gkd.app.backup

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import li.gkd.app.settings.SettingsRepository
import li.gkd.app.storage.BackupIssue
import li.gkd.app.storage.ExportFileNames
import li.gkd.app.storage.FileSource
import li.gkd.app.storage.StorageException
import li.gkd.app.storage.StorageMaintenance
import li.gkd.app.storage.ZipArchive
import li.gkd.app.storage.appStorage
import li.gkd.app.storage.openFileSource
import li.gkd.app.subscription.AutoAndroidRuleFormat
import li.gkd.app.subscription.RawSubscription
import li.gkd.app.subscription.SubscriptionPersistence
import li.gkd.app.subscription.SubscriptionRepository
import li.gkd.db.Db
import li.gkd.db.SubscriptionConfigSnapshot
import li.gkd.db.SubscriptionConfigStore

private data class PreparedBackup(
    val dbData: SubscriptionConfigSnapshot?,
    val storeEntries: Map<String, String>,
    val subscriptions: List<RawSubscription>,
)

object BackupManager {
    private val storage
        get() = appStorage()

    private const val backupFormat = "AutoAndroid.Backup/1"
    private const val markerName = "autoandroid-format.txt"

    private val mutationMutex = Mutex()

    suspend fun exportData(): File = mutationMutex.withLock {
        withContext(Dispatchers.IO) {
            val tempDir = StorageMaintenance.temporaryDirectory(storage)
            try {
                val subscriptionBackup = SubscriptionRepository.captureBackup()
                tempDir.resolve(markerName).writeText(backupFormat)
                tempDir.resolve("store").run {
                    mkdir()
                    SettingsRepository.exportBackupEntries().forEach { (filename, text) ->
                        resolve(filename).writeText(text)
                    }
                }
                tempDir
                    .resolve("db.json")
                    .writeText(
                        BackupFormat.encode(
                            BackupDatabaseData.fromSnapshot(subscriptionBackup.configuration),
                        ),
                    )
                tempDir.resolve("subscription").run {
                    mkdir()
                    subscriptionBackup.subscriptions.forEach { subs ->
                        resolve("${subs.id}.json").writeText(AutoAndroidRuleFormat.encode(subs))
                    }
                }
                val file =
                    ExportFileNames.reserve(
                        storage.sharedCache,
                        "autoandroid-backup-${ExportFileNames.timestamp(System.currentTimeMillis())}",
                        "zip",
                    )
                try {
                    val files =
                        tempDir.listFiles() ?: throw IOException("Cannot list directory: $tempDir")
                    ZipArchive.zipFiles(files.toList(), file)
                    file
                } catch (e: Throwable) {
                    file.delete()
                    throw e
                }
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }

    suspend fun importData(source: FileSource): Int = importData { openFileSource(source) }

    suspend fun importData(open: () -> InputStream) = mutationMutex.withLock {
        withContext(Dispatchers.IO) {
            val tempDir = StorageMaintenance.temporaryDirectory(storage)
            try {
                val zipFile = tempDir.resolve("file.zip")
                val unzipDir = tempDir.resolve("unzip")
                BackupArchiveReader.extract(open, zipFile, unzipDir)
                zipFile.delete()

                val prepared = prepareBackup(unzipDir)
                applyPreparedBackup(prepared)
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }

    private suspend fun applyPreparedBackup(prepared: PreparedBackup): Int =
        SubscriptionRepository.withBackupTransaction(prepared.subscriptions) { subscriptions ->
            val previousFiles = subscriptions.associate { subscription ->
                subscription.id to SubscriptionRepository.files.readBytes(subscription.id)
            }
            SettingsRepository.withBackupRestore(prepared.storeEntries) {
                try {
                    Db.withTransaction {
                        val skipped =
                            prepared.dbData?.let { SubscriptionConfigStore.merge(it) } ?: 0
                        subscriptions.forEach { SubscriptionPersistence.save(it) }
                        skipped
                    }
                } catch (error: Throwable) {
                    previousFiles.forEach { (id, bytes) ->
                        runCatching { SubscriptionRepository.files.restore(id, bytes) }
                            .exceptionOrNull()
                            ?.let(error::addSuppressed)
                    }
                    throw error
                }
            }
        }

    private suspend fun prepareBackup(unzipDir: File): PreparedBackup =
        withContext(Dispatchers.IO) {
            val marker = unzipDir.resolve(markerName)
            if (!marker.isFile || marker.length() != backupFormat.toByteArray().size.toLong() ||
                marker.readText() != backupFormat
            ) {
                throw StorageException(BackupIssue.InvalidArchive)
            }
            val dbFile = unzipDir.resolve("db.json")
            val dbData =
                if (dbFile.exists() && dbFile.isFile) {
                    val text = dbFile.readText()
                    withContext(Dispatchers.Default) {
                        BackupFormat.decode(text).toSnapshot()
                    }
                } else {
                    null
                }
            val storeEntries =
                SettingsRepository.backupFilenames.mapNotNull { filename ->
                    val file = unzipDir.resolve("store/$filename")
                    if (!file.exists() || !file.isFile) return@mapNotNull null
                    filename to file.readText()
                }
            val subsDir = unzipDir.resolve("subscription")
            val subscriptions =
                if (!Files.notExists(subsDir.toPath())) {
                    (subsDir.listFiles { file ->
                            file.isFile && file.name.endsWith(".json")
                        } ?: throw IOException("Cannot list directory: $subsDir"))
                        .sortedBy { it.name }
                        .map { file ->
                            val fileId =
                                file.nameWithoutExtension.toLongOrNull()
                                    ?: throw StorageException(
                                        BackupIssue.SubscriptionInvalidFilename,
                                        file.name,
                                    )
                            val text = file.readText()
                            withContext(Dispatchers.Default) {
                                    AutoAndroidRuleFormat.decode(text)
                                }
                                .also { subscription ->
                                    if (subscription.id != fileId) {
                                        throw StorageException(
                                            BackupIssue.SubscriptionFileIdMismatch,
                                            fileId,
                                            subscription.id,
                                        )
                                    }
                                }
                        }
                        .also { list ->
                            if (list.map { it.id }.distinct().size != list.size) {
                                throw StorageException(BackupIssue.DuplicateSubscriptionId)
                            }
                        }
                } else {
                    emptyList()
                }
            PreparedBackup(
                dbData = dbData,
                storeEntries = storeEntries.toMap(),
                subscriptions = subscriptions,
            )
        }
}
