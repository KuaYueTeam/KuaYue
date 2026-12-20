# 物理列车采集板对接

Loconautics 和 Simurail 的采集板使用现有的 `ActualTrainSpeed` 读取原生纵向速度，经车厢范围的 TDS 事件总线送到所选 LKJ 主机。速度事件以米每秒表示，采集板快照和 LKJ 输入使用千米每小时，转换为速度绝对值乘以 3.6。

## 安装与数据链路

在物理车体内放置对应的采集箱并安装对应采集板，同时放置 LKJ 主机并安装主机板。设备由 `MountedCabDevices` 发现，`MonitorDeviceSystem` 建立运行时连接。采集源按车厢选择，安装采集板本身不会自动接管其他采集源。

Loconautics 通过 Create 影子列车确定车厢身份。物理状态下读取刚体线速度在车辆纵轴上的投影，逻辑或 ghost 状态下沿用原生逻辑速度的单位转换。Simurail 通过物理车体建立稳定的车厢身份，读取刚体线速度在转向架纵轴上的投影。

本次沿用已有速度输入，没有增加机车信号、运行模式或线路数据的推断。

## 本次修复

问题位于相邻 `KasugaLibNext` 仓库的 Lattice Create 适配层，KuaYue 使用 composite build 引入该库。修复对应 Lattice 源码提交 `db407866`，使用远程依赖时需要包含该修复的版本。

- Simurail 的转向架回调可能先于带世界参数的采集调用进入 `prepareControl`。原调用传入空 `Level`，采集系统直接返回，但控制屏障仍把该 tick 标记为完成，后续有效调用因同 tick 去重被跳过。修复后从转向架取得实际世界，两个 manager 分支都使用它。
- Loconautics 脱轨后仍进入驱动回调，原适配器因驾驶控制不可用而在刷新设备之前返回。修复后先刷新采集，再判断驾驶资格。脱轨车辆仍无法取得驾驶控制。

使用 JDI 方法断点记录了 `prepareControl` 的 tick、已完成 tick、世界参数和调用栈，并对 Loconautics 的 `selected` 回调记录了脱轨状态。由此确认上述执行路径。Simurail 的故障记录显示 tick 63 首次进入时 `level=null`、`preparedControlTick=62`，随后同 tick 的有效世界调用进入时 `preparedControlTick=63`，采集已被去重跳过。

## 回归验证

需要 JDK 21。在 KuaYue 目录执行以下命令。

```bash
KUAYUE_LKJ_PHYSICAL_COLLECTOR_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer
./gradlew :modules:driving:test
```

`PhysicalCollectorIntegrationGameTest` 在真实物理车体内安装板卡并选择采集源，只给原生刚体施加初始速度。测试探针在正常采集和事件分发阶段之后读取同一次采样，比较原生速度、采集板和 LKJ 输入，并检查设备采集 tick 继续推进至少五个 tick。测试不会主动调用 `prepareControl` 或直接写入采集输入。

Simurail 使用单转向架车体，Loconautics 使用原生默认车辆并使其脱轨，以验证刚体速度采集与脱轨后的刷新，同时检查驾驶控制仍不可用。这组测试覆盖速度链路，未覆盖完整线路运行、信号机显示、编组变化或客户端界面验收。
