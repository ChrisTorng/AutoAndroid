package li.gkd.app.privatesnapshot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import li.gkd.app.appScope
import li.gkd.app.data.captureNodeInfoList
import li.gkd.app.matching.AndroidAutomationSessions
import li.gkd.app.matching.input.currentTopActivity
import li.gkd.app.service.A11yService
import org.json.JSONArray
import org.json.JSONObject

internal object PrivateSnapshotStorage {
    const val MAX_BYTES = 5 * 1024 * 1024
    fun dir(context: Context) = File(context.noBackupFilesDir, "private-snapshots").apply { mkdirs() }
    fun records(context: Context): List<File> = dir(context).listFiles()
        .orEmpty().filter { it.name.endsWith(".json") }.sortedByDescending { it.lastModified() }
    fun image(record: File) = File(record.parentFile, record.nameWithoutExtension + ".jpg")
    fun delete(record: File) { image(record).delete(); record.delete() }
    fun prune(context: Context) {
        val cutoff = System.currentTimeMillis() - 7 * 86400000L
        records(context).forEachIndexed { i, record -> if (i >= 20 || record.lastModified() < cutoff) delete(record) }
        dir(context).listFiles().orEmpty().filter { it.name.endsWith(".tmp") || (it.name.endsWith(".jpg") && !File(it.parentFile, it.nameWithoutExtension+".json").exists()) }.forEach { it.delete() }
    }
    fun reviewIntent(context: Context) = PendingIntent.getActivity(context, 7201,
        Intent(context, PrivateSnapshotActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

class PrivateSnapshotReviewTile : TileService() {
    override fun onStartListening() { super.onStartListening(); qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() } }
    override fun onClick() {
        super.onClick()
        if (isLocked) return
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PrivateSnapshotStorage.reviewIntent(this))
        else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(Intent(this, PrivateSnapshotActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

class PrivateSnapshotTile : TileService() {
    companion object { private var capturing = false }
    override fun onStartListening() { super.onStartListening(); qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() } }
    override fun onClick() {
        super.onClick()
        if (isLocked || capturing) return
        val context = applicationContext
        val service = A11yService.instance ?: run {
            Toast.makeText(context, "Enable AutoAndroid accessibility first.", Toast.LENGTH_LONG).show()
            return
        }
        capturing = true
        appScope.launch {
            try {
                val initial = AndroidAutomationSessions.getRoot(service)?.packageName?.toString()
                // Dismiss the Quick Settings shade once, never navigate repeatedly through apps.
                if (initial == "com.android.systemui") service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                delay(650)
                val root = withTimeoutOrNull(2400) {
                    while (true) {
                        val candidate = AndroidAutomationSessions.getRoot(service)
                        val pkg = candidate?.packageName?.toString()
                        if (pkg != null && pkg != "com.android.systemui" && pkg != context.packageName) return@withTimeoutOrNull candidate
                        delay(200)
                    }
                    @Suppress("UNREACHABLE_CODE")
                    null
                } ?: error("No foreground app")
                val appId = root.packageName?.toString() ?: error("No app")
                val keyguard = requireNotNull(context.getSystemService(android.app.KeyguardManager::class.java))
                check(!keyguard.isKeyguardLocked && A11yService.instance === service)
                val activityId = currentTopActivity.activityId
                val nodes = withContext(Dispatchers.IO) { captureNodeInfoList(root).take(5000) }
                check(nodes.isNotEmpty())
                val serialized = Json.encodeToString(nodes)
                check(serialized.toByteArray(Charsets.UTF_8).size <= 3 * 1024 * 1024)
                check(AndroidAutomationSessions.getRoot(service)?.packageName?.toString() == appId && !keyguard.isKeyguardLocked)
                // Only the standard Android screenshot API; never privileged or MediaProjection fallback.
                val screenshot = if (nodes.any { it.attr.editable }) null else try { withTimeoutOrNull(1800) { service.screenshot() } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                val image = screenshot?.let { bitmap ->
                    try {
                        withContext(Dispatchers.Default) {
                            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                            try {
                                ByteArrayOutputStream().use { out -> copy.compress(Bitmap.CompressFormat.JPEG, 65, out); out.toByteArray().takeIf { it.size <= 1200000 } }
                            } finally { copy.recycle() }
                        }
                    } finally { bitmap.recycle() }
                }
                check(AndroidAutomationSessions.getRoot(service)?.packageName?.toString() == appId && !keyguard.isKeyguardLocked)
                val data = JSONObject().put("format","AutoAndroid.PrivateSnapshot/1")
                    .put("appId",appId).put("activityId",activityId ?: JSONObject.NULL)
                    .put("capturedAt",System.currentTimeMillis()).put("nodes",JSONArray(serialized))
                withContext(Dispatchers.IO) {
                    PrivateSnapshotStorage.prune(context)
                    val record = File(PrivateSnapshotStorage.dir(context), UUID.randomUUID().toString()+".json")
                    val tmp = File(record.parentFile,record.name+".tmp")
                    try {
                        tmp.writeText(data.toString())
                        if (image != null) PrivateSnapshotStorage.image(record).writeBytes(image)
                        check(tmp.renameTo(record))
                    } catch (e: Exception) { tmp.delete(); PrivateSnapshotStorage.delete(record); throw e }
                }
                val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
                if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("private_snapshot","Private snapshots",NotificationManager.IMPORTANCE_DEFAULT))
                @Suppress("DEPRECATION")
                val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context,"private_snapshot") else Notification.Builder(context)
                if (manager.areNotificationsEnabled()) manager.notify(7201,builder
                    .setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle("Private snapshot saved")
                    .setContentText("Tap to review and optionally upload").setVisibility(Notification.VISIBILITY_SECRET)
                    .setAutoCancel(true).setContentIntent(PrivateSnapshotStorage.reviewIntent(context)).build())
                Toast.makeText(context,"Snapshot saved. Open Private Snapshots to review.",Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(context,"Snapshot unavailable. Return to the app and try again.",Toast.LENGTH_LONG).show() }
            finally { capturing = false }
        }
    }
}
