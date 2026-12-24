package com.fufu.fontscaletile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * ============================================================
 * 无极调节悬浮窗（前台服务）—— Miuix 视觉 + 防抖 + 通知快捷按钮
 * ============================================================
 *
 * 【防抖设计（本文件最重要的部分，改动时千万不要破坏）】
 * 拖动 SeekBar 时如果每帧都 su 一次，等于每秒向 init/settings 进程发几十次 IPC，
 * 会引发全局 Configuration 重建风暴 → 系统直接卡死。这里的策略：
 *   · onProgressChanged：只更新文字，并「重置」一个 200ms 延迟任务（防抖）
 *   · onStopTrackingTouch：立刻取消延迟任务并执行一次（保证最终值一定落地）
 *   · lastApplied 去重：同值直接跳过，省一次 IPC
 * 也就是"停止操作后最多 200ms 生效一次"，无论中间拖了多少帧。
 *
 * 【配色】跟随应用内「外观模式」设置（浅色/深色/跟随系统），
 * 面板自身文字用 DIP 而非 SP —— 否则改 font_scale 会让面板越调越大。
 */
class FontScaleFloatingService : Service() {

    companion object {
        private const val TAG = "FontScaleOverlay"
        private const val CHANNEL_ID = "font_scale_overlay"
        private const val NOTIF_ID = 0x10F1
        private const val DEBOUNCE_MS = 200L
        private const val STEP_FINE = 0.05f

        /** 悬浮窗当前是否在显示 —— 供 QuickActionReceiver 判断要不要刷新常驻通知 */
        @Volatile
        private var running = false

        /** 悬浮窗活跃实例引用 —— 供 QuickActionReceiver 在通知栏切预设时同步刷新滑块 */
        @Volatile
        private var activeRef: java.lang.ref.WeakReference<FontScaleFloatingService>? = null

        /** 通知栏快捷按钮改完字号后，如果悬浮窗正在显示，则立即同步滑块与文案 */
        fun syncUiIfRunning(scale: Float) {
            val svc = activeRef?.get() ?: return
            svc.handler.post { svc.applyExternalScale(scale) }
        }

        /** 判断当前倍率更接近哪个预设，给出人话描述（服务内外共用同一份逻辑） */
        fun describeModeOf(context: Context, scale: Float): String {
            val daily = FontScaleManager.getDailyScale(context)
            val recite = FontScaleManager.getReciteScale(context)
            return when {
                FontScaleManager.isSame(scale, daily) -> "日常模式"
                FontScaleManager.isSame(scale, recite) -> "背单词模式"
                else -> "自定义"
            }
        }

        /** 切到某个快捷按钮（通知里的「日常 / 背单词」） */
        private fun quickPendingIntent(context: Context, action: String): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                action.hashCode(),
                Intent(context, QuickActionReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

        /** 点通知打开主界面 */
        private fun openAppPendingIntent(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context,
                1,
                Intent(context, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                ),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

        /**
         * 常驻通知的**唯一**构造处（服务内部与 [refreshNotificationIfRunning] 共用）。
         * 之前服务内和接收器各写一份文案，导致用通知按钮切字号后通知上的数值不更新 —— 收敛到一处就不会再走偏。
         *
         * [scale] 传 null 表示还没读到系统真实值，用中性文案占位。
         */
        private fun buildOverlayNotification(context: Context, scale: Float?): Notification {
            val title = if (scale == null) "字号调节"
            else "当前字号 ${FontScaleManager.formatCompact(scale)}x"
            val text = if (scale == null) "正在读取当前字号…"
            else "${describeModeOf(context, scale)} · 拖动悬浮窗滑块可无极调节"

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_font_scale)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setSilent(true)
                .setContentIntent(openAppPendingIntent(context))
                .addAction(
                    R.drawable.ic_font_scale,
                    "日常",
                    quickPendingIntent(context, QuickActionReceiver.ACTION_APPLY_DAILY)
                )
                .addAction(
                    R.drawable.ic_font_scale,
                    "背单词",
                    quickPendingIntent(context, QuickActionReceiver.ACTION_APPLY_RECITE)
                )
                .build()
        }

        /**
         * 供 [QuickActionReceiver] 调用：悬浮窗正在显示时，把常驻通知上的倍率刷成最新值。
         * 服务没在跑就什么都不做 —— 绝不能在这里凭空发通知，否则会留下没有服务托管的孤儿通知。
         */
        fun refreshNotificationIfRunning(context: Context, scale: Float) {
            if (!running) return
            runCatching {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .notify(NOTIF_ID, buildOverlayNotification(context, scale))
            }
        }
    }

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private lateinit var slider: MiuixSliderView
    private lateinit var valueText: TextView
    private lateinit var modeText: TextView
    private lateinit var undoButton: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var pendingCommit: Runnable? = null
    /** 最近一次真正下发的值，避免重复下发同一条命令 */
    private var lastApplied = -1f
    /** 当前配色（由外观设置决定） */
    private var palette: Palette = Palette.light()

    /** 面板配色：浅色 / 深色两套，取自 MIUI 官方色值 */
    private data class Palette(
        val card: Int,
        val cardStroke: Int,
        val onSurface: Int,
        val onSurfaceVariant: Int,
        val primary: Int,
        val quickBg: Int,
        val divider: Int
    ) {
        companion object {
            fun light() = Palette(
                card = Color.argb(248, 255, 255, 255),
                cardStroke = Color.argb(20, 0, 0, 0),
                onSurface = Color.rgb(0, 0, 0),
                onSurfaceVariant = Color.argb(150, 0, 0, 0),
                primary = Color.rgb(0x34, 0x82, 0xFF),
                quickBg = Color.rgb(0xEB, 0xF3, 0xFF),
                divider = Color.rgb(0xE0, 0xE0, 0xE0)
            )

            fun dark() = Palette(
                card = Color.argb(248, 0x24, 0x24, 0x24),
                cardStroke = Color.argb(20, 255, 255, 255),
                onSurface = Color.argb(230, 255, 255, 255),
                onSurfaceVariant = Color.argb(128, 255, 255, 255),
                primary = Color.rgb(0x27, 0x7A, 0xF7),
                quickBg = Color.rgb(0x2B, 0x3B, 0x54),
                divider = Color.rgb(0x39, 0x39, 0x39)
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        activeRef = java.lang.ref.WeakReference(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 1. 先挂前台，否则会被判定为后台服务随时回收
        startAsForeground()

        // 2. 权限二次校验
        if (!Settings.canDrawOverlays(this)) {
            toast("缺少「显示在其他应用上层」权限")
            stopSelf()
            return START_NOT_STICKY
        }

        // 3. 已有窗口就只做同步，避免叠出第二个面板
        if (overlayView == null) showOverlay() else syncFromSystem()

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        if (activeRef?.get() === this) activeRef = null
        handler.removeCallbacksAndMessages(null)
        pendingCommit = null
        removeOverlay()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    // ==========================================================
    // 前台服务 & 通知（含「日常 / 背单词」快捷按钮）
    // ==========================================================
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "字号调节",
            NotificationManager.IMPORTANCE_MIN // MIN：不响铃、不弹横幅
        ).apply {
            description = "显示当前字号，并提供日常/背单词快捷切换"
            setShowBadge(false)
        }
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    private fun pendingBroadcast(action: String): PendingIntent =
        quickPendingIntent(this, action)

    /** 常驻通知：委托给 Companion 里的唯一构造处，避免服务内外两份文案走偏 */
    private fun buildNotification(scale: Float?): Notification =
        buildOverlayNotification(this, scale)

    private fun startAsForeground() {
        // 注意：这里**不能**用 undoScale 之类的缓存值当文案 —— 撤销点不等于当前字号。
        // 前台服务必须在 5 秒内启动，而读系统真实值是异步的（阻塞版又不能跑在主线程），
        // 所以先用中性文案占位，紧接着 syncFromSystem() 会立刻刷成真实倍率。
        val notification = buildNotification(null)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+ 必须显式声明类型，且要和 Manifest 的 foregroundServiceType 对应
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    /** 刷新常驻通知上的当前倍率（不重建服务） */
    private fun refreshNotification(scale: Float) {
        runCatching {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIF_ID, buildNotification(scale))
        }
    }

    /** 判断当前倍率更接近哪个预设，给出人话描述 */
    private fun describeMode(scale: Float): String = describeModeOf(this, scale)

    // ==========================================================
    // 构建悬浮窗
    // ==========================================================
    private fun showOverlay() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        palette = resolvePalette()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(20f).toFloat()
                setColor(palette.card)
                setStroke(dp(1f), palette.cardStroke)
            }
            setPadding(dp(18f), dp(14f), dp(18f), dp(16f))
            elevation = dp(12f).toFloat()
        }

        // ---------- 顶部：标题 + 模式 + 关闭 ----------
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleBox.addView(TextView(this).apply {
            text = "字体缩放"
            setTextColor(palette.onSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        })
        modeText = TextView(this).apply {
            setTextColor(palette.onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
        }
        titleBox.addView(modeText)

        val close = TextView(this).apply {
            text = "关闭"
            setTextColor(palette.primary)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            setPadding(dp(12f), dp(6f), 0, dp(6f))
            setOnClickListener { stopSelf() }
        }
        header.addView(
            titleBox,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(close)
        card.addView(header)

        // 双击标题栏也能关闭（单手操作更顺手）
        attachDragAndDoubleTap(header, onDoubleTap = { stopSelf() })

        // ---------- 大号数值 + 精细微调按钮（- / + 0.05） ----------
        val valueRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(2f))
        }
        valueText = TextView(this).apply {
            setTextColor(palette.primary)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 36f)
        }
        valueRow.addView(
            valueText,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        valueRow.addView(
            buildStepButton("−") { nudgeBy(-STEP_FINE) },
            LinearLayout.LayoutParams(dp(38f), dp(34f))
        )
        valueRow.addView(
            buildStepButton("+") { nudgeBy(STEP_FINE) },
            LinearLayout.LayoutParams(dp(38f), dp(34f)).apply { leftMargin = dp(8f) }
        )
        card.addView(valueRow)

        // ---------- MIUI 风格滑块（自绘，与主界面的 Miuix Slider 观感一致） ----------
        slider = MiuixSliderView(this).apply {
            minValue = FontScaleManager.MIN_SCALE
            maxValue = FontScaleManager.MAX_SCALE
            step = 0.01f              // 0.01 吸附 = 两位小数，和 `%.2f` 命令行自洽
            fillColor = palette.primary
            trackColor = palette.divider

            onValueChanged = { value, fromUser ->
                // 拖动中：只刷文字 + 重置防抖计时器，绝不在这里直接 su
                valueText.text = scaleLabel(value)
                modeText.text = describeMode(value)
                if (fromUser) scheduleCommit(value)
            }
            onValueCommitted = { value ->
                // 松手：取消延迟任务，立即执行一次，保证最终值一定落地
                Log.d(TAG, "松手，立即提交 $value")
                cancelPending()
                commit(value)
            }
        }
        card.addView(
            slider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(30f)
            ).apply { topMargin = dp(6f) }
        )

        // ---------- 提示 ----------
        card.addView(TextView(this).apply {
            text = "0.80x ~ 2.00x · 松手后 0.2 秒生效"
            setTextColor(palette.onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
            setPadding(0, dp(4f), 0, dp(12f))
        })

        // ---------- 一键跳到预设 + 撤销 ----------
        val quickRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        quickRow.addView(
            buildQuickButton("日常") { jumpTo(FontScaleManager.getDailyScale(this)) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        quickRow.addView(
            buildQuickButton("背单词") { jumpTo(FontScaleManager.getReciteScale(this)) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(8f) }
        )
        quickRow.addView(
            buildQuickButton("复位") { jumpTo(FontScaleManager.DEFAULT_DAILY) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(8f) }
        )
        undoButton = buildQuickButton("撤销") { applyUndo() }
        quickRow.addView(
            undoButton,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(8f) }
        )
        card.addView(quickRow)
        updateUndoButton()

        // ---------- WindowManager 参数 ----------
        val lp = WindowManager.LayoutParams(
            dp(300f),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, // Android 8.0+ 唯一合法的悬浮窗类型
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // 位置记忆 + 边界钳制：避免旋转屏幕或拖偏后找不到关闭按钮
            val savedX = SettingsStore.overlayX(this@FontScaleFloatingService)
            val savedY = SettingsStore.overlayY(this@FontScaleFloatingService)
            val rawX = if (savedX == SettingsStore.OVERLAY_POS_UNSET) dp(16f) else savedX
            val rawY = if (savedY == SettingsStore.OVERLAY_POS_UNSET) dp(140f) else savedY
            x = clampX(rawX, dp(300f))
            y = clampY(rawY)
        }
        windowParams = lp

        windowManager?.addView(card, lp)
        overlayView = card

        // 打开时先读系统真实值
        syncFromSystem()
    }

    /** 跳到某个预设：立即生效（不经过防抖），因为这是明确的一次性动作 */
    private fun jumpTo(scale: Float) {
        val target = FontScaleManager.clamp(scale)
        slider.setValue(target)
        valueText.text = scaleLabel(target)
        modeText.text = describeMode(target)
        cancelPending()
        commit(target, force = true)
    }

    /** 精细步进微调（− / + 0.05），单手微调比拖滑块更精准 */
    private fun nudgeBy(delta: Float) {
        val base = if (lastApplied > 0f) lastApplied else slider.getValue()
        val snapped = ((base + delta) / 0.05f).roundToInt() * 0.05f
        jumpTo(snapped)
    }

    /** 一键撤销上一次字号改动 */
    private fun applyUndo() {
        val prev = SettingsStore.undoScale(this)
        if (prev == SettingsStore.NO_UNDO) {
            toast("暂时没有可撤销的记录")
            return
        }
        jumpTo(prev)
    }

    /** 根据是否存在可撤销值刷新「撤销」按钮的可用态 */
    private fun updateUndoButton() {
        if (!::undoButton.isInitialized) return
        val enabled = SettingsStore.hasUndo(this)
        undoButton.isEnabled = enabled
        undoButton.alpha = if (enabled) 1f else 0.4f
    }

    /** 外部（通知栏快捷按钮）改完字号后同步悬浮窗显示 */
    private fun applyExternalScale(scale: Float) {
        if (overlayView == null || !::slider.isInitialized) return
        val target = FontScaleManager.clamp(scale)
        lastApplied = target
        valueText.text = scaleLabel(target)
        modeText.text = describeMode(target)
        slider.setValue(target)
        updateUndoButton()
    }

    private fun buildStepButton(text: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(palette.primary)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18f)
            contentDescription = if (text == "+") "增大 0.05x" else "减小 0.05x"
            background = GradientDrawable().apply {
                cornerRadius = dp(10f).toFloat()
                setColor(palette.quickBg)
            }
            setOnClickListener { onClick() }
        }

    private fun buildQuickButton(text: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(palette.primary)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            setPadding(0, dp(9f), 0, dp(9f))
            background = GradientDrawable().apply {
                cornerRadius = dp(12f).toFloat()
                setColor(palette.quickBg)
            }
            setOnClickListener { onClick() }
        }

    /** 顶部区域：可拖动窗口 + 双击关闭 */
    private fun attachDragAndDoubleTap(handle: View, onDoubleTap: () -> Unit) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f

        val gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    onDoubleTap()
                    return true
                }
            }
        )

        handle.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            val lp = windowParams
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp?.x ?: 0
                    startY = lp?.y ?: 0
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp?.let {
                        val width = overlayView?.width?.takeIf { w -> w > 0 } ?: dp(300f)
                        it.x = clampX(startX + (event.rawX - touchX).toInt(), width)
                        it.y = clampY(startY + (event.rawY - touchY).toInt())
                        overlayView?.let { v -> windowManager?.updateViewLayout(v, it) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    // 松手时记住位置，下次直接用
                    lp?.let {
                        SettingsStore.setOverlayPosition(
                            this@FontScaleFloatingService, it.x, it.y
                        )
                    }
                    false
                }
                else -> false
            }
        }
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        runCatching { windowManager?.removeView(view) }
        overlayView = null
    }

    // ==========================================================
    // 防抖核心
    // ==========================================================

    /** 每次滑动都重置计时器：真正停止 200ms 后才下发一次命令 */
    private fun scheduleCommit(scale: Float) {
        cancelPending()
        val task = Runnable {
            pendingCommit = null
            commit(scale)
        }
        pendingCommit = task
        handler.postDelayed(task, DEBOUNCE_MS)
    }

    private fun cancelPending() {
        pendingCommit?.let { handler.removeCallbacks(it) }
        pendingCommit = null
    }

    /** 真正下发命令；[force] 为 true 时即使同值也下发（用于预设按钮，保证反馈明确） */
    private fun commit(scale: Float, force: Boolean = false) {
        val target = FontScaleManager.clamp(scale)
        val previous = lastApplied
        if (!force && abs(target - previous) < 0.005f) return
        lastApplied = target
        Log.d(TAG, "commit font_scale = $target")
        FontScaleManager.setFontScale(target) { ok ->
            if (ok) {
                if (previous > 0f && !FontScaleManager.isSame(previous, target)) {
                    SettingsStore.setUndoScale(this, previous)
                }
                updateUndoButton()
                Haptics.tick(this)
                refreshNotification(target)
                FontScaleTileService.requestRefresh(this)
            } else {
                toast("写入失败：请确认已授予 Root")
            }
        }
    }

    /** 读系统真实值并同步到滑块（setValue 不触发回调，所以不会误提交） */
    private fun syncFromSystem() {
        FontScaleManager.getCurrentFontScale { current ->
            lastApplied = current
            valueText.text = scaleLabel(current)
            modeText.text = describeMode(current)
            slider.setValue(current)
            updateUndoButton()
            refreshNotification(current)
        }
    }

    // ==========================================================
    // 工具
    // ==========================================================
    private fun resolvePalette(): Palette {
        val mode = SettingsStore.themeMode(this)
        val dark = when (mode) {
            SettingsStore.THEME_LIGHT -> false
            SettingsStore.THEME_DARK -> true
            else -> (resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        return if (dark) Palette.dark() else Palette.light()
    }

    private fun clampX(x: Int, panelWidth: Int): Int {
        val screenW = resources.displayMetrics.widthPixels
        val maxX = (screenW - panelWidth).coerceAtLeast(0)
        return x.coerceIn(0, maxX)
    }

    private fun clampY(y: Int): Int {
        val screenH = resources.displayMetrics.heightPixels
        val minY = dp(24f)
        val maxY = (screenH - dp(120f)).coerceAtLeast(minY)
        return y.coerceIn(minY, maxY)
    }

    private fun dp(value: Float): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
