package com.fufu.fontscaletile

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * ============================================================
 * 6.5 OverlayLauncherActivity —— 长按磁贴的「透明跳板」
 * ============================================================
 *
 * 这个 Activity 没有任何界面（透明主题 + noHistory），存在的唯一意义：
 *   系统长按磁贴时，会去找声明了 action.QS_TILE_PREFERENCES 的 Activity —— 就是它。
 *   它被拉起后立刻启动悬浮窗服务并 finish()，用户看到的就是"弹窗"。
 *
 * 【事实澄清】API 34（含）之前，android.service.quicksettings.TileService 里
 * **没有** onLongClick() 这个公开方法（用 `javap android-34/android.jar` 证实）。
 * 官方文档原文："Long-tapping a tile prompts the App Info screen for the user.
 * To override this behavior and instead launch an activity for setting preferences,
 * add an ACTION_QS_TILE_PREFERENCES intent-filter"。
 * 所以长按统一走这条 QS_TILE_PREFERENCES 路径，Android 7~15（含澎湃 OS）全版本通用。
 *
 * 为什么用 Activity 跳板而不是 TileService 直接 startService？
 *   · 官方长按入口就是 Activity；
 *   · 而且 Activity 处于前台时启动前台服务 + 申请权限都不受后台限制。
 */
class OverlayLauncherActivity : Activity() {

    companion object {
        private const val TAG = "OverlayLauncher"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 不要 setContentView —— 保持完全透明
        Log.d(TAG, "launcher 被拉起，开始处理")

        if (Settings.canDrawOverlays(this)) {
            // 有悬浮窗权限：直接拉前台服务
            ContextCompat.startForegroundService(
                this,
                Intent(this, FontScaleFloatingService::class.java)
            )
        } else {
            // 没权限：明确提示，并直接跳到系统的"显示在其他应用上层"授权页（澎湃 OS 上同样适用）
            Toast.makeText(this, "请先授予「显示在其他应用上层」权限", Toast.LENGTH_LONG).show()
            startActivitySafely(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }

        finish()
        // 干掉从透明 Activity 到桌面的默认转场动画，避免闪一下
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun startActivitySafely(intent: Intent) {
        runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.e(TAG, "跳转失败", it) }
    }
}
