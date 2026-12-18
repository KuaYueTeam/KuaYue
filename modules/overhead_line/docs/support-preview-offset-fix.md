# 接触网架预览 X/Z 偏移诊断

## 可重复信号

`OverheadSupportPreviewTest` 的 X/Z 回归测试比较预览快照实际使用的根矩阵与东向方块的世界放置矩阵，将同一个点的位移转换回各自模型基底。无需 GPU、相机或滑块事件即可复现：X 输入 0.25 的预览位移为 `(0,0,-0.25)`，应用后的位移为 `(0.25,0,0)`；Z 输入 0.25 的预览位移为 `(0.25,0,0)`，应用后的位移为 `(0,0,0.25)`。

```sh
./gradlew :modules:overhead_line:test --tests '*OverheadSupportPreviewTest.previewXOffsetMatchesAppliedEastFacingModelAxis' --tests '*OverheadSupportPreviewTest.previewZOffsetMatchesAppliedEastFacingModelAxis'
```

修复前已运行并得到 2 个失败，日志分别为 `/tmp/support-offset-red.log` 和扩展至真实 preview source 的 `/tmp/support-offset-source-red.log`。

## 排查顺序与预测

| 优先级 | 假设 | 可验证预测 |
| --- | --- | --- |
| 1 | 预览未使用目标方块朝向，固定额外旋转了 90° | 使用同一方块朝向和世界放置矩阵后，模型基底内的位移与实际应用一致 |
| 2 | 相机 yaw 把 XYZ 转换错误 | 绕过相机比较根矩阵时不应出现 X/Z 交换；当前失败信号已排除此项作为根矩阵偏差的原因 |
| 3 | 滑块或参数数组交换了 X/Z | 直接输入正确索引时不应出现交换；当前失败信号已排除此项作为根矩阵偏差的原因 |

工程背景以 overhead_line 当前的功能接入文档为准，未发现额外 GLOSSARY 或 ADR。诊断假设保留在文件中，聊天只通知已验证的证据。

## 修复

实际接入后的 `Open` 包已有目标 BlockState，但 Editor 只把类型交给预览，预览一直使用开发 demo 的 SOUTH 固定根矩阵。因此东向方块应用的世界根旋转为 0°，预览却额外旋转 −90°；平移仍使用世界 XYZ，导致相对于架体的 X/Z 方向互换。

Editor 现在把目标 state 传给 `OverheadSupportPreviewSource`，预览取 `ModelledOverheadSupportBlock.modelYaw(state)`，调用实际世界渲染使用的 `OverheadSupportPose.placement(stateYaw, adjustment)`，仅在左侧去掉 (0.5,0,0.5) 的方块中心平移。所有模型顶点和两个 goal 框共享此根矩阵。修改没有更改服务端、保存参数、世界放置/锚点算法或连接点 IK 语义。

相机初始 yaw 补偿 `(stateYaw - 90)` 度，使初始看到的架体方向保持原样；重置视角使用同一目标专属初值。无目标的独立 demo 保持原来的 SOUTH 0° / +Z 朝向。

## 验证结果

| 验证 | 结果 |
| --- | --- |
| 修复前回归 | X/Z 两个测试均失败，位移分别为 −Z / +X |
| 修复后回归 | X/Z 原测试通过；扩展 A1/A2、四个朝向、0/37/90/−135° 旋转、正负 XYZ 偏移，共 192 组通过 |
| 相机 | 四个朝向的模型初始视图基底与原 demo 相同，重置保留目标朝向 |
| 编译及测试 | compileJava 成功；预览 6 个测试与原调整/世界锚点 6 个测试共 12 个通过 |
| 真实客户端 | 使用真实注册方块 state 构造 Open 界面，A1/A2 × 四朝向共 8 例通过；每例 X 位移为 (.25,0,0)、Z 位移为 (0,0,.25)，两个 goal 位置与世界锚点计算一致，组合平移/37° 旋转与视角重置通过，250–258 帧无预览错误 |

客户端日志 `/tmp/support-offset-client.log` 有 `Sound engine started`，没有 ERROR/FATAL，runClient 正常停止并返回成功。A1 东向的原始、X 偏移、Z 偏移截图分别是本 worktree `modules/overhead_line/run/screenshots/2026-12-18_13.10.23.png`、`2026-12-18_13.10.24.png`、`2026-12-18_13.10.25.png`；A2 对应 `13.10.43`、`13.10.44`、`13.10.45` 文件。日志和截图不提交。

清理临时 probe 后的编译/测试检查也成功，日志为 `/tmp/support-offset-final-tests.log`；Gradle 复用同一份已通过的 12 个测试结果，编译输出中不存在 probe class。

实机覆盖实际 Open Screen 与真实模型渲染，没有点击“应用”向服务端发送修改请求，也没有新增世界存档；世界侧一致性由同一个放置函数及锚点计算核对。临时客户端 probe 和 DEBUG 日志代码已删除，保留确定性回归测试。
