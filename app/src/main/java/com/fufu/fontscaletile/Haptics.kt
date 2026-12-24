package com.fufu.fontscaletile

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * 震动反馈。
 *
 * 用途：切换字号成功时给一下轻震动，盲操（下拉通知栏点磁贴）时能确认"生效了"。
 * 受设置项开关控制 —— 不喜欢震动的人可以关掉。
 */
object Haptics {

    /** 磁贴/悬浮窗触发的轻震动（时长很短，不影响体验） */
    private const val TICK_MS = 18L

    /** 震动幅度：约 40% 强度，够感知但不吵 */
    private const val AMPLITUDE = 100

    /**
     * 按设置决定是否震动。
     * 磁贴、悬浮窗、主界面切换字号时统一走这里。
     */
    fun tick(context: Context) {
        if (!SettingsStore.hapticEnabled(context)) return
        runCatching { vibrateInternal(context) }
    }

    private fun vibrateInternal(context: Context) {
        val vibrator = obtainVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(
                VibrationEffect.createOneShot(TICK_MS, AMPLITUDE)
            )
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(TICK_MS)
        }
    }

    private fun obtainVibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)
                    as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
}
