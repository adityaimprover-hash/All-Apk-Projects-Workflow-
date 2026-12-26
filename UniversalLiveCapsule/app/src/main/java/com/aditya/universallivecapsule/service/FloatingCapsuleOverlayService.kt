package com.aditya.universallivecapsule.service

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.aditya.universallivecapsule.R
import com.aditya.universallivecapsule.UniversalLiveCapsuleApp
import com.aditya.universallivecapsule.ui.MainActivity
import com.aditya.universallivecapsule.ui.capsule.FloatingCapsuleHost
import com.aditya.universallivecapsule.ui.theme.UniversalLiveCapsuleTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Legitimate SYSTEM_ALERT_WINDOW Jetpack Compose floating capsule service.
 * - Uses ServiceCompat.startForeground with FOREGROUND_SERVICE_TYPE_SPECIAL_USE (Android 14-16).
 * - Reactively tracks lock-screen state via BroadcastReceiver for private content redaction.
 * - Supports outside-touch collapse, autoCollapseDelaySec, and responsive width across phones/tablets.
 * - Detaches completely when zero active activities exist.
 */
class FloatingCapsuleOverlayService : LifecycleService() {

    private lateinit var windowManager: WindowManager
    private lateinit var keyguardManager: KeyguardManager
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var composeView: ComposeView? = null
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpanded by mutableStateOf(false)
    private var isDeviceLocked by mutableStateOf(false)
    private var interactionNonce by mutableIntStateOf(0)
    private var receiverRegistered = false

    private val app: UniversalLiveCapsuleApp
        get() = UniversalLiveCapsuleApp.instance

    private val keyguardReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            isDeviceLocked = keyguardManager.isKeyguardLocked
            if (isDeviceLocked && isExpanded) {
                setExpandedState(false)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        isDeviceLocked = keyguardManager.isKeyguardLocked

        registerKeyguardReceiver()
        startForegroundNotification()
        observeCapsuleVisibility()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (composeView != null) {
            updateExpandedWindowParams(isExpanded)
        }
    }

    override fun onBind(intent: Intent): IBinder? = super.onBind(intent)

    override fun onDestroy() {
        unregisterKeyguardReceiver()
        detachOverlay()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerKeyguardReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(keyguardReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(keyguardReceiver, filter)
            }
            receiverRegistered = true
        }
    }

    private fun unregisterKeyguardReceiver() {
        if (!receiverRegistered) return
        runCatching { unregisterReceiver(keyguardReceiver) }
        receiverRegistered = false
    }

    private fun startForegroundNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            FGS_CHANNEL_ID,
            "Floating Capsule Engine",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Keeps the Universal Live Capsule overlay responsive when active alerts arrive"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)

        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, FGS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_capsule_status)
            .setContentTitle("Universal Live Capsule active")
            .setContentText("Monitoring live notifications and downloads")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .build()

        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, FGS_NOTIFICATION_ID, notification, fgType)
    }

    private fun observeCapsuleVisibility() {
        serviceScope.launch {
            app.liveActivityRepository.uiState
                .map { state ->
                    Triple(
                        state.activeActivities.isNotEmpty() && state.settings.overlayEnabled,
                        state.settings.topMarginDp,
                        state.settings.horizontalOffsetDp
                    )
                }
                .distinctUntilChanged()
                .collect { (shouldShow, topMarginDp, hOffsetDp) ->
                    if (!Settings.canDrawOverlays(this@FloatingCapsuleOverlayService)) {
                        detachOverlay()
                        return@collect
                    }
                    if (shouldShow) {
                        if (composeView == null) {
                            ensureOverlayAttached(topMarginDp, hOffsetDp)
                        } else {
                            updateOverlayPosition(topMarginDp, hOffsetDp)
                        }
                    } else {
                        isExpanded = false
                        detachOverlay()
                    }
                }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureOverlayAttached(topMarginDp: Int, hOffsetDp: Int) {
        if (composeView != null) return

        val density = resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            BASE_OVERLAY_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (topMarginDp * density).toInt()
            x = (hOffsetDp * density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        layoutParams = params

        val owner = OverlayLifecycleOwner().apply {
            onCreate()
            onResume()
        }
        overlayLifecycleOwner = owner

        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE && isExpanded) {
                    setExpandedState(false)
                }
                false
            }
            setContent {
                val state by app.liveActivityRepository.uiState.collectAsStateWithLifecycle()

                LaunchedEffect(isExpanded, state.selectedActivityKey, interactionNonce, state.settings.autoCollapseDelaySec) {
                    val delaySec = state.settings.autoCollapseDelaySec
                    if (isExpanded && delaySec > 0) {
                        delay(delaySec * 1000L)
                        setExpandedState(false)
                    }
                }

                UniversalLiveCapsuleTheme(themeMode = state.settings.themeMode) {
                    FloatingCapsuleHost(
                        uiState = state,
                        isExpanded = isExpanded,
                        isDeviceLocked = isDeviceLocked,
                        onToggleExpand = { expanded ->
                            interactionNonce++
                            setExpandedState(expanded)
                        },
                        onSelectActivity = { key ->
                            interactionNonce++
                            app.liveActivityRepository.selectActivity(key)
                        },
                        onOpenApp = { activity ->
                            setExpandedState(false)
                            app.liveActivityRepository.openSourceApp(activity)
                        },
                        onOpenDownload = { downloadId ->
                            setExpandedState(false)
                            app.downloadManagerTracker.openDownload(downloadId)
                        },
                        onCancelDownload = { downloadId ->
                            interactionNonce++
                            app.downloadManagerTracker.cancelDownload(downloadId)
                        },
                        onDismissActivity = { key ->
                            interactionNonce++
                            app.liveActivityRepository.markUserDismissed(key, alsoCancelSource = true)
                        }
                    )
                }
            }
        }

        runCatching {
            windowManager.addView(view, params)
            composeView = view
        }.onFailure {
            owner.onDestroy()
            overlayLifecycleOwner = null
            layoutParams = null
        }
    }

    private fun setExpandedState(expanded: Boolean) {
        isExpanded = expanded
        updateExpandedWindowParams(expanded)
    }

    private fun updateOverlayPosition(topMarginDp: Int, hOffsetDp: Int) {
        val view = composeView ?: return
        val params = layoutParams ?: return
        val density = resources.displayMetrics.density
        params.y = (topMarginDp * density).toInt()
        params.x = (hOffsetDp * density).toInt()
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun updateExpandedWindowParams(expanded: Boolean) {
        val view = composeView ?: return
        val params = layoutParams ?: return
        val metrics = resources.displayMetrics
        val maxCardWidthPx = (MAX_EXPANDED_WIDTH_DP * metrics.density).toInt()

        params.width = if (expanded) {
            minOf((metrics.widthPixels * 0.94f).toInt(), maxCardWidthPx)
        } else {
            WindowManager.LayoutParams.WRAP_CONTENT
        }
        params.flags = if (expanded) {
            BASE_OVERLAY_FLAGS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            BASE_OVERLAY_FLAGS
        }
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun detachOverlay() {
        composeView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        composeView = null
        overlayLifecycleOwner?.onDestroy()
        overlayLifecycleOwner = null
        layoutParams = null
    }

    private class OverlayLifecycleOwner :
        LifecycleOwner,
        ViewModelStoreOwner,
        SavedStateRegistryOwner {

        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        override val viewModelStore: ViewModelStore = ViewModelStore()

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateController.savedStateRegistry

        fun onCreate() {
            savedStateController.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }

        fun onResume() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun onDestroy() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            viewModelStore.clear()
        }
    }

    companion object {
        private const val FGS_CHANNEL_ID = "capsule_overlay_service"
        private const val FGS_NOTIFICATION_ID = 4200
        private const val MAX_EXPANDED_WIDTH_DP = 420f
        private const val BASE_OVERLAY_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        const val ACTION_STOP = "com.aditya.universallivecapsule.STOP_OVERLAY"

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingCapsuleOverlayService::class.java)
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, FloatingCapsuleOverlayService::class.java))
            }
        }
    }
}
