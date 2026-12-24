package com.fufu.fontscaletile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 常驻通知里「日常 / 背单词」两个快捷按钮的接收器。
 *
 * 存在意义：不需要下拉通知栏再展开磁贴，通知栏直接一点就切，
 * 对躺着刷手机的场景很实用。
 *
 * 安全：Manifest 里声明为 exported="false"，只有本应用（以及本应用发出的
 * PendingIntent）能触发。
 */
class QuickActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val target = when (intent.action) {
            ACTION_APPLY_DAILY -> FontScaleManager.getDailyScale(appContext)
            ACTION_APPLY_RECITE -> FontScaleManager.getReciteScale(appContext)
            else -> return
        }
        // 先读取当前值用于记录撤销点，再写入目标字号并同步所有界面（通知 / 悬浮窗 / 磁贴）
        FontScaleManager.getCurrentFontScale { current ->
            FontScaleManager.setFontScale(target) { ok ->
                if (!ok) return@setFontScale
                if (!FontScaleManager.isSame(current, target)) {
                    SettingsStore.setUndoScale(appContext, current)
                }
                Haptics.tick(appContext)
                // 关键：通知按钮切完字号后，同步刷新通知、悬浮窗滑块和通知栏磁贴。
                FontScaleFloatingService.refreshNotificationIfRunning(appContext, target)
                FontScaleFloatingService.syncUiIfRunning(target)
                FontScaleTileService.requestRefresh(appContext)
            }
        }
    }

    companion object {
        const val ACTION_APPLY_DAILY = "com.fufu.fontscaletile.action.NOTIFY_DAILY"
        const val ACTION_APPLY_RECITE = "com.fufu.fontscaletile.action.NOTIFY_RECITE"
    }
}
