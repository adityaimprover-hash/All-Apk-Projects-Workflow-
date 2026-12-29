package com.adityasingh.trcompanion.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.adityasingh.trcompanion.data.AppDatabase
import com.adityasingh.trcompanion.data.BackupManager
import com.adityasingh.trcompanion.data.GameInspector
import com.adityasingh.trcompanion.data.GamePaths
import com.adityasingh.trcompanion.shell.RemoteFs
import com.adityasingh.trcompanion.ui.AppGraph
import com.adityasingh.trcompanion.ui.MainActivity
import com.adityasingh.trcompanion.ui.TrTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The floating companion: a draggable button in an overlay window that opens a compact
 * panel with game status, cash/gold (only when a readable save value was found),
 * backup status and backup/restore controls.
 */
class FloatingCompanionService : android.app.Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var composeView: ComposeView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var owner: OverlayOwner
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        showOverlay()
        refreshSnapshot()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refreshSnapshot()
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            if (::composeView.isInitialized) windowManager.removeView(composeView)
        } catch (_: Throwable) {
        }
        if (::owner.isInitialized) owner.destroy()
        scope.cancel()
        super.onDestroy()
    }

    private fun showOverlay() {
        owner = OverlayOwner()
        owner.resume()

        composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                TrTheme {
                    CompanionPanel(
                        onDrag = ::moveBy,
                        onOpenApp = ::openApp,
                        onBackup = ::backupNow,
                        onStop = { stopSelf() }
                    )
                }
            }
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 240
        }
        windowManager.addView(composeView, params)
    }

    private fun moveBy(dx: Float, dy: Float) {
        val metrics = resources.displayMetrics
        params.x = (params.x + dx.toInt()).coerceIn(0, (metrics.widthPixels - 60).coerceAtLeast(0))
        params.y = (params.y + dy.toInt()).coerceIn(0, (metrics.heightPixels - 60).coerceAtLeast(0))
        try {
            windowManager.updateViewLayout(composeView, params)
        } catch (_: Throwable) {
        }
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    private fun backupNow() {
        scope.launch {
            try {
                val roots = RemoteFs.accessibleRoots(GamePaths.ALL_PATHS)
                if (roots.isEmpty()) {
                    AppGraph.update { it.copy(lastBackupLabel = "no accessible folder") }
                    return@launch
                }
                val manager = BackupManager(applicationContext, AppDatabase.get(applicationContext).backupDao())
                val rec = manager.createBackup(roots, "Overlay backup")
                AppGraph.update { it.copy(lastBackupAt = rec.createdAt, lastBackupLabel = rec.label) }
            } catch (t: Throwable) {
                AppGraph.update { it.copy(lastBackupLabel = "backup failed: ${t.message}") }
            }
        }
    }

    private fun refreshSnapshot() {
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) { GameInspector.inspect(applicationContext) }
                val last = AppDatabase.get(applicationContext).backupDao().latest()
                AppGraph.update {
                    it.copy(
                        gameInstalled = info.installed,
                        gameVersion = info.versionName,
                        lastBackupAt = last?.createdAt ?: it.lastBackupAt,
                        lastBackupLabel = last?.label ?: it.lastBackupLabel
                    )
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Floating companion",
            NotificationManager.IMPORTANCE_LOW
        )
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Traffic Rider Companion")
            .setContentText("Floating companion is running")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "tr_companion"
        private const val NOTIFICATION_ID = 1001
    }
}
