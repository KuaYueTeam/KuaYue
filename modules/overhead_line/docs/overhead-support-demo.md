# 接触网架调整（A1 / A2）

A1/A2 已从独立 UI demo 接入已放置的游戏方块：Create 扳手打开 GDP 界面，编辑只改变私有预览，点击“应用”后服务端一次性提交 8 参数，持久化、世界模型和已连接线路随之更新。改动限定于 overhead_line 模块；不修改 Lattice 源码，不触碰其他 worktree。

## 1.0 源码对照

参考目录是 /Users/lingshi/coding/minecraft/Kuayue-1-0/NeoKuayue，master e9892655。已阅读 OverheadLineSupportBlock、OverheadLineSupportBlockEntity、OverheadLineSupportAdjustScreen、OverheadLineSupportAdjustMenu 和 C2SOverheadLineSupportAdjustPacket。

1.0 的 use 在手持 Create 扳手时由服务端 NetworkHooks.openScreen 打开菜单；菜单读取方块位置并限制玩家距方块中心不超过 8 格。参数保存在 BlockEntity 的 x_offset / y_offset / z_offset / rotation，NBT 读写与 notifyUpdate 同步配套。setTransformParameters 同时调用 onConnectionModification，继而 updateConnectionToPosition 刷新相邻线路的端点；确认包在服务端再次检查距离，然后提交参数。

1.0 的屏幕拖动、输入、重置会直接调用客户端 BlockEntity.setTransformParameters，取消还会恢复原值。本实现没有保留这一行为，也没有沿用旧 HangerEdit 的 token / revision 编辑会话；仅借鉴扳手入口、服务端校验、BlockEntity 存储和提交后刷新线路。

## 类型规格与 A2 取值依据

OverheadSupportType 是通用包中的唯一规格表，Screen、持久化读档和服务端校验共用；不依赖客户端类。类型同时规定 blockId、bbmodel、参数 key、上下界和步长。两个模型分别是：

- kuayue:models/block/overhead_line/overhead_line_support_a1.bbmodel
- kuayue:models/block/overhead_line/overhead_line_support_a2.bbmodel

| 参数 | A1 | A2 | 步长 |
| --- | --- | --- | --- |
| messenger_x | [-0.4, 0.3] | [-0.3, 0.2] | 0.01 |
| messenger_y | [-0.1, 0.5] | [-0.1, 0.3] | 0.01 |
| contact_x | [-0.2, 0.1] | [-0.15, 0.08] | 0.01 |
| contact_y | [-0.1, 0.1] | [-0.08, 0.08] | 0.01 |
| offset_x | [-1, 1] | [-1, 1] | 0.01 |
| offset_y | [-1, 1] | [-1, 1] | 0.01 |
| offset_z | [-1, 1] | [-1, 1] | 0.01 |
| rotation_y | [-180, 180] | [-180, 180] | 0.5° |

A1 保持用户已微调的区间。A2 是可以后续继续调整的保守初始范围，并非声称每个组合都是所有关节的精确可达区域：其默认 goal1 为 (-1.65625, 0.940625, 0)，与 A1 相同；goal3 为 (-1.7375, 0.075, 0)，A1 为 (-1.275, 0.05, 0)，A2 的接触线点沿模型 X 额外伸出 0.4625 方块（7.4 像素），高度多 0.025 方块。较长的接触线支臂及现有关节限位是缩小连接点调整幅度的依据。

真实 A2 资产已执行默认姿态和四个连接点参数的 16 个 min/max 组合；默认 7 链全部 SATISFIED 且 diagnostics 为空，边界坐标有限，无 BACKEND_ERROR。A1/A2 的部分边界链会 STALLED / REUSED_PREVIOUS；保留模型作者的 KEEP_LAST_VALID 策略，未为扩大范围删除限位。后续修改只需调整此规格表，并重新执行边界测试。

## 调整数据、存储与旧存档

OverheadSupportAdjustment 是独立 record，依次存承力索 x/y、接触线 x/y、整体偏移 x/y/z、整体旋转 y；全部默认 0。距离单位是方块，旋转是度。构造保留网络原始 float，服务端用目标方块当前类型进行严格校验：NaN、Infinity、越界和声明类型不匹配均拒绝，不能通过客户端滑块范围绕过。

OverheadModelBlockEntity 新增 supportAdjustment，使用独立 SupportAdjustment NBT compound；旧 ModelAdjustment、HangerAdjustment、HangerCommitRevision 仍保持各自语义。缺少新 key 的旧存档按全 0 读取；错误类型、非有限值和越界读档回落全 0。D1/D2 不读取这组参数，旧数据和原有 Hanger 调整继续工作。A1/A2 使用新参数和 bbmodel，旧 A 型 root / hanger 字段仍保存在存档中，但不叠加到新姿态。

服务端 applySupportAdjustment 校验后才写字段，调用 setChanged、增加统一提交计数并发送 Block.UPDATE_CLIENTS。getUpdateTag / getUpdatePacket 使用标准方块实体同步；所有追踪该区块的客户端收到同一份最终状态。相同参数提交是幂等的，不产生多余世界更新。

## IK、世界放置与物品

OverheadSupportPose 抽出预览和世界共用的纯计算。geometry 用 KsgBbModelLoader.loadGeometry 读取随模组打包的资产，不解码纹理、不访问客户端 atlas、不申请 GPU；ModelInstance.forSimulation 负责服务端锚点求解。模型只缓存 A1/A2 两份，局部锚点缓存有 256 项上限，计算实例用完即关闭。

加载器把 Blockbench 像素和 IK 长度统一除以 16，运行时直接使用方块单位。所有 7 条内嵌链先启用，恢复同一个默认已满足姿态以替换历史 KEEP_LAST_VALID 状态，再给 goal1 施加模型 +X/+Y 偏移并求解。goal3 位于受上游 IK 驱动的 h_arm2 子树，随后将接触线的模型轴偏移转换到当前 goal3 局部框架，再求解一次。由于 2.0 的 A1/A2 现在与世界渲染共用 1.3 根缩放，滑块值仍按原值直接作用到模型本地骨骼（本地 goal 位移等于滑块值），世界内锚点与框位移自然呈现 1.3 倍；角度、类型上下界和保存语义不变。

实机发现自动渲染 tick 持续迭代 IK 会让 goal3 偏离服务端的一次性计算。因此求解完成后 freeze 将 evaluated local corrections 深拷贝为骨骼的本地姿态，再关闭持续求解；后续渲染只采样固定结果。每次新参数或资源实例变化都会重新启用 7 链、从统一默认状态求解并固定。预览和物品同样使用这一处理，保证历史操作顺序和渲染帧数不改变应用后的锚点。

模型局部 +X 为前、+Z 为右、+Y 为上。无目标的开发 demo 使用 SOUTH 朝向，0° 朝 +Z；有目标的 UI 使用 Open 数据中的实际方块朝向。EAST / SOUTH / WEST / NORTH 的 stateYaw 分别为 0 / 90 / 180 / 270。世界与预览共用的根矩阵为 T(0.5 + offsetX, offsetY, 0.5 + offsetZ) * Ry(-stateYaw + rotationY) * T(pivot) * S(1.3) * T(-pivot)，其中共享常量 `OverheadSupportPose.MODEL_SCALE = 1.3f`，支点 pivot 取 Blockbench 根组 `group` 的 origin [7,0,0] px = (0.4375,0,0)（世界缩放不移动底座落脚点）。外部方块位移、朝向和旋转位于缩放之外，偏移不被 1.3 放大（世界内任意点平移差值保持 1:1 方块）。预览直接复用该矩阵，只在左侧减去方块中心 (0.5,0,0.5)，因此整体 X/Y/Z 偏移与应用后的世界模型完全一致；模型和两个 goal 框使用同一个根矩阵并随其自然放大，目标框 `GOAL_SIZE` 常量仍为 0.15 但未另做 1.3 大小补偿，预览初始 framing 也保持原公式。整体偏移沿方块/世界 XYZ，不再使用旧模型偏移轴重排。世界位置的整数部分在最后用 double 相加，不进入 float 矩阵。

UI 初始相机 yaw 在原值上增加 `(stateYaw - 90)` 度，抵消目标朝向导致的初始模型外观变化；重置视角恢复该目标专属初值。此前预览固定 SOUTH 朝向而忽略目标 state，使 EAST 方块的 X 位移在模型基底中变成 −Z、Z 位移变成 +X；此问题已由预览/世界根矩阵回归测试重现并修复，服务端参数与世界放置逻辑保持原语义。详细诊断见 `support-preview-offset-fix.md`。

data-driven 注册中仅 A1/A2 的 model 与 item_model 改为对应 bbmodel，model_yaw 改为 0，model_offset 改为 [0,0,0]；D 型和其他模型不变。OverheadModelRenderer 保留 McModelHandle、vanilla schedule、每实体/每层缓存、资源重载释放和 floating origin；变更时重算固定姿态并设置相同放置矩阵（含共享 1.3 缩放）。物品渲染新增 bbmodel 路径，使用原生 MCBackend 渲染固定默认 IK 姿态，并在 pose/freeze 后把同一 `OverheadSupportPose.modelScale()` 支点矩阵设为骨骼根变换（Owner 放宽后此项不强制，保留共享支点缩放），沿用 item JSON 已提供的 display 矩阵，避免二次旋转或改变物品锚点；旧 OBJ 物品仍走原路径。资源重载释放两种 A 型物品句柄并在下次绘制重新挂载。

A1/A2 的选择框使用 bbmodel 顶点包络加 0.15 方块余量，再施加共享放置矩阵（含 1.3 支点缩放及已保存整体偏移/旋转）；包络随模型放大约 1.3 倍，外扩仍为 0.15。这是保守包络，不是逐骨骼网格碰撞。原有物理碰撞策略保留。未验证所有 display context 的视觉居中或形变后的精细选择框。

OverheadSupportIkMountMixin 保留原来的首次挂载兼容处理，A2 实际加载、绑定和 7 链求解均已通过；不修改已绑定的 IK 目标依赖或 sibling Lattice。

## 线路锚点与提交刷新

ModelledOverheadSupportBlock 的 resolveBoneAnchor(BlockGetter, ...) 读取当前 BlockEntity.supportAdjustment；新增 resolveEditedAnchor(..., OverheadSupportAdjustment) 用于提交前解析拟应用姿态。无 BlockEntity 时读取默认 0。OverheadLineAnchors.resolve 接受 BlockGetter，安装、拆除校验、已安装线路 tick 和服务端检查共用此路径。

| 保存的骨名 | 新模型目标 |
| --- | --- |
| overheadlinewirepoint | goal1（承力索） |
| contactwirepoint | goal3（接触线） |
| electronicwire / electronicwire1 | goal3（接触线别名） |

局部点取实际求解后的骨骼 origin，不取旧静态 geo anchors，也不直接把输入增量加在世界坐标上；随后仅施加一次同世界模型的根矩阵和方块位置。旧 geo 模型继续使用 OverheadModelBoneOrigins + HangerRig，原 anchors 资源保持可读。

线路存档仍以 dimension、blockPos、bone / contactBone 保存端点身份，安装长度和吊弦信息不重写（旧线路已存档的 rest length 不会因本次 1.3 缩放自动重算，这是既有行为），也不改变退款、容量或线路删除规则。Apply 前服务端检查已有线路的主/接触点仍可解析且不重合。最终 BlockEntity 更新通过原 onHangerCommit 监听通知 OverheadLineRenderEvents；涉及该位置的缓存 span 被删除，下一次 tick 从新锚点和原安装数据重建 WireSpanSimulation。已安装线路每 tick 也使用相同锚点解析。实机已检查提交前后 wire cache 实例确实被替换。

## 交互、协议和 UI 语义

Create 6.0.10 的 WrenchItem.useOn 将非潜行扳手交给 onWrenched，A1/A2 在此打开新界面；潜行仍走 NormalOverheadSupportBlock.onSneakWrenched，不覆盖原拆线/拆支架流程。A1/A2 空手不再打开旧 HangerEdit，其他物品交互继续 PASS；D1/D2 空手编辑路径保留。

Open 和 Apply 都检查玩家存活、非旁观、mayBuild、距方块中心不超过 8 格、区块已加载、mayInteract、持有 Create 扳手，以及目标实际 registry ID / 类型确为 A1/A2。Apply 额外校验维度、当前 BlockState（含朝向）与打开时一致，以及类型参数范围；方块被替换或转向时拒绝，不覆盖新状态。并发同类型编辑采用最后合法提交生效，无实时编辑会话和服务器草稿。

| 包 | 内容与时机 |
| --- | --- |
| S2C Open | 位置、维度、类型、当前 8 参数和 BlockState，仅打开时发送 |
| C2S Apply | 位置、维度、类型、拟提交 8 参数、打开时 BlockState、用于关联回复的 UUID，仅点击应用发送 |
| S2C Result | UUID、accepted、拒绝原因 key；成功关闭，失败保留草稿并显示原因 |

UUID 只关联一次性请求与回复，不是 token 或 revision。滑块、输入、重置、视角变化不发增量包，也不改客户端世界方块。Apply 在途禁止重复发送并禁用应用/取消；Escape 同样等待结果，避免把已发送的提交误表示为取消。成功由标准 BlockEntity 同步刷新所有客户端，失败不改世界。

偏好按 A1/A2 分开存于客户端内存，保存当前为偏好和应用偏好均只影响预览，不跨客户端重启持久化。取消（尚未提交时）关闭并丢弃草稿；重新打开读取服务器已保存参数。Enter 提交输入、每行重置、GDP 双栏、相机和 i18n 仍沿用已微调 UI。开发命令 /kuayue_overhead_support_demo 保留无世界目标的 A1 预览，其“应用”仅保存 demo 设置；实际游戏功能从扳手打开目标方块。

## 验证与边界（2026-12-18）

| 验证 | 结果 |
| --- | --- |
| :modules:overhead_line:compileJava | 成功，实际 Create 6.0.10 / LDLib2 2.2.1 |
| :modules:overhead_line:test | 功能接入时全量 52 个测试通过；本次坐标修复的 6 个预览与 6 个调整/世界锚点测试通过，包含 192 组朝向/旋转/正负偏移回归 |
| 规格与 NBT | A1 保持区间，A2 独立区间，逐参数拒绝 NaN / Infinity / 上下界越界 / 类型不匹配，NBT 往返、缺省 0、错误类型与非法回落 |
| 真模型 IK | A1/A2 默认 7 链 SATISFIED / diagnostics 空；两型连接点 16 个边界组合有限，无 BACKEND_ERROR；复用与新实例的 goal3 差小于 0.0002 方块 |
| 1.3 共享缩放 | 根矩阵、预览、锚点、选取框和物品共用 `MODEL_SCALE=1.3` 与根组支点；滑块本地目标位移等于滑块值，世界位移自然 1.3 倍；外部 offset 1:1 不被放大；bounds 外廓 1.3 倍且底座支点不漂移；目标框随根矩阵自然放大未做大小补偿 |
| 变换与锚点 | 4 个放置朝向、组合平移/37° 旋转、模型/方块/OverheadLineAnchors 别名桥接、3000 万坐标 float/double 分离；固定姿态经过 40 次 update/sample 后保持一致 |
| 真实客户端临时 probe | 复制既有测试世界，放置 A1/A2 并安装实际承力索/接触线线路；经真实 Wrench useItemOn 打开，编辑后服务端/客户端 BE 均保持 0，经 GDP 应用按钮事件发送一次，二次调用被在途保护拦截，成功同步/关闭、NBT 保存、线路重建、重开恢复、取消不改世界 |
| 实机渲染对应点 | 读取真实世界 McModelHandle 的 goal1 / goal3，与线路解析得到的世界点比较，两型均小于 0.0003 方块；实际默认 bbmodel 物品渲染调用无崩溃 |
| 实机拒绝 | A1 类型不匹配请求、A2 NaN 请求经 C2S / S2C Result 拒绝，界面显示原因且保持打开，世界参数不变 |
| 临时内容清理 | probe 源码、生成 class、复制的测试世界已删除；清理后再次 compileJava 和全量 test 成功 |
| 无 probe 最终启动 | runClient 启动成功，出现 Sound engine started，无 ERROR / FATAL；随后主动 Ctrl-C 退出（130），本次 wrapper / 单次 daemon / 客户端进程均已退出 |

最终全量测试日志在 /tmp/overhead-support-final-tests.log；完整实机 probe 成功日志在 /tmp/overhead-support-apply-probe-complete.log；无 probe 启动日志在 /tmp/overhead-support-final-client.log。日志、截图、临时 probe 和测试世界均不提交。

世界加载时出现 3 条既有配方 ERROR：A2、D1、D2 的配方引用未注册的 kuayue:insulator；本次未改这些配方，调整和线路 probe 均完成。有一次额外启动在 NeoForge earlydisplay 的 UnionFileSystem 初始化中失败，重试后完整验证通过。这与无 probe 主界面启动的检查分别记录，不将“主界面无 ERROR”扩展为“进入世界无 ERROR”。

权限/距离/区块/维度拒绝分支已静态核对，但未逐一进行实机恶意包验证；没有启动独立 dedicated server。GPU-free 求解与服务端实际集成服务器路径已验证。未穷举连续区间内所有关节姿态、所有物品视角、资源包替换几何或运行中的完整资源热重载；常规重载释放和重新挂载路径保留。极端关节组合可能保留默认合法关节姿态，不承诺效应器零残差。

## 修改文件

以下路径均相对 modules/overhead_line/，所有改动通过本地提交交付，不 push、不建 PR。

| 文件 | 作用 |
| --- | --- |
| src/main/java/cn/kycraft/kuayue/overhead_line/block/support/OverheadSupportType.java | 共用类型、模型和 8 参数规格 |
| src/main/java/cn/kycraft/kuayue/overhead_line/block/support/OverheadSupportAdjustment.java | 新调整 record、严格范围与 NBT |
| src/main/java/cn/kycraft/kuayue/overhead_line/block/support/OverheadSupportPose.java | 无 GPU IK、固定姿态、放置、锚点和包络 |
| src/main/java/cn/kycraft/kuayue/overhead_line/block/support/OverheadModelBlockEntity.java | 新字段、存储、最终世界同步与提交监听 |
| src/main/java/cn/kycraft/kuayue/overhead_line/block/support/variants/ModelledOverheadSupportBlock.java | 扳手入口、类型分流、锚点和选择框 |
| src/main/java/cn/kycraft/kuayue/overhead_line/network/OverheadSupportEditNetwork.java | Open / Apply / Result 独立协议 |
| src/main/java/cn/kycraft/kuayue/overhead_line/network/OverheadSupportEditService.java | 服务端权限、类型、状态、区间与已有线路校验 |
| src/main/java/cn/kycraft/kuayue/overhead_line/network/HangerEditService.java | 旧入口排除 A1/A2，保留 D1/D2 |
| src/main/java/cn/kycraft/kuayue/overhead_line/client/HangerEditClientBootstrap.java | 客户端新协议处理与原提交监听 |
| src/main/java/cn/kycraft/kuayue/overhead_line/client/OverheadSupportDemoScreen.java | 目标初值、类型区间、偏好、应用与在途/拒绝状态 |
| src/main/java/cn/kycraft/kuayue/overhead_line/client/OverheadSupportPreviewSource.java | A1/A2 资产、共用 IK、固定预览 |
| src/main/java/cn/kycraft/kuayue/overhead_line/client/OverheadModelRenderer.java | 世界 bbmodel / 已保存姿态 / floating origin |
| src/main/java/cn/kycraft/kuayue/overhead_line/client/OverheadModelItemRenderer.java | 默认 bbmodel 物品及重载释放 |
| src/main/java/cn/kycraft/kuayue/overhead_line/wire/OverheadLineAnchors.java | BlockGetter 通用解析桥接 |
| resources/overhead_line/data/kuayue/lattice_content/overhead_line.json | A1/A2 model、item_model 和放置配置 |
| resources/overhead_line/lang/zh_cn.json、en_us.json | 类型模型标题、应用/在途/拒绝文本 |
| src/test/java/cn/kycraft/kuayue/overhead_line/block/support/OverheadSupportAdjustmentTest.java | 6 个规格、存储、模型、边界和锚点测试 |
| src/test/java/cn/kycraft/kuayue/overhead_line/client/OverheadSupportPreviewTest.java | 2 个既有预览测试改读共用类型模型 |
| docs/overhead-support-demo.md | 在原文档记录本次实现和验证边界 |
