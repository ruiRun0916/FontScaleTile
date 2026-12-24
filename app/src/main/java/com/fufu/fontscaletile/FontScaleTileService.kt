package com.fufu.fontscaletile

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import kotlin.math.abs

/**
 * ============================================================
 * 5. FontScaleTileService.kt —— 通知栏磁贴
 * ============================================================
 *
 * 交互：
 *  · 单击：在「日常预设」和「背单词预设」之间循环切换。
 *  · 长按：由系统拉起声明了
 *          android.service.quicksettings.action.QS_TILE_PREFERENCES
 *          的 OverlayLauncherActivity（见 Manifest），该透明跳板再拉起悬浮调节窗。
 *
 * 【重要事实 —— 关于长按】
 *  android.service.quicksettings.TileService 的 **公开 API 里根本没有 onLongClick()**
 *  这个方法（javap 校验 android-34 的 android.jar 以及官方文档均确认：
 *  公开方法只有 onClick / onStartListening / onTileAdded / ... / startActivityAndCollapse）。
 *  所以下面 **不能** 写 `override fun onLongClick()`，否则编译报
 *  "'onLongClick' overrides nothing"。
 *  系统处理长按的唯一官方途径，就是去启动带 QS_TILE_PREFERENCES intent-filter
 *  的 Activity —— 这条路径在 Android 7~15 全版本通用，因此本工程统一采用它。
 *
 * 状态：
 *  · onStartListening() 时读系统真实值，刷新 label / state，
 *    避免用户用系统设置改过字号后磁贴显示与实际不一致。
 */
class FontScaleTileService : TileService() {

    companion object {
        private const val TAG = "FontScaleTile"

        /**
         * 通知系统尽快回调 [onStartListening] 刷新磁贴状态。
         * 在悬浮窗或通知栏快捷按钮改完字号后调用，确保磁贴与系统值一致。
         */
        fun requestRefresh(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, FontScaleTileService::class.java)
                )
            }
        }
    }

    /** 用户把磁贴添加到通知栏时触发：立即同步一次状态，避免初始显示是占位值 */
    override fun onTileAdded() {
        super.onTileAdded()
        syncTileFromSystem()
    }

    /** 磁贴被"展开"（下拉通知栏可见）时触发 —— 用来做状态同步 */
    override fun onStartListening() {
        super.onStartListening()
        syncTileFromSystem()
    }

    /** 下拉栏收起时触发（可用来释放资源，简单场景空实现即可） */
    override fun onStopListening() {
        super.onStopListening()
    }

    // ==========================================================
    // 单击：日常 <-> 背单词 循环
    // ==========================================================
    override fun onClick() {
        super.onClick()
        val ctx = applicationContext

        // 1. 先读系统真实值（异步，回调在主线程）
        FontScaleManager.getCurrentFontScale { current ->
            val daily = FontScaleManager.getDailyScale(ctx)
            val recite = FontScaleManager.getReciteScale(ctx)

            // 2. 判断当前更接近哪个预设，然后切到"另一个"
            val closerToRecite = abs(current - recite) < abs(current - daily)
            val target = if (closerToRecite) daily else recite
            Log.d(TAG, "click: current=$current -> target=$target")

            // 3. 执行 root 写入，成功后立刻回读刷新磁贴
            FontScaleManager.setFontScale(target) { ok ->
                if (!ok) {
                    // 没 Root 时给用户一个视觉反馈，而不是静默失败
                    qsTile?.apply {
                        // label / state / updateTile 自 API 24 起就可用，必须无条件执行，
                        // 否则低版本（API 26~28）上磁贴既不提示也不变色。
                        label = "需要 Root"
                        state = Tile.STATE_UNAVAILABLE
                        // subtitle 的 setter 是 API 29 (Q) 才引入的方法（见 android-34 的
                        // api-versions.xml：setSubtitle since="29"）。本工程 minSdk 26，
                        // 直接调用会在 API 26~28 上抛 NoSuchMethodError 把服务搞崩，故加守卫。
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            subtitle = "点击授权"
                        }
                        updateTile()
                    }
                } else {
                    // 记录撤销点（供「撤销上一次调整」使用）+ 轻震动（盲操时确认已生效）
                    if (!FontScaleManager.isSame(current, target)) {
                        SettingsStore.setUndoScale(ctx, current)
                    }
                    Haptics.tick(ctx)
                    syncTileFromSystem()
                }
            }
        }
    }

    // ==========================================================
    // 状态同步：把系统真实值写进磁贴
    // ==========================================================
    private fun syncTileFromSystem() {
        val ctx = applicationContext
        FontScaleManager.getCurrentFontScale { current ->
            val tile = qsTile ?: return@getCurrentFontScale
            val daily = FontScaleManager.getDailyScale(ctx)
            val recite = FontScaleManager.getReciteScale(ctx)

            // 更接近背单词预设 -> 高亮（激活态），否则普通态
            val reciteActive = abs(current - recite) < abs(current - daily)

            tile.state = if (reciteActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            // label 文案由设置决定：
            //   倍率模式  → "字号: 1.45x"（去尾零紧凑小数）
            //   模式名模式 → "字号: 背单词" / "字号: 日常"（更短，不容易被 ROM 截断）
            val labelText = if (SettingsStore.tileLabelMode(ctx) == SettingsStore.TILE_LABEL_MODE) {
                // 既不在日常也不在背单词（用户在悬浮窗里拖了个中间值）时，
                // 不能硬套预设名，否则会显示成"日常"误导人。
                val modeName = when {
                    FontScaleManager.isSame(current, recite) -> "背单词"
                    FontScaleManager.isSame(current, daily) -> "日常"
                    else -> "自定义"
                }
                "字号: $modeName"
            } else {
                "字号: ${FontScaleManager.formatCompact(current)}x"
            }
            tile.label = labelText
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // 副标题（Android 10+）与 label / 悬浮窗复用同一套模式判断，
                // 避免自定义倍率（如 1.20x）时 label 显示「自定义」而 subtitle 却写着「日常模式」。
                tile.subtitle = FontScaleFloatingService.describeModeOf(ctx, current)
                // 无障碍描述：与可见文案保持一致（Tile.setContentDescription 为 API 29+）
                tile.contentDescription = labelText
            }
            // 必须在主线程调用；libsu 的 submit 回调默认就在主线程，直接刷即可
            tile.updateTile()
        }
    }
}
