# 字号磁贴 v1.1 · 通宵优化验收报告

**窗口**：2026-09-24 01:27 → 02:45（持续自主迭代，共 8 轮）
**产物**：`字号磁贴-v1.1-miuix.apk`（2,175,771 字节 / 2.17 MB，已签名）
`SHA-256 = ed6c5a2452c95ff7e46f6a56c161a440d17a38f58207d22809473bedc8241425`

---

## TL;DR

按你的要求把 UI 全面重构成 **Miuix（小米开源的 MIUI/HyperOS Compose 设计体系）**，补齐 **夜间模式**，新增 **6 项功能**，过程中自主发现并修掉 **4 个真实 bug**。正式包从 4.4 MB 压到 **2.17 MB**，编译 0 warning。

**结论：v1.1 可以直接装机验收，但真机相关的项目我这边测不了（无设备），最后一节列了自测清单。**

---

## 一、最重要的一个技术决策（我推翻了自己的调研结论）

你要求「UI 用 miuix」。这事有个硬门槛，我先把数据摆出来：

| 版本 | 要求 Kotlin | 要求 Compose | minCompileSdk | 结论 |
|---|---|---|---|---|
| miuix 0.9.4（最新） | 2.4.20 | 1.10+ | **37** | 不可用（本机只有 android-34） |
| miuix 0.8.8 | 2.3.20 | 1.10.3 | 36 | 不可用 |
| **miuix 0.2.9** | **2.0.21** | **1.7.0** | **1** | **可用** |

我先派了一个调研 agent 去查，它给的结论是「不引库、手写等效样式」—— 但它只评估了**最新版**（要 compileSdk 37 + Kotlin 2.4.20，确实不现实），没有逐版本验证。

我接着自己做实测：
1. 下载 `miuix-android-0.2.9.aar`，读它的 `aar-metadata.properties` → `minCompileSdk=1`，AAR 自身 minSdk 26；
2. 读它的 POM → 只要 Kotlin 2.0.21 + JetBrains Compose 1.7.0；
3. **实际编译验证**：把 Kotlin 从 1.9.24 升到 2.0.21、加 Compose 插件、引 Miuix 0.2.9，建一个 MIUI 设置页骨架 → `BUILD SUCCESSFUL`。

所以**引库路线成立**，我据此推翻了调研结论，走真 Miuix（而不是"看起来像 MIUI 的手写样式"）。

顺带踩到两个坑，都已解决：
- Miuix 的传递依赖**不会**把 `androidx.compose.foundation.layout.*` 暴露到编译类路径 → 必须显式声明 `androidx.compose.ui/foundation/runtime:1.7.0`，否则满屏 `Unresolved reference 'Column'`。
- `miuix-icons:0.2.9` **不存在**（404）→ 图标本来就在主包里，去掉这个依赖。

---

## 二、UI 重构（Miuix + 夜间模式）

页面结构完全按 MIUI 设置页的信息层级重排：**大标题 → SmallTitle 分组 → Card 卡片 → 卡内「一行一项」**，组件全部来自 Miuix：`Card` / `SmallTitle` / `SuperArrow` / `SuperSwitch` / `SuperDropdown` / `Slider` / `Button` / `HorizontalDivider`。

**夜间模式**：Miuix 的 `MiuixTheme` 默认**不跟随**系统深色（其 `LocalColors` 默认值是 `lightColorScheme()`），必须调用方显式传 `darkColorScheme()`。所以做了「跟随系统 / 浅色 / 深色」三态，配色直接用 MIUI 官方 token：

| 用途 | 浅色 | 深色 |
|---|---|---|
| 主色 primary | `#3482FF` | `#277AF7` |
| 背景 background | `#F7F7F7` | `#101010` |
| 卡片 surface | `#FFFFFF` | `#242424` |
| 主文字 onSurface | `#000000` | `#E8E8E8` |

切换时同步改窗口底色与状态栏/导航栏图标色（用 `LaunchedEffect(dark)` 而不是 `SideEffect`，后者每次重组都会重建 ColorDrawable）。

**顺带修了一个真实的可见缺陷**：原来的 `android:icon` 用的是**纯白矢量图**，在浅色桌面上几乎看不见。已换成 MIUI 蓝底的自适应图标（`mipmap-anydpi-v26` + 108dp 前景层，含 Android 13+ 主题化图标的 monochrome 层）。

---

## 三、新增功能（6 项）

1. **实时预览** —— 主界面直接用 `LocalDensity` 覆盖 sp 放大系数，按「目标倍率 ÷ 当前倍率」渲染示例文字，看到的就是切换后的真实观感。日常/背单词两个预设各一块，可对比。
2. **夜间模式三态** —— 跟随系统 / 浅色 / 深色，即时生效并持久化。
3. **撤销上一次调整** —— 记录改动前的倍率，一键回退（磁贴、主界面都会记录）。
4. **通知栏快捷按钮** —— 悬浮窗的常驻通知里直接放「日常 / 背单词」，不用展开磁贴。通知同时实时显示当前倍率，点通知进应用。
5. **桌面长按快捷方式** —— 长按桌面图标可直接选「日常字号 / 背单词字号」，不进应用。
6. **震动反馈 + 磁贴文案模式** —— 切换成功时轻震动（可关）；磁贴 label 可在「倍率」与「模式名」之间切换（部分 ROM 会截断长文本，模式名更短）。

另外：**使用说明页**（磁贴怎么加、权限怎么给、为什么不生效）、**悬浮窗位置记忆**（拖到哪下次还开在哪）、**首启引导卡**（没给 Root 时顶部醒目提示）、**自绘 MIUI 风格滑块**（替换系统 SeekBar，与主界面观感一致）、滑块无障碍支持。

---

## 四、自主发现并修复的 4 个真实 bug

| # | 严重度 | 位置 | 问题 | 后果 |
|---|---|---|---|---|
| 1 | **会导致功能卡死** | `AppState` | 用布尔量 `busy` 做防连点，但 libsu 在 Root 被拒 / su 超时时**不触发回调** → `busy` 永远停在 true | 之后所有「应用」按钮静默失效，只能重启应用。已改为时间戳节流（无卡死态） |
| 2 | 显示错误 | `FontScaleTileService` | 「模式名」模式下遇到自定义倍率（如悬浮窗拖到 1.2x）硬套成「日常」 | 磁贴显示与事实不符。已改为显示「自定义」 |
| 3 | 状态不一致 | `QuickActionReceiver` + 悬浮窗服务 | 服务与接收器各写一份通知文案 | 用通知按钮切字号后，通知还显示旧数值。已收敛到单一定义处 |
| 4 | 语义错误 | `FontScaleFloatingService` | 前台服务启动时用 `undoScale`（撤销点）当通知文案 | 撤销点≠当前字号，会短暂显示错误数值。已改为中性占位文案后立刻同步真值 |

Bug 1 值得单独说：它是「按钮点了没反应」这类最难排查的问题，根因在于 **libsu 的超时异常不会回调**这个语义（上一轮 QA 用反编译证实过，但当时没人把它和 UI 层的状态机联系起来）。

---

## 五、产物与验证

```
字号磁贴-v1.1-miuix.apk     2,175,771 B (2.17 MB)  ← 装这个
FontScaleTile-miuix/app/build/outputs/apk/debug/app-debug.apk  10.8 MB（备用）
```

| 验证项 | 结果 |
|---|---|
| 编译 | `clean assembleDebug assembleRelease` → BUILD SUCCESSFUL，**0 warning** |
| 签名 | `apksigner verify` → Verifies，v2=true，证书 SHA-256 `a110820b…80f7`（与 v1.0 同一证书，可覆盖升级） |
| 清单 | versionCode 2 / versionName 1.1 / minSdk 26 / targetSdk 34 / label「字号磁贴」 |
| 组件完整性 | 12 个 activity/service/receiver/meta-data/property 节点，含 `BIND_QUICK_SETTINGS_TILE`、`QS_TILE_PREFERENCES`、`foregroundServiceType=0x40000000` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` |
| R8 存活 | `MainActivity` / `HelpActivity` / 两个 Service / 跳板 Activity / 接收器 / `App` / `libsu Shell` 全部在 dex 中 |
| 资源 | `mipmap/ic_launcher`（自适应图标）、`drawable/ic_font_scale`、`xml/shortcuts` 均在，未被 shrinkResources 误裁 |
| 体积优化 | 开启 R8 + shrinkResources：4.38 MB → **2.17 MB** |

工程目录：`/Users/fufu/WorkBuddy/2026-09-23-22-29-25/FontScaleTile-miuix`
（原 v1.0 的纯 View 版工程 `FontScaleTile/` 完整保留，可对比回退）

---

## 六、没能验证的部分（说清楚，不粉饰）

本机 `adb devices` 为空，**没有真机**，所以以下只能靠你在手机上验：

1. 安装与冷启动（含新自适应图标在桌面/主题化图标下的显示）
2. Root 是否真的授予，`settings put system font_scale` 是否真的改变全局字号
3. 澎湃 OS 长按磁贴 → 弹悬浮窗的端到端表现
4. **Miuix 组件在真机上的实际渲染**（Compose 界面只在编译层面验证过，视觉效果需要你亲眼看）
5. 夜间模式与系统深色的实际切换观感
6. 后台 FGS 管控是否拦悬浮窗

### 上机自测（6 步）
1. 装 `字号磁贴-v1.1-miuix.apk`（覆盖安装即可，与 v1.0 同包名同证书）
2. 打开 App → 顶部会提示「还差一步：授予 Root 权限」→ 点「立即申请」→ 弹窗选**允许**
3. 看「实时预览」两块示例文字是否大小不同 → 说明预览逻辑生效
4. 切「外观模式」到**深色** → 整个界面应该立刻变深，状态栏图标变白
5. 点「应用背单词字号」→ 桌面全局字号应变大；点「撤销上一次调整」应变回去
6. 下拉通知栏 → 编辑 → 添加「字号」磁贴 → **单击**看是否循环切换且 label 更新；**长按**看是否弹出无极调节面板（滑块应该是粗圆角条，松手 0.2 秒生效）；面板里拖到别处 → 关闭再打开，位置应该记住了

---

## 七、下一轮可以做的（按性价比排序）

1. **真机反馈驱动修复** —— 你在 HyperOS 上跑一遍，把异常截图发我，这是当前最高价值的输入
2. **悬浮窗 Compose 化** —— 目前悬浮窗是自绘 View（刻意为规避 Service 挂 ComposeView 的生命周期风险）。若要完全统一，需要补 `ViewTreeLifecycleOwner` / `SavedStateRegistryOwner`
3. **备份/恢复预设** —— 导出设置到剪贴板或文件
4. **瓷贴长按面板内直接切换预设** —— 现在要关掉面板再点磁贴
5. **升级 Miuix 版本** —— 0.2.9 是能兼容 compileSdk 34 的最后一档；若以后愿意升到 compileSdk 36+，可以用新版拿到更多组件
