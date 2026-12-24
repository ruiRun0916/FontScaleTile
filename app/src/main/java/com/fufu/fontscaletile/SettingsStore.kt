package com.fufu.fontscaletile

import android.content.Context
import android.content.SharedPreferences

/**
 * 应用设置的持久化层（与 [FontScaleManager] 共用同一个 SharedPreferences 文件，
 * 这样字号预设和外观设置放在一起，导出/清理时不会漏）。
 *
 * 说明：这里只负责「读」，写入用 setXxx()；UI 层的响应式状态由 Compose 的
 * mutableStateOf 持有，变化时回写到这里。
 */
object SettingsStore {

    // ---------- 外观模式 ----------
    const val THEME_SYSTEM = 0
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

    // ---------- 磁贴 label 显示模式 ----------
    /** 显示倍率数值，例如「字号: 1.45x」 */
    const val TILE_LABEL_SCALE = 0
    /** 显示模式名，例如「字号: 背单词」 */
    const val TILE_LABEL_MODE = 1

    /** 没有可撤销的值时的哨兵 */
    const val NO_UNDO = -1f

    private const val PREFS_NAME = "font_scale_prefs"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_HAPTIC = "haptic_enabled"
    private const val KEY_TILE_LABEL = "tile_label_mode"
    private const val KEY_UNDO = "undo_scale"
    private const val KEY_OVERLAY_X = "overlay_x"
    private const val KEY_OVERLAY_Y = "overlay_y"

    /** 悬浮窗位置未设置过的哨兵值 */
    const val OVERLAY_POS_UNSET = Int.MIN_VALUE

    const val THEME_ITEMS_INDEX_SYSTEM = 0
    val THEME_ITEMS = listOf("跟随系统", "浅色", "深色")

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---------- 外观 ----------
    fun themeMode(ctx: Context): Int =
        prefs(ctx).getInt(KEY_THEME, THEME_SYSTEM).coerceIn(THEME_SYSTEM, THEME_DARK)

    fun setThemeMode(ctx: Context, mode: Int) {
        prefs(ctx).edit().putInt(KEY_THEME, mode.coerceIn(THEME_SYSTEM, THEME_DARK)).apply()
    }

    /** 把存储值映射成 SuperDropdown 的选中下标（两者取值恰好一致，但显式转换更安全） */
    fun themeModeToIndex(mode: Int): Int = mode.coerceIn(THEME_SYSTEM, THEME_DARK)

    fun indexToThemeMode(index: Int): Int = index.coerceIn(THEME_SYSTEM, THEME_DARK)

    // ---------- 震动反馈 ----------
    fun hapticEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_HAPTIC, true)

    fun setHapticEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_HAPTIC, enabled).apply()
    }

    // ---------- 磁贴 label 模式 ----------
    fun tileLabelMode(ctx: Context): Int =
        prefs(ctx).getInt(KEY_TILE_LABEL, TILE_LABEL_SCALE)
            .coerceIn(TILE_LABEL_SCALE, TILE_LABEL_MODE)

    fun setTileLabelMode(ctx: Context, mode: Int) {
        prefs(ctx).edit().putInt(KEY_TILE_LABEL, mode.coerceIn(TILE_LABEL_SCALE, TILE_LABEL_MODE))
            .apply()
    }

    // ---------- 撤销 ----------
    /** 记录「改之前」的倍率，用于一键回退；[NO_UNDO] 表示没有可撤销的操作 */
    fun undoScale(ctx: Context): Float = prefs(ctx).getFloat(KEY_UNDO, NO_UNDO)

    fun setUndoScale(ctx: Context, scale: Float) {
        prefs(ctx).edit().putFloat(KEY_UNDO, scale).apply()
    }

    fun hasUndo(ctx: Context): Boolean = undoScale(ctx) != NO_UNDO

    // ---------- 悬浮窗位置记忆 ----------
    /** 记住用户把悬浮窗拖到哪儿，下次打开还在原位 */
    fun overlayX(ctx: Context): Int = prefs(ctx).getInt(KEY_OVERLAY_X, OVERLAY_POS_UNSET)

    fun overlayY(ctx: Context): Int = prefs(ctx).getInt(KEY_OVERLAY_Y, OVERLAY_POS_UNSET)

    fun setOverlayPosition(ctx: Context, x: Int, y: Int) {
        prefs(ctx).edit().putInt(KEY_OVERLAY_X, x).putInt(KEY_OVERLAY_Y, y).apply()
    }
}
