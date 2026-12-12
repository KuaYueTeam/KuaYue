---
name: kuayue-os-apps
description: 为 KuaYueOS2000 新建桌面应用，或将现有 Minecraft Screen、业务界面和站内页面迁入系统。用于程序注册、窗口生命周期、桌面和实体电脑兼容，以及应用接入后的构建和运行验证。
---

# KuaYueOS2000 应用开发与迁移

从当前分支的 `modules/ui/src/main/java/cn/kycraft/kuayue/content/booking/` 开始。应用入口在 `KuaYueOsPrograms` 和 `KuaYueOsSession`，命令与客户端初始化在 `BookingUiModule`，系统资源在 `modules/ui/src/main/resources/assets/kuayue/`。先确认当前分支包含这些文件。

## 选择接入方式

- **内置应用**由 `KuaYueOsSession.Program` 提供工厂，并加入 `BUILT_INS`。用稳定的 `ResourceLocation` 标识应用。可在 `assets/kuayue/kuayue_os/programs/<id>.json` 覆盖标题、图标、顺序和菜单目录，`entry` 必须等于内置应用 ID。标题可修改，已使用的 ID 会影响桌面快捷方式和应用设置。
- **其他模组提供的应用**在客户端初始化时调用 `KuaYueOsPrograms.register(ResourceLocation, Function<Context, Screen>)`，注册必须早于首次创建系统会话。入口使用提供方自己的命名空间，`kuayue` 为内置保留。工厂按需创建 Screen，关闭时调用 `context.close().run()`。
- **站内网页**可用 `KuaYueLocalPages.register` 注册 `kyos://` 页面。简单文本及链接使用现有页面结构。需要表单或完整业务流程时，沿用 `DesktopUtilityScreen` 中站点的绘制、点击和导航接入方式。

外部应用描述文件示例，路径为 `assets/example/kuayue_os/programs/tools.json`，假设客户端已注册 `example:tools` 工厂。

```json
{
  "entry": "example:tools",
  "title": "线路工具",
  "icon": "example:textures/gui/tools.png",
  "order": 120,
  "folder": "附件"
}
```

文件位置决定应用 ID，`entry` 决定工厂。自定义图标使用完整资源路径，按现有 `KuaYueDesktop.programIcon` 的约定准备 16×16 透明 PNG。核对开始菜单归类和桌面默认快捷方式，桌面默认项由会话布局管理。

## 迁移现有应用

1. **保留业务入口和数据。** 先找现有入口、读写位置、主窗口、对话框、返回路径和异常处理。让命令与桌面入口尽量复用同一套业务逻辑。旧存档、程序 ID 和网络数据若要变更，先确认迁移行为。
2. **接入窗口会话。** 内置窗口参考 `DesktopUtilityScreen` 与 `KuaYueOsSession.Window`，实现窗口绘制与命中判断。通过所属会话的 `showScreen`、`close`、`minimize` 切换页面或窗口。实体电脑把会话渲染到世界空间，直接调用 Minecraft 全屏切换会跳出显示器。外部应用工厂只收到公开的 `Context`，完整窗口管理需要对应的内置集成。
3. **统一布局与输入坐标。** 复用 `TrsSkin` 的渐变标题和凹凸控件，借助 `KuaYueDesktop.Viewport` 与 `WindowBounds` 处理缩放、裁剪和工作区。绘制和命中判断使用同一套窗口坐标。处理焦点、滚轮、键盘输入和关闭后的返回。最大化应使用桌面工作区，保留任务栏。
4. **按需要处理多开。** 修改前检查 `supportsMultipleWindows` 和 `openNewWindow`。新启动与聚焦已有窗口分别走 `open` 和 `focusWindow`。每个窗口拥有独立的导航、选择和草稿状态，关闭时使用该实例的窗口键。
5. **复用数据和反馈。** 虚拟磁盘使用 `KuaYueFiles` 的路径解析和读写接口。服务器共享数据由服务端验证和保存，参考 `KynNetwork` 的 payload 注册、连接能力检测和服务端玩家身份。系统提示音通过 `KuaYueOsSound` 播放，让通知遵循控制面板的声音开关。保存或发送成功的提示应在操作确认成功后触发。

## 验证接入

- Java 21 下先运行 `./gradlew :modules:ui:classes`，Windows 使用 `.gradlew.bat :modules:ui:classes`。
- 启动 `./gradlew :modules:ui:runClient`，进世界后执行 `/kuayueos2000`，从开始菜单打开应用。只检查桌面外观时，可设置 `KUAYUE_BOOKING_PREVIEW=1` 从主菜单启动预览。
- 至少检查打开、输入、关闭与返回。改到窗口生命周期或坐标时，额外验证最小化与任务栏恢复、最大化、对应的多开行为，以及用实体电脑进入后的输入与返回。改到网络或持久化时，用两个账号或重连验证实际效果。
- 交付集成版本前运行 `./gradlew :modules:build:build`。涉及打包资源时核对集成产物里的资源路径。将编译通过与游戏内验证结果分别记录。
