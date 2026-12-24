package com.fufu.fontscaletile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * ============================================================
 * 主题层：Miuix（MIUI/HyperOS 视觉体系）+ 夜间模式
 * ============================================================
 *
 * 【为什么要自己算深色】
 * Miuix 的 MiuixTheme 默认取 `MiuixTheme.colorScheme`，而它的 LocalColors 默认值是
 * `lightColorScheme()` —— 也就是说 **Miuix 自身不会跟随系统深色**，
 * 必须由调用方显式传 darkColorScheme()。这就是夜间模式要在这里做的原因。
 *
 * 配色直接来自 Miuix 官方 token：
 *   浅色 primary #3482FF（MIUI 蓝）、background #F7F7F7、surface #FFFFFF
 *   深色 primary #277AF7、background #101010、surface #242424
 */
@Composable
fun AppTheme(
    themeMode: Int,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        SettingsStore.THEME_LIGHT -> false
        SettingsStore.THEME_DARK -> true
        else -> systemDark // 跟随系统
    }

    // 记住配色对象，避免每次重组都新建（Colors 内部是 mutableStateOf，重建会打断动画）
    val colors = remember(dark) {
        if (dark) darkColorScheme() else lightColorScheme()
    }

    // 状态栏/导航栏图标颜色 + 窗口底色跟随主题，避免「深色界面 + 浅色窗口底」闪白边。
    // 用 LaunchedEffect(dark) 而不是 SideEffect：后者每次重组都会执行一遍
    // （会反复新建 ColorDrawable），而这里只在深浅色真正切换时才需要执行。
    val view = LocalView.current
    LaunchedEffect(dark) {
        val activity = view.context.findActivity() ?: return@LaunchedEffect
        val window = activity.window
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        window.setBackgroundDrawable(ColorDrawable(colors.background.toArgb()))
    }

    MiuixTheme(colors = colors) {
        // 用主题背景色铺满（配合 edge-to-edge，颜色会延伸到状态栏/导航栏后面）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.background)
        ) {
            content()
        }
    }
}

/**
 * 从任意 Context 里找出宿主 Activity。
 * Compose 的 LocalView.context 可能是 ContextWrapper 链路，不能直接强转。
 */
fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
