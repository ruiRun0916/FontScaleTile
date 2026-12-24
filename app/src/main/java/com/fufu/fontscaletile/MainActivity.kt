package com.fufu.fontscaletile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.extra.SuperDropdown
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.HorizontalDivider
import kotlin.math.abs

/**
 * ============================================================
 * 主界面 —— Miuix（MIUI / HyperOS 视觉体系）重构版
 * ============================================================
 *
 * 信息层级完全按 MIUI 设置页组织：
 *   大标题 → SmallTitle 分组 → Card 卡片 → 卡片内「一行一项」
 * 组件全部来自 Miuix：Card / SmallTitle / SuperArrow / SuperSwitch /
 * SuperDropdown / Slider / Button / HorizontalDivider。
 */
class MainActivity : ComponentActivity() {

    /** onResume 时自增，让页面重新可见时刷新系统真实值（从系统授权页返回也能同步） */
    private val resumeSignal = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val state = remember { AppState(this) }
            AppTheme(themeMode = state.themeMode) {
                MainScreen(state = state, resumeSignal = resumeSignal.intValue)
            }
        }

        handleExternalAction(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExternalAction(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeSignal.intValue++
    }

    /** 处理「桌面快捷方式 / 通知按钮直接切换字号」带过来的 intent */
    private fun handleExternalAction(intent: Intent?) {
        val action = intent?.action ?: return
        val (scale, label) = when (action) {
            ACTION_APPLY_DAILY -> FontScaleManager.getDailyScale(this) to "日常"
            ACTION_APPLY_RECITE -> FontScaleManager.getReciteScale(this) to "背单词"
            else -> return
        }
        FontScaleManager.setFontScale(scale) { ok ->
            Toast.makeText(
                this,
                if (ok) "已切换到$label 字号 ${scaleLabel(scale)}" else "写入失败，请先授予 Root",
                Toast.LENGTH_SHORT
            ).show()
            if (ok) Haptics.tick(this)
        }
        // 消费掉 action，避免旋转屏幕后重复执行
        intent.action = null
    }

    companion object {
        const val ACTION_APPLY_DAILY = "com.fufu.fontscaletile.action.APPLY_DAILY"
        const val ACTION_APPLY_RECITE = "com.fufu.fontscaletile.action.APPLY_RECITE"
    }
}

/** 统一的倍率文案，例如 1.45x / 1.0x */
internal fun scaleLabel(scale: Float): String = FontScaleManager.formatCompact(scale) + "x"

/**
 * 界面状态与业务动作。集中在一个类里，避免 MainScreen 参数爆炸。
 * 所有可变状态都是 Compose 的 mutableState，改动自动触发重组。
 */
class AppState(private val activity: ComponentActivity) {

    private val ctx: Context = activity.applicationContext

    // ---------- 可持久化设置 ----------
    var themeMode by mutableIntStateOf(SettingsStore.themeMode(ctx))
        private set
    var hapticEnabled by mutableStateOf(SettingsStore.hapticEnabled(ctx))
        private set
    var tileLabelMode by mutableIntStateOf(SettingsStore.tileLabelMode(ctx))
        private set
    var dailyScale by mutableFloatStateOf(FontScaleManager.getDailyScale(ctx))
        private set
    var reciteScale by mutableFloatStateOf(FontScaleManager.getReciteScale(ctx))
        private set

    // ---------- 运行时状态 ----------
    /** 系统当前真实字体倍率 */
    var currentScale by mutableFloatStateOf(FontScaleManager.DEFAULT_DAILY)
        private set
    /** 可撤销的目标值，NO_UNDO 表示没有记录 */
    var undoScale by mutableFloatStateOf(SettingsStore.undoScale(ctx))
        private set
    /** Root 授权状态：null = 未知/未申请 */
    var rootGranted by mutableStateOf<Boolean?>(FontScaleManager.isRootGranted())
        private set
    var hasOverlayPermission by mutableStateOf(Settings.canDrawOverlays(ctx))
        private set
    /** 上次应用操作的时间戳，用于节流 —— 见下方 apply() 的说明 */
    private var lastApplyAt = 0L

    /** 用户点过「打开悬浮窗」但当时缺权限，等授权返回后自动补开 */
    private var pendingOverlayOpen = false

    // ==========================================================
    // 动作
    // ==========================================================

    /**
     * 应用一个倍率；成功时记录撤销点并震动。
     *
     * 【为什么用时间戳节流而不是布尔量 busy】
     * libsu 在 Root 被拒绝 / su 超时时会抛 NoShellException，且**不会触发回调**
     * （其内部只记日志）。如果用 `busy = true` 然后等回调里复位，
     * 一旦这种情况发生 busy 就永远停在 true —— 之后所有「应用」操作都会被静默吞掉，
     * 用户只看到"点了没反应"，必须重启应用。改成时间戳节流就不会有卡死态。
     */
    fun apply(scale: Float, name: String, toast: (String) -> Unit) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastApplyAt < THROTTLE_MS) return
        lastApplyAt = now

        val before = currentScale
        val target = FontScaleManager.clamp(scale)
        FontScaleManager.setFontScale(target) { ok ->
            if (ok) {
                // 只有真的变了才记录撤销点，避免撤销回同一个值
                if (abs(before - target) > 0.005f) {
                    SettingsStore.setUndoScale(ctx, before)
                    undoScale = before
                }
                Haptics.tick(ctx)
                toast("$name 字号已设为 ${scaleLabel(target)}")
            } else {
                toast("写入失败：请先授予 Root 权限")
            }
            refresh()
        }
    }

    /** 撤销到上一次的字号 */
    fun undo(toast: (String) -> Unit) {
        val target = undoScale
        if (target == SettingsStore.NO_UNDO) {
            toast("没有可撤销的记录")
            return
        }
        // 先清掉撤销点，避免反复横跳
        SettingsStore.setUndoScale(ctx, SettingsStore.NO_UNDO)
        undoScale = SettingsStore.NO_UNDO

        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastApplyAt < THROTTLE_MS) return
        lastApplyAt = now
        FontScaleManager.setFontScale(FontScaleManager.clamp(target)) { ok ->
            if (ok) {
                Haptics.tick(ctx)
                toast("已撤销回 ${scaleLabel(target)}")
            } else {
                toast("写入失败：请先授予 Root 权限")
            }
            refresh()
        }
    }
    fun updateDaily(value: Float) {
        val v = FontScaleManager.clamp(value)
        dailyScale = v
        FontScaleManager.setDailyScale(ctx, v)
    }

    fun updateRecite(value: Float) {
        val v = FontScaleManager.clamp(value)
        reciteScale = v
        FontScaleManager.setReciteScale(ctx, v)
    }

    fun updateThemeMode(index: Int) {
        themeMode = SettingsStore.indexToThemeMode(index)
        SettingsStore.setThemeMode(ctx, themeMode)
    }

    fun updateHaptic(enabled: Boolean) {
        hapticEnabled = enabled
        SettingsStore.setHapticEnabled(ctx, enabled)
    }

    fun updateTileLabelMode(mode: Int) {
        tileLabelMode = mode
        SettingsStore.setTileLabelMode(ctx, mode)
    }

    // ==========================================================
    // 读取系统真实值
    // ==========================================================
    fun refresh() {
        hasOverlayPermission = Settings.canDrawOverlays(ctx)
        rootGranted = FontScaleManager.isRootGranted()
        undoScale = SettingsStore.undoScale(ctx)

        // 用户点过「打开悬浮窗」但因缺权限被跳去授权页：
        // 授权返回后这里自动把面板弹出来，省掉"再点一次"的顿挫感。
        if (pendingOverlayOpen && hasOverlayPermission) {
            pendingOverlayOpen = false
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, FontScaleFloatingService::class.java)
            )
        }

        FontScaleManager.getCurrentFontScale { currentScale = it }
    }

    companion object {
        /**
         * 连点节流间隔。为什么不用布尔量 busy 做"进行中"标记：
         * libsu 在 Root 被拒 / su 超时时会抛 NoShellException 且**不触发回调**，
         * 若靠回调复位 busy，一旦发生就会永久卡在"进行中"，之后所有操作被静默吞掉。
         */
        private const val THROTTLE_MS = 400L
    }

    fun requestRoot(toast: (String) -> Unit) {
        toast("正在请求 Root，请在弹窗中点「允许」…")
        FontScaleManager.requestRoot { granted ->
            rootGranted = granted
            Haptics.tick(ctx)
            toast(if (granted) "Root 已就绪" else "未获得 Root 权限")
        }
    }

    fun requestOverlayPermission(toast: (String) -> Unit) {
        if (Settings.canDrawOverlays(ctx)) {
            toast("悬浮窗权限已授予")
            return
        }
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${ctx.packageName}")
        )
        val ok = runCatching { activity.startActivity(intent); true }.getOrDefault(false)
        if (ok) {
            toast("请打开「显示在其他应用上层」权限")
        } else {
            runCatching {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${ctx.packageName}")
                    )
                )
            }
            toast("请手动开启「显示在其他应用上层」")
        }
    }

    /** 打开无极调节悬浮窗；缺悬浮窗权限时先去授权，授权返回后自动继续（见 refresh()） */
    fun openOverlayWindow(toast: (String) -> Unit) {
        if (!Settings.canDrawOverlays(ctx)) {
            pendingOverlayOpen = true
            requestOverlayPermission(toast)
            return
        }
        ContextCompat.startForegroundService(
            ctx,
            Intent(ctx, FontScaleFloatingService::class.java)
        )
    }

    /** 打开系统设置（磁贴编辑入口各 ROM 不统一，给中性行为 + 明确文字指引） */
    fun openTileSettings(toast: (String) -> Unit) {
        val candidates = listOf(
            Intent("android.settings.QUICK_SETTINGS_SETTINGS"),
            Intent(Settings.ACTION_SETTINGS)
        )
        var opened = false
        for (intent in candidates) {
            if (runCatching { activity.startActivity(intent); true }.getOrDefault(false)) {
                opened = true
                break
            }
        }
        toast(
            if (opened) "下拉通知栏 → 点铅笔图标 → 把「字号」拖到常用区"
            else "请手动下拉通知栏 → 点铅笔图标 → 添加「字号」磁贴"
        )
    }

    fun openHelp() {
        activity.startActivity(Intent(activity, HelpActivity::class.java))
    }

    /** 测试：下发日常预设并回读系统真实值，确认整条链路通不通 */
    fun testApply(toast: (String) -> Unit) {
        val target = dailyScale
        FontScaleManager.setFontScale(target) { ok ->
            if (!ok) {
                toast("写入失败：Root 未授权")
                return@setFontScale
            }
            FontScaleManager.getCurrentFontScale { readBack ->
                currentScale = readBack
                toast(
                    if (abs(readBack - target) < 0.005f)
                        "生效正常：系统回读 ${scaleLabel(readBack)}"
                    else
                        "已下发 ${scaleLabel(target)}，回读 ${scaleLabel(readBack)}（可能被 ROM 拦截）"
                )
            }
        }
    }
}

// ==============================================================
// 界面
// ==============================================================

@Composable
private fun MainScreen(state: AppState, resumeSignal: Int) {
    val ctx = LocalContext.current
    val toast: (String) -> Unit = remember(ctx) {
        { msg -> Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }
    }

    // 每次页面重新可见时刷新系统真实值
    LaunchedEffect(resumeSignal) { state.refresh() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // ---------- 大标题 ----------
        Text(
            text = "字号磁贴",
            modifier = Modifier.padding(start = 28.dp, top = 20.dp, end = 28.dp),
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "通过通知栏磁贴切换系统字体大小，不进设置",
            modifier = Modifier.padding(start = 28.dp, top = 6.dp, end = 28.dp),
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )

        // ---------- 首启引导：没有 Root 时整个应用都不可用，必须显眼 ----------
        if (state.rootGranted != true) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        text = "还差一步：授予 Root 权限",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "本应用依靠 root 执行 settings put system font_scale，" +
                                "没有 Root 就无法切换字号。点下面按钮，然后在 KernelSU / " +
                                "Magisk / APatch 的弹窗里选「允许」。",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        text = "立即申请 Root",
                        onClick = { state.requestRoot(toast) },
                        submit = true
                    )
                }
            }
        }

        // ---------- 实时预览 ----------
        SmallTitle(text = "实时预览")
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            PreviewRow(
                title = "日常模式 ${scaleLabel(state.dailyScale)}",
                target = state.dailyScale,
                current = state.currentScale
            )
            CardDivider()
            PreviewRow(
                title = "背单词模式 ${scaleLabel(state.reciteScale)}",
                target = state.reciteScale,
                current = state.currentScale
            )
            Text(
                text = "预览按「切换后相对当前」的比例渲染，看到的就是实际观感。",
                modifier = Modifier.padding(16.dp),
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }

        // ---------- 当前状态 ----------
        SmallTitle(text = "当前状态")
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            InfoRow("系统字体倍率", scaleLabel(state.currentScale), highlight = true)
            CardDivider()
            InfoRow("Root 权限", rootText(state.rootGranted))
            CardDivider()
            InfoRow("悬浮窗权限", if (state.hasOverlayPermission) "已授权" else "未授权")
        }

        // ---------- 字号预设 ----------
        SmallTitle(text = "字号预设")
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SliderRow(
                title = "日常模式",
                value = state.dailyScale,
                onValueChange = state::updateDaily
            )
            CardDivider()
            SliderRow(
                title = "背单词模式",
                value = state.reciteScale,
                onValueChange = state::updateRecite
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                modifier = Modifier.weight(1f),
                text = "应用日常",
                onClick = { state.apply(state.dailyScale, "日常", toast) }
            )
            Button(
                modifier = Modifier.weight(1f),
                text = "应用背单词",
                onClick = { state.apply(state.reciteScale, "背单词", toast) },
                submit = true
            )
        }

        // ---------- 快捷操作 ----------
        SmallTitle(text = "快捷操作")
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SuperArrow(
                title = "无极调节悬浮窗",
                summary = "拖动滑块实时调整 0.80x ~ 2.00x",
                onClick = { state.openOverlayWindow(toast) }
            )
            CardDivider()
            SuperArrow(
                title = "撤销上一次调整",
                rightText = if (state.undoScale == SettingsStore.NO_UNDO) "无记录"
                else scaleLabel(state.undoScale),
                enabled = state.undoScale != SettingsStore.NO_UNDO,
                onClick = { state.undo(toast) }
            )
            CardDivider()
            SuperArrow(
                title = "测试是否生效",
                summary = "下发日常预设并回读系统真实值",
                onClick = { state.testApply(toast) }
            )
            CardDivider()
            SuperArrow(
                title = "添加磁贴",
                summary = "打开系统设置，把「字号」加进通知栏",
                onClick = { state.openTileSettings(toast) }
            )
        }

        // ---------- 外观 ----------
        SmallTitle(text = "外观")
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SuperDropdown(
                title = "外观模式",
                summary = "深色配色取自 MIUI 官方色值",
                items = SettingsStore.THEME_ITEMS,
                selectedIndex = SettingsStore.themeModeToIndex(state.themeMode),
                onSelectedIndexChange = { state.updateThemeMode(it) }
            )
            CardDivider()
            SuperSwitch(
                title = "震动反馈",
                summary = "切换字号成功时轻微震动",
                checked = state.hapticEnabled,
                onCheckedChange = { state.updateHaptic(it) }
            )
            CardDivider()
            SuperSwitch(
                title = "磁贴显示模式名",
                summary = if (state.tileLabelMode == SettingsStore.TILE_LABEL_MODE)
                    "磁贴显示「字号: 背单词」" else "磁贴显示「字号: 1.45x」",
                checked = state.tileLabelMode == SettingsStore.TILE_LABEL_MODE,
                onCheckedChange = {
                    state.updateTileLabelMode(
                        if (it) SettingsStore.TILE_LABEL_MODE else SettingsStore.TILE_LABEL_SCALE
                    )
                }
            )
        }

        // ---------- 权限 ----------
        SmallTitle(text = "权限")
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SuperArrow(
                title = "申请 Root 权限",
                rightText = rootText(state.rootGranted),
                onClick = { state.requestRoot(toast) }
            )
            CardDivider()
            SuperArrow(
                title = "申请悬浮窗权限",
                rightText = if (state.hasOverlayPermission) "已授权" else "未授权",
                onClick = { state.requestOverlayPermission(toast) }
            )
        }

        // ---------- 其他 ----------
        SmallTitle(text = "其他")
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SuperArrow(
                title = "使用说明",
                summary = "磁贴怎么加、权限怎么给、为什么不生效",
                onClick = { state.openHelp() }
            )
        }

        Text(
            text = "v1.1 · 界面基于 Miuix（MIUI / HyperOS 设计体系）",
            modifier = Modifier.fillMaxWidth().padding(28.dp),
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}

/** 卡片内的分隔线（左侧留出 16dp 内缩，符合 MIUI 列表样式） */
@Composable
private fun CardDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp),
        thickness = 1.dp,
        color = MiuixTheme.colorScheme.dividerLine
    )
}

/** 一行「标题 + 右侧值」的信息行（不可点击） */
@Composable
private fun InfoRow(title: String, value: String, highlight: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, fontSize = 16.sp)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = value,
            fontSize = 15.sp,
            color = if (highlight) MiuixTheme.colorScheme.primary
            else MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}

/** 一行「标题 + 数值 + 滑块」，用于编辑预设倍率 */
@Composable
private fun SliderRow(title: String, value: Float, onValueChange: (Float) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = title, fontSize = 16.sp)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = scaleLabel(value),
                fontSize = 15.sp,
                color = MiuixTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Slider(
            modifier = Modifier.fillMaxWidth(),
            progress = value,
            minValue = FontScaleManager.MIN_SCALE,
            maxValue = FontScaleManager.MAX_SCALE,
            decimalPlaces = 2,
            onProgressChange = onValueChange
        )
    }
}

/**
 * 预览块：用 LocalDensity 把 sp 的放大系数改成「目标倍率 / 当前倍率」，
 * 于是块内文字呈现的就是切换后的真实观感（相对当前）。
 */
@Composable
private fun PreviewRow(title: String, target: Float, current: Float) {
    val base = LocalDensity.current
    val factor = if (current > 0.01f) target / current else 1f
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
            text = title,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        Spacer(modifier = Modifier.height(8.dp))
        CompositionLocalProvider(
            LocalDensity provides Density(base.density, base.fontScale * factor)
        ) {
            Text(text = "字号示例 Aa 123", fontSize = 16.sp)
        }
    }
}

private fun rootText(granted: Boolean?): String = when (granted) {
    true -> "已授权"
    false -> "已拒绝"
    null -> "未申请"
}
