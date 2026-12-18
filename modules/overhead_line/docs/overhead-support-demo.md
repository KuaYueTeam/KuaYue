# 接触网架调整 UI demo

新增独立的客户端 demo，使用 a1 bbmodel 的内嵌 IK 和 LDLib2 2.2.1 GDP 主题；现有 `kuayue_hanger_demo`、`HangerDemoScreen`、`HangerAdjustScreen` 保持原功能。全部改动限定于本 worktree 的 overhead_line 模块。

## 打开方式与布局

开发客户端进入世界后，在聊天框执行 `/kuayue_overhead_support_demo`。命令通过 `RegisterClientCommandsEvent` 注册，沿用 `FMLLoader.isProduction()` / `ModList.isLoaded("ldlib2")` 守卫，通过 `Minecraft.tell(OverheadSupportDemoScreen::open)` 在聊天界面关闭后打开。

界面是 `ModularUIScreen`，根 `UIElement` 每次初始化取 GUI 宽高减 8；左右面板各占根内容宽度的 50%，无面板滚动条。右侧 8 行 flex 分配可用高度，每行标签下方是滑块、手动输入框和重置图标；底部单独的偏好行放在保存/取消行上方。左面板右上角有视角重置图标。小 GUI 使用较小字号和输入框，紧凑高度下也压缩标签行高，为新增偏好行保留空间。`UI.of(root, StylesheetManager.GDP)` 把 GDP stylesheet 应用到整棵 UI，根和调整面板使用 `panel_bg`，左面板使用 `preview_bg`；2.2.1 的 Button、TextField 和 Scroller 默认也使用 GDP `Sprites`。界面已去除 IK 启用和单位提示。

全部 demo 标题、标签、按钮、提示、状态和加载/错误前缀均使用 `Component.translatable`，25 个 `gui.kuayue.overhead_support_demo.*` 键分别加入模块的 `lang/zh_cn.json` 和 `lang/en_us.json`，资源编译后位于 `assets/kuayue/lang/`。文本字号按当前语言的字体宽度和控件空间计算，按钮预算包含内边距及文字左右 margin。实机检查发现英文偏好保存文案超出按钮边界，已改用简洁的 “Save preference” 并收紧字号预算；中文文案保持“保存当前为偏好”。

预览内容区先画蓝色 `0xFF78B9EE` 到白色的竖直渐变，再合成模型；scissor 限制在该内容区。Lattice 的 `GuiModelPreview` 输出透明 FBO，使用 premultiplied alpha 合成，实机截图确认没有黑色背景，也没有染色右侧面板。

## 模型发布与 IK

资源编译器的 models category 把 `resources/overhead_line/models/...` 复制到 `assets/kuayue/models/...`。`assets/kuayue_overhead_line/models/model_proxy.json` 新增 a1、a2 两个精确 bbmodel 路径，供 Lattice 跨 namespace 扫描；文件本体保持复制后的内容。运行时模型 ID 分别为：

```text
kuayue:models/block/overhead_line/overhead_line_support_a1.bbmodel
kuayue:models/block/overhead_line/overhead_line_support_a2.bbmodel
```

`OverheadSupportPreviewSource` 使用 `LatticeModelPipelines.publishedSource(new McModelAssemblies.Reference(MODEL, null))` 借用已发布资产，再以 `UmlPreviewSource` 持有私有 `ModelInstance`。原生 `KsgBbModelLoader` 调用 `ModelComponents.apply`；`EmbeddedIkReader.readComponents` 解析 `lattice.ik.asset`、UUID 角色绑定，并由 `IkRigBinder` 绑定到当前骨架。长度单位 pixel、角度 degree 在加载时转换一次为方块、弧度。

实际依赖存在一处兼容问题：`IkRigBinder` 已接受拓扑有序的骨骼目标依赖，但首次 `Skeleton.addIkRig` 又调用旧规则的 `IkRigMerger`，抛出 `IK target dependency for chain 'h_arm2'`。本模块提供 `OverheadSupportIkMountMixin`：仅对没有既存 rig、拥有 7 条链及支持模型特征链/goal1/goal3 的骨架，使用 `Skeleton.setIkRig` 安装已经完成严格绑定的 rig；其他模型、后续合并继续原流程。没有修改 sibling Lattice 源码、模型的目标依赖关系或其他模块。模块的 `processResources` 在复制来的 core mixin 配置中追加此 mixin，core 原文件不变。

预览调用 `setIkEnabled(chain.id(), true)` 启用全部 7 条链，使用 `ModelInstance.updateImmediate()` 显式执行 tick loop → `IkModule` → `evaluatePoseTarget` → `IkRuntime.evaluate`。连接点变化立即更新私有骨架；整体变换变化只更新 placement。相机包络在第一次资源快照后固定，不随滑块变化重新 framing。

goal3 在被 IK 驱动的 h_arm2 子树内，因此先求解上游，再把模型坐标系的 x/y 偏移转换到当前 goal3 局部框架，随后再次求解；这样 goal3 既随上游姿态移动，又保留滑块的模型 +X/+Y 语义。

数值测试使用打包的真实 a1 资源而非模型替身：7 条链均产生结果；默认 h_arm 末端相对关闭 IK 的绑定姿态移动 `0.028525807` 方块。goal1 的 x/y 输入 `0.25 / 0.125` 导致实际骨骼位置分别移动 `0.25 / 0.125` 方块；单独改变 goal3 为 `0.1 / -0.1` 也检查了对应轴位移及下游末端变化。测试和实机默认姿态的 7 条链均为 `SATISFIED`，无 solver diagnostics。

## 8 个滑块与变换

所有默认值为 0，连接点和偏移默认显示两位小数，旋转默认显示一位小数；手动输入的额外精度保留并显示。控件使用实际 2.2.1 API `Scroller.Horizontal` 的量化子类，包含拖动、轨道点击和端点按钮；没有依赖新版本的 Slider。

| 标签 | 范围 | 步长 | 映射 |
| --- | --- | --- | --- |
| 承力索连接点 x | −0.4 .. +0.3 | 0.01 | goal1 模型 +X 偏移 |
| 承力索连接点 y | −0.1 .. +0.5 | 0.01 | goal1 模型 +Y 偏移 |
| 接触线连接点 x | −0.2 .. +0.1 | 0.01 | goal3 模型 +X 偏移 |
| 接触线连接点 y | −0.1 .. +0.1 | 0.01 | goal3 模型 +Y 偏移 |
| 整体偏移 x | −1 .. +1 | 0.01 | 整体预览空间平移 X |
| 整体偏移 y | −1 .. +1 | 0.01 | 整体预览空间平移 Y |
| 整体偏移 z | −1 .. +1 | 0.01 | 整体预览空间平移 Z |
| 整体旋转 y | −180 .. +180° | 0.5° | 整体绕 +Y 右手旋转 |

模型局部 +X 为前方、+Z 为右侧、+Y 为上方。旋转 0° 对应朝 +Z，因此根矩阵为 `T(offsetX, offsetY, offsetZ) * Ry(rotationY - 90°)`；正旋转使 +Z 朝向 +X。连接点偏移在整体变换之前求解，整体矩阵只作用一次，根平移使用预览空间坐标。一个滑块长度单位是一个方块，等价 16 个模型像素；模型加载器已经除以 16，运行时直接使用滑块方块值，避免再次缩放。

手动输入使用 TextField 的 STRING 模式，打字、滚轮和失焦都不提交值；Enter 或数字键盘 Enter 才解析数值，将越界输入截到距离最近的区间端点，更新滑块位置、输入框和预览。手动精度不强制量化为拖动步长。空白、未完成的负号或 NaN 不改变当前参数，并显示有效数值提示。失焦丢弃尚未按回车的文本，每行的重置图标恢复该行的滑块/输入框为 0。

## 胶水框与相机

两个框从 `SkeletonInstance.getAbsoluteTransforms()` 获取当前 goal1、goal3 的实际位置，与模型共享根矩阵和相机。每个数学 AABB 边长 `0.15` 方块，即 `2.4` 模型像素。

直接复用 Create/Catnip 的 `AABBOutline.renderBoxFaces`、`renderBoxEdges`，使用 `AllSpecialTextures.GLUE` 面纹理、原生胶水高亮绿色 `0x68C586`、`disableLineNormals` 和细线 `1/64` 方块。仅省去世界选择框的额外 `1/128` 膨胀，保证 AABB 尺寸准确。未使用世界级 `Outliner` 注册，因为它的世界相机和生命周期不属于 GUI；`SuperRenderTypeBuffer` 适配器把原生 render types 送到 `GuiModelPreview` 的 `PreviewRenderBuffers`，由其绑定预览 FBO、处理透明 alpha 并统一 flush。

鼠标按下只在左侧预览内容区接管。左键拖动更新 yaw 和 pitch，pitch 截到 −90° .. +90°；右键把 dx / 预览宽度、dy / 预览高度累加到 `panX / panY`。预览区域内滚轮指数缩放，倍率限定为 0.25 .. 8；区域外滚轮不影响预览。初始 yaw 从原来的 1 弧度增加 π，相当于旧渲染姿态绕 Y 再转 180°，没有改动整体旋转滑块的 0° 语义。默认 `panX = -0.15`，沿预览横轴向后移动 15% 面板宽度，使架体的视觉重心接近面板中心。右上角重置视角按钮恢复初始 yaw、pitch `0.55`、zoom `2.5`、`panX = -0.15` 和 `panY = 0`，不改变 8 个参数。松开、resize 和关闭都结束拖动；`removed()` 关闭 FBO 和私有模型，resize 只 detach / re-init UI，保留预览。

## 按钮语义

| 按钮 | 行为 |
| --- | --- |
| 保存当前为偏好 / Save preference | 把当前 8 值复制到独立的静态偏好，显示偏好已保存；不覆盖普通保存的设置 |
| 应用偏好 / Apply preference | 把偏好值回填滑块并刷新预览，显示已应用状态；尚未保存过时回填全 0 |
| 保存 / Save | 保存当前 8 值为本次客户端的 demo 设置，重新打开界面时恢复；不修改偏好、不关闭界面 |
| 取消 / Cancel | 放弃未保存值并关闭；已保存设置和偏好均不改变 |

偏好行按“保存当前为偏好 / 应用偏好”横排，位于“保存 / 取消”行上方，两行都等宽使用 GDP 按钮。普通设置与偏好不写世界、不发送网络包，也不跨客户端重启持久化。实机验证分别保存设置 0.1、偏好 0.2，再修改为 −0.3：应用偏好恢复 0.2，取消后重新打开恢复普通设置 0.1，证明两种保存相互独立。

## 验证

| 验证 | 结果与边界 |
| --- | --- |
| `./gradlew :modules:overhead_line:compileJava` | 成功，使用 LDLib2 2.2.1、项目实际 Create 6.0.10 依赖；Create 6.0.11 源码作为样式参考 |
| `./gradlew :modules:overhead_line:test --tests '*OverheadSupportPreviewTest'` | 2 个测试通过，真实资源包装、IK 姿态/连接点轴位移、根旋转零度与单位换算 |
| 临时实机 probe + `runClient` | 从真实 TitleScreen 打开 demo；此次对半布局截图检查通过，面板实测宽度均为 204.5；调整后累计 308 帧且 `failure=null`；首次 demo 的 a2 publication 也已验证非空 |
| 实机合成输入 | 首次 demo 已验证保存/应用偏好/取消；此次调整验证全部 8 组上下界、回车提交前后、输入框和滑块端点同步、每行重置、手动精度、非法输入、字符输入和数字键盘回车，以及滑块端点按钮 |
| 视角交互 | 实机验证预览内/外滚轮、缩放上下限、pitch ±90°、松开停止旋转、右键平移、右上角重置及新初始 yaw |
| 图标绘制 | 重置图标使用 LDLib2 `Icons.REPLAY`，在 GUI postRendering 阶段叠加，实机截图确认右上角和全部 8 行图标可见 |
| 中英文与窗口 resize | 客户端实际切换并重载 `zh_cn` / `en_us`，分别在 GUI 427×240 和实际 GLFW resize 后的 320×240 检查文字宽高、按钮行位置并截图；四种情况均无溢出，验证后恢复语言与窗口大小 |
| 默认视角与独立偏好 | 默认 panX 检查为 −0.15，中文/英文截图确认视觉重心改善；两种语言下均验证独立保存、保存偏好、应用偏好及取消后重新打开 |
| 临时代码清理 | probe 已删除，重新 compileJava 和 2 个测试通过，编译输出中没有残留 probe class |
| 无 probe 的最终启动 | `./gradlew --no-daemon :modules:overhead_line:runClient` 启动成功，日志出现 `Sound engine started`，没有 ERROR/FATAL；验证后主动 Ctrl-C 终止（退出码 130），该次 Gradle、单次 daemon、客户端三个 Java 进程均已退出 |

此次中英文验证日志为 `/tmp/overhead-support-languages-fixed.log`，清理 probe 后的编译/模型测试日志为 `/tmp/overhead-support-i18n-test-final.log`，最终无 probe 启动日志为 `/tmp/overhead-support-i18n-client-final.log`。中文截图是 `modules/overhead_line/run/screenshots/2026-12-18_11.02.33.png` 与 `2026-12-18_11.02.36.png`，英文截图是 `2026-12-18_11.02.43.png` 与 `2026-12-18_11.02.46.png`（同目录），分别对应普通与紧凑 GUI。上一轮输入/旋转验证日志为 `/tmp/overhead-support-adjust-final-probe.log`；这些运行文件和日志均不提交。

没有在真实世界聊天框中输入命令，也没有穷举所有滑块组合的 IK 可达性；模型本身的关节限位和 `KEEP_LAST_VALID` 策略仍生效，极端组合可能无法完全命中目标。命令注册/延后打开已做代码核对，当前 UI、数值输入、视角控制和渲染则经过真实客户端运行。没有验证资源热重载后的完整交互。

## 文件清单

下表路径均相对 `modules/overhead_line/`。

| 类型 | 文件 |
| --- | --- |
| 新增资源 | `resources/overhead_line/models/block/overhead_line/overhead_line_support_a1.bbmodel` |
| 新增资源 | `resources/overhead_line/models/block/overhead_line/overhead_line_support_a2.bbmodel` |
| 新增 UI | `src/main/java/cn/kycraft/kuayue/overhead_line/client/OverheadSupportDemoScreen.java` |
| 新增预览 | `src/main/java/cn/kycraft/kuayue/overhead_line/client/OverheadSupportPreviewSource.java` |
| 新增兼容修复 | `src/main/java/cn/kycraft/kuayue/mixins/overhead_line/OverheadSupportIkMountMixin.java` |
| 新增测试 | `src/test/java/cn/kycraft/kuayue/overhead_line/client/OverheadSupportPreviewTest.java` |
| 修改命令 | `src/main/java/cn/kycraft/kuayue/overhead_line/init/HangerDemoClientEvents.java` |
| 修改扫描 | `src/main/resources/assets/kuayue_overhead_line/models/model_proxy.json` |
| 修改本地化 | `resources/overhead_line/lang/zh_cn.json`、`resources/overhead_line/lang/en_us.json` |
| 修改构建 | `build.gradle` |
| 新增报告 | `docs/overhead-support-demo.md` |
