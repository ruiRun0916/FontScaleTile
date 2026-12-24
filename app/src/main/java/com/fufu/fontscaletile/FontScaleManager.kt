package com.fufu.fontscaletile

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import android.util.Log
import com.topjohnwu.superuser.Shell
import java.util.Locale

/**
 * ============================================================
 * 4. FontScaleManager.kt —— 全局字体缩放读写中枢
 * ============================================================
 *
 * 原理：系统的全局字体倍率存在 Settings.System 的 "font_scale" 键里。
 * 读取/写入它需要 WRITE_SETTINGS 或 Root。澎湃 OS 上普通应用拿不到，
 * 所以统一走 Root：settings put / get system font_scale。
 *
 * 线程模型（重点，别踩坑）：
 *  · libsu 的 .submit { } 回调 **默认在主线程** 触发，可以直接刷新 UI。
 *  · .exec() 是 **阻塞** 的，绝对不能在主线程调用；本类提供了带 @WorkerThread
 *    语义的 xxxSync 方法，只允许在子线程用。
 */
object FontScaleManager {

    private const val TAG = "FontScaleManager"

    // ---------- SharedPreferences ----------
    private const val PREFS_NAME = "font_scale_prefs"
    private const val KEY_DAILY = "preset_daily"
    private const val KEY_RECITE = "preset_recite"

    // ---------- 取值范围 / 默认值 ----------
    /** 系统最低允许倍率（低于 0.8 系统 UI 会开始错位） */
    const val MIN_SCALE = 0.8f
    /** 上限 2.0，再高系统会开始裁切文字 */
    const val MAX_SCALE = 2.0f
    const val DEFAULT_DAILY = 1.0f
    const val DEFAULT_RECITE = 1.45f

    private const val SYS_KEY = "font_scale"

    // ==========================================================
    // 预设值（SharedPreferences）
    // ==========================================================

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 把任意值夹到合法区间，避免用户输入 0.1x 把系统搞崩 */
    fun clamp(scale: Float): Float = scale.coerceIn(MIN_SCALE, MAX_SCALE)

    fun getDailyScale(ctx: Context): Float =
        clamp(prefs(ctx).getFloat(KEY_DAILY, DEFAULT_DAILY))

    fun getReciteScale(ctx: Context): Float =
        clamp(prefs(ctx).getFloat(KEY_RECITE, DEFAULT_RECITE))

    fun setDailyScale(ctx: Context, value: Float) {
        prefs(ctx).edit().putFloat(KEY_DAILY, clamp(value)).apply()
    }

    fun setReciteScale(ctx: Context, value: Float) {
        prefs(ctx).edit().putFloat(KEY_RECITE, clamp(value)).apply()
    }

    // ==========================================================
    // 核心：写入 font_scale
    // ==========================================================

    /**
     * 写入全局字体倍率（异步，回调在主线程）。
     *
     * 【为什么必须 Lang.US 格式化】：某些地区 Locale（如德语/法语）小数点是逗号，
     * "1,45" 会被 settings 当成非法值直接忽略。用 Locale.US 永久规避。
     */
    fun setFontScale(scale: Float, onDone: ((Boolean) -> Unit)? = null) {
        val value = clamp(scale)
        val cmd = buildSetCommand(value)
        Log.d(TAG, "执行: $cmd")
        Shell.cmd(cmd).submit { result ->
            // 这个 lambda 在主线程执行，可以直接 updateTile / 刷 UI
            if (result.isSuccess) {
                Log.d(TAG, "设置成功 -> $value")
            } else {
                Log.e(TAG, "设置失败: ${result.err.joinToString("\n")}")
            }
            onDone?.invoke(result.isSuccess)
        }
    }

    /**
     * 阻塞版写入 —— **只能在子线程调用**。
     * 适合放在前台服务的 worker 里做批量操作。
     */
    fun setFontScaleSync(scale: Float): Boolean {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "setFontScaleSync() 不能在主线程调用，会 ANR"
        }
        return Shell.cmd(buildSetCommand(clamp(scale))).exec().isSuccess
    }

    private fun buildSetCommand(scale: Float): String =
        // %.2f 保留两位，例如 1.45；不要用 %.1f，会丢掉 1.45 这样的精度
        String.format(Locale.US, "settings put system %s %.2f", SYS_KEY, clamp(scale))

    // ==========================================================
    // 核心：读取 font_scale
    // ==========================================================

    /**
     * 读取系统当前真实的字体倍率（异步，回调在主线程）。
     * 注意：设置项从未被写过时，`settings get` 返回字符串 "null"，必须兜底。
     */
    fun getCurrentFontScale(onResult: (Float) -> Unit) {
        Shell.cmd("settings get system $SYS_KEY").submit { result ->
            val raw = result.out.firstOrNull()
            if (!result.isSuccess) Log.w(TAG, "读取失败: ${result.err.joinToString("\n")}")
            onResult(parseScale(raw))
        }
    }

    /** 阻塞版读取 —— 只能在子线程调用 */
    fun getCurrentFontScaleSync(): Float {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "getCurrentFontScaleSync() 不能在主线程调用"
        }
        val out = Shell.cmd("settings get system $SYS_KEY").exec().out.firstOrNull()
        return parseScale(out)
    }

    /** "null" / "" / 非法值 一律回落到 1.0 */
    private fun parseScale(raw: String?): Float {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.equals("null", ignoreCase = true)) return DEFAULT_DAILY
        return text.toFloatOrNull()?.let { clamp(it) } ?: DEFAULT_DAILY
    }

    // ==========================================================
    // Root 权限
    // ==========================================================

    /**
     * 主动申请 Root：调用 Shell.getShell 会触发 su 弹窗。
     * 回调在主线程，isRoot=false 说明用户点了拒绝或设备未 root。
     */
    fun requestRoot(onResult: (Boolean) -> Unit) {
        Shell.getShell { shell ->
            Log.d(TAG, "getShell 完成, isRoot=${shell.isRoot}")
            onResult(shell.isRoot)
        }
    }

    /** 是否已经拿到 Root（返回 null 表示"还不知道"，需先 requestRoot） */
    fun isRootGranted(): Boolean? = Shell.isAppGrantedRoot()

    // ==========================================================
    // 小工具
    // ==========================================================

    /**
     * 固定两位小数格式化，附带 "x" 后缀，例如 1.0 -> "1.00x"。
     *
     * 【保留不动】此方法签名/行为维持原样，兼容既有调用方；
     * 新的 UI 显示请用 formatCompact()，写命令行用 buildSetCommand() 的 %.2f。
     */
    fun format(scale: Float): String = String.format(Locale.US, "%.2fx", scale)

    /**
     * 紧凑格式化（去掉小数点后多余的 0），**用于 UI 显示层**，不带 "x" 后缀。
     *
     * 映射示例：1.0 -> "1.0"、1.45 -> "1.45"、1.4 -> "1.4"、0.8 -> "0.8"、2.0 -> "2.0"。
     * 磁贴 label 会用 "字号: ${'$'}{formatCompact(x)}x" 拼出 "字号: 1.0x" / "字号: 1.45x"。
     */
    fun formatCompact(scale: Float): String {
        // 先出两位小数，再判断是否以 "0" 结尾：是则删掉末尾这一个字符
        val two = String.format(Locale.US, "%.2f", clamp(scale))
        return if (two.endsWith("0")) two.dropLast(1) else two
    }

    /** 判断两个倍率是否视觉上相等（浮点误差容忍） */
    fun isSame(a: Float, b: Float): Boolean = kotlin.math.abs(a - b) < 0.005f
}
