# 字号磁贴（FontScaleTile）

一个面向 Android（尤其适配 HyperOS / MIUI）的全局字号快捷调节工具：下拉通知栏**单击切换预设**，**长按弹出无极调节悬浮窗**，搭配 Miuix（小米开源 Compose 设计体系）主界面与三态深色模式。

> 本应用通过 Root 执行 `settings put system font_scale <value>` 修改系统全局字体倍率。

## 核心功能

- **通知栏快捷磁贴**：
  - 单击在「日常 / 背单词」两个预设之间快速切换
  - 长按弹出可拖动的无极调节悬浮窗（`0.80x ~ 2.00x`，200ms 防抖 + 松手立即生效）
  - 磁贴文案支持「倍率 / 模式名」两种显示方式，自定义值统一显示为「自定义」
- **悬浮窗快捷调节面板（v1.2 优化）**：
  - `−` / `+` 精细微调按钮（步进 `0.05x`），单手操作比拖滑块更准确
  - 内置 **日常 / 背单词 / 复位 / 撤销** 四个一键按钮（支持撤销状态自动启用/置灰）
  - **三端实时同步**：通知栏快捷按钮、悬浮窗滑块与通知栏磁贴状态始终一致
  - **位置记忆 + 屏幕边界钳制**：自动记住上次位置，防止拖偏或旋转屏幕后移出可视区域
- **常驻通知栏快捷按钮**：下拉通知栏即可直接点「日常 / 背单词」
- **桌面长按快捷方式**：长按桌面图标直达预设切换
- **Miuix 设置页 + 实时预览**：主界面采用 MIUI/HyperOS 风格卡片布局，支持「跟随系统 / 浅色 / 深色」三态与预设字号实时预览
- **震动反馈**：切换成功轻震动提示（可关闭）

## v1.2 更新内容

1. **悬浮窗微调体验升级**：新增 `−` / `+`（`0.05x` 步进）微调按钮与「撤销」按钮。
2. **修复撤销点漏记**：悬浮窗和通知栏快捷按钮切换字号时也会正确记录 `undoScale`。
3. **修复磁贴副标题与自定义值矛盾**：统一复用 `describeModeOf()`，避免自定义倍率下 label 显示「自定义」而 subtitle 仍显示预设名。
4. **全链路状态同步**：通知栏按钮切换后同步刷新悬浮窗滑块和通知栏磁贴（`TileService.requestListeningState`）。
5. **悬浮窗防越界**：拖动与恢复位置时自动限制在当前屏幕可视范围内。
6. **开源签名安全优化**：移除硬编码签名密码，支持通过 `keystore.properties` / 环境变量注入签名，无私钥文件时自动回退 debug 签名。

## 权限说明

- **Root 权限**：用于读写系统全局 `Settings.System.font_scale`（`libsu`）
- **显示在其他应用上层**：用于长按磁贴时弹出悬浮调节窗
- **通知权限 / 前台服务（specialUse）**：用于显示当前字号与常驻通知快捷按钮

## 本地编译

环境要求：JDK 17、Android SDK（`compileSdk 34`）。

```bash
# 配置 Android SDK 路径（或通过 ANDROID_HOME 环境变量）
echo "sdk.dir=/path/to/Android/sdk" > local.properties

# 编译 Debug / Release
./gradlew assembleDebug assembleRelease
```

如需使用自己的签名证书打包 Release，在项目根目录创建 `keystore.properties`（已被 `.gitignore` 忽略）：

```properties
storeFile=/path/to/your.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

## 文档

- [v1.1 验收报告](docs/docs-v1.1-report.md)
- [酷安版本介绍 v1.1](docs/酷安版本介绍-v1.1.md)
- [酷安版本介绍 v1.0](docs/酷安版本介绍-v1.0.md)
