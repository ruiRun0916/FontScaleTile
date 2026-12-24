package com.fufu.fontscaletile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 使用说明页 —— 同样走 Miuix 体系与夜间模式。
 * 内容全部是用户真正会卡住的地方（磁贴怎么加、权限怎么给、为什么不生效）。
 */
class HelpActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val themeMode = SettingsStore.themeMode(this)

        setContent {
            AppTheme(themeMode = themeMode) {
                HelpScreen(onClose = { finish() })
            }
        }
    }
}

private data class HelpSection(val title: String, val paragraphs: List<String>)

private val HELP_SECTIONS = listOf(
    HelpSection(
        "一、先把磁贴加到通知栏",
        listOf(
            "1. 下拉通知栏（有的系统要再下拉一次展开全部）",
            "2. 点右上角的铅笔/编辑图标，进入磁贴编辑页",
            "3. 在下方的可用磁贴里找到「字号」",
            "4. 长按拖到上方的常用区域，松手即可",
            "如果编辑页里找不到「字号」，先在本应用里点一次「添加磁贴」按钮，让系统加载一次磁贴列表。"
        )
    ),
    HelpSection(
        "二、权限要给对",
        listOf(
            "Root 权限：必须给，不给就用不了。本应用靠它执行 settings put system font_scale。",
            "悬浮窗权限（显示在其他应用上层）：只有长按磁贴弹无极调节面板才需要。不给的话单击磁贴依然正常。",
            "通知权限：Android 13 以上会被要求，用于显示「字号调节中」的常驻通知，以及通知里的快捷按钮。"
        )
    ),
    HelpSection(
        "三、怎么用",
        listOf(
            "单击磁贴：在「日常」和「背单词」两个预设之间来回切换，磁贴上会显示当前倍率。",
            "长按磁贴：弹出无极调节面板，拖动滑块在 0.80x ~ 2.00x 之间自由调。",
            "桌面长按应用图标：可以直接选「日常字号」或「背单词字号」，不用进应用。",
            "常驻通知里也有「日常 / 背单词」两个按钮，随手就能切。"
        )
    ),
    HelpSection(
        "四、为什么不生效",
        listOf(
            "1. 先点「测试是否生效」，它会下发一次并回读系统真实值。回读值和你设置的不一致，说明被 ROM 拦了。",
            "2. 澎湃 OS / MIUI 对后台管控较严：把本应用加入省电白名单（无限制），否则长按磁贴可能不弹面板。",
            "3. 少数 ROM 会锁定字体大小（比如开了「超大字体」无障碍选项），这时系统会覆盖掉 font_scale。",
            "4. 部分应用（游戏、部分金融应用）自己管理字号，不跟随系统设置，属于正常现象。"
        )
    ),
    HelpSection(
        "五、关于安全范围",
        listOf(
            "建议范围 0.80x ~ 2.00x。低于 0.80x 系统界面会开始错位，高于 2.00x 大量界面会裁切文字。",
            "本应用已经把这个范围写死，不会让你把系统调到无法使用的地步。",
            "任何时候你都可以回系统设置里手动改回来，或者点「撤销上一次调整」。"
        )
    )
)

@Composable
private fun HelpScreen(onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Text(
            text = "使用说明",
            modifier = Modifier.padding(start = 28.dp, top = 20.dp, end = 28.dp),
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(4.dp))

        HELP_SECTIONS.forEach { section ->
            SmallTitle(text = section.title)
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    section.paragraphs.forEach { p ->
                        Text(
                            text = p,
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceSecondary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Button(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            text = "知道了",
            onClick = onClose,
            submit = true
        )
        Spacer(modifier = Modifier.height(28.dp))
    }
}
