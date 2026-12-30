# 构建与分发

正式模组由 `distribution` 项目装配。`core`、`dispatch`、`radio`、`signal`、`interlocking`、`driving`、`train-parts`、`scheduling`、`ui`、`tech-tree`、`signage`、`coupling`、`update` 和 `provisions` 是库项目，使用同一模组身份。

`dispatch` 提供站场只读表示接口和 DMIS 车次跟踪、车次窗与日志。`interlocking` 从测绘生成站场拓扑并提供现场表示，`scheduling` 处理计划、车站接班、报点和无线业务。`radio` 提供站端与车载共用的 GSM-R 网络及设备。信号外观归 `signal`。

`distribution/build.gradle` 显式声明发行组成，负责 NeoForge 入口、启动顺序、开发运行、模组元数据、资源合并及发布。`contentTesting` 和 GameTest 夹具仅加入相应开发运行。

## 铁路资料和现场回归

联锁工程、组合模板、测绘图、CBI 计划和操表画面、运行图、车型库、LKJ 资料及调度中心存档都用二进制 NBT。版本键为整数 `SchemaVersion`，按各自的格式检查。组合模板文件和联锁工程文件使用压缩 NBT。操表画面和运行图发布包保留 `.cbi_screen` 与 `.ky_timetable` 专用扩展名。随模组分发的内置组合定义仍由资源加载器读取。

本轮没有旧文件转换程序。请在独立存档验证，旧存档须先备份。已有世界中的不匹配记录可能被游戏当成未加载的数据，之后保存世界会覆盖原件。CIR 和 LKJ 的不可读主机资料在设备侧保留，不参与正常业务。

在仓库根目录运行 `bash .github/ci/rail_game_tests.sh`，脚本会在独立测试世界中依次启动联锁和车载测试，检查必测项结果及清河、驾驶台场景记录。两套 CI 工作流都保留 `distribution/build/rail-game-tests/` 下的日志和逐拍记录。手动运行单组时可传入 `-PkuayueGameTestFolder=目录名`，目录位于 `distribution/build/` 下。

## 移除铁路扩展前备份世界

保留 Create 和 Lattice 时，打开已有单人世界会先检查铁路存档。缺少铁路扩展时，启动内置服务器前会显示原版备份确认界面，列出缺失的扩展命名空间和受影响的记录数。可选择备份并加载、直接加载或取消。取消会关闭世界并保留原数据。备份失败时停在确认页。

继续加载时，Lattice 会跳过缺少对应扩展的区段、轨道边上的区段记录和附加数据，继续读取其他已注册类型。独立服务器在 NeoForge 读取世界模组清单时执行相同检查，使用世界存档日志标记 `WP`，以 `WARN` 级别输出受影响的总条数和各类型 ID 的条数，随后继续启动。缺少模组清单的旧存档在实际读入铁路数据时补报。联机玩家加入时不会收到备份提示。

世界保存时会丢弃跳过的记录，自动保存也会生效。需要恢复时请装回原模组并还原移除前的世界备份。

## 常用命令

需要 JDK 21。构建自动检测相邻目录的 `Lattice` 或 `KasugaLibNext` 源码，通过 composite build 提供 Lattice 依赖。也可使用 `latticeDependencyMode=off` 和上游提供的 Maven 配置。

```bash
./gradlew :distribution:assemble
./gradlew :modules:build:check checkFeatureBoundaries
./gradlew :distribution:validatePublishArtifact :distribution:publishedJarCheck
./gradlew :distribution:integrationTest
./gradlew :distribution:runClient
./gradlew :distribution:runServer
KUAYUE_DEVICE_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer
KUAYUE_INTERLOCKING_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer
KUAYUE_CDS_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer
KUAYUE_SIGNAL_INSTALLATION_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer
KUAYUE_WHEEL_SHUNT_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer
```

发行 JAR 位于 `distribution/build/libs/`，名称为 `kuayue-<版本>.jar`。库项目的普通 JAR 用于模块依赖，安装游戏时使用 distribution 产物。Maven 的正式模组 publication 位于 `distribution`。`modules:build` 保留上游的聚合任务入口，委托 `distribution` 装配和发布。

发行包包含 KuaYue 使用的 Micronaut 与 Lattice inject 运行时。Lattice 模组已重定位自己的注入框架，KuaYue 的这部分依赖继续随本模组打包。其他 Lattice 游戏模块、Create 和 LDLib 均由外部模组提供。

## 发布与 CI

`gradle/publication-channel.gradle` 按 Lattice 的仓库映射发布：`nightly` 对应 `https://maven.kycraft.cn/maven/nightly/`，`alpha`/`beta`/`rc` 对应 `.../maven/snapshots/`，`internal` 对应 `.../maven/internal/`，`release` 对应 `.../maven/releases/`。旧属性名 `kuayueMavenSnapshotUrl` / `kuayueMavenReleaseUrl` 会被明确拒绝。发行版本由 `kuayueChannel`、`mod_version` 和 `kuayueSourceSha` 的 12 位前缀生成；nightly POM 记录完整 `kuayue.sourceSha`、`kuayue.buildId` 与可选的 `kuayue.lattice.sourceSha`（由 `-PkuayueLatticeSourceSha=<40 位 SHA>` 提供，缺失不写）。

`./gradlew :distribution:writeNightlyPlan -PkuayueNightlyPlanFile=<path>` 输出机器可读的 nightly 计划 JSON（`groupId`、`artifactId`、`version`、`repository`、`kuayueSha`、`latticeSha` 与可选 `latticeVersion`），供 CI 暂存、校验与发布脚本使用。构建出的归档固定文件顺序并去除文件时间戳，以支持可复现归档核对。

GitHub Actions 由三部分组成：`KuaYue CI` 在 push 和 PR 上使用 `.github/ci/lattice.lock.json` 固定的 Lattice 源码提交验证并给出 `KuaYue CI Required` 门禁；`build nightly for KuaYue` 定时解析 `LatticeTeam/Lattice` 默认分支 HEAD，验证后在本地 Maven 暂存并由受信任 job 发布到 nightly 仓；`reuse-*.yml` 和 `.github/ci/` 脚本承载共享输入锁定、验证与发布校验。迁移期保留 `.github/workflows/build.yml`。

`KUAYUE_RUN_DIR` 可指定普通开发运行的游戏目录。启用 `kuayueCircuitGameTests` 时，GameTest 使用 `distribution/build/circuit-game-test`，测试依赖和夹具不会进入发行 JAR。

## 检查范围

跨模块必需服务通过 `ModuleService<T>` 登记，同一接口只接受一个提供者。重复登记会保留原提供者并报告冲突，缺少实现会在启动核验或首次使用时报告接口名。客户端界面只在客户端注册。软件与软盘物品仍在 KuaYue 中使用 Lattice 的 Reg 注册。

Lattice 的铁路存档由当前服务器线程持有。单人游戏的客户端也通过同步数据查看现场。服务器停止时释放已加载的存档引用。

`checkFeatureBoundaries` 读取编译后的 class 常量池，检查模块之间的禁止依赖。业务模块分别声明游戏 API、外部依赖和项目依赖。

`checkDistribution` 检查实际发布的 JAR，覆盖重复条目、全部发行模块的类、Micronaut 元数据、Mixin 配置及其实现、外部模组误打包、测试夹具泄漏和库项目误声明独立模组。两个任务均接入根项目 `check`。

`validatePublishArtifact` 校验发行版本、依赖声明和必要运行时类。`publishedJarCheck` 使用发行 JAR 和必需外部模组执行服务端初始化，并检查日志中的完成判据。生产包没有 GameTest，NeoForge 完成初始化后会报告 `No test functions were given!`。设备的真实世界验收使用上述 `kuayueCircuitGameTests` 命令。

`integrationTest` 启动客户端，执行预设包形状验收并自动退出。在无显示器的 Linux 环境中可使用 `xvfb-run -a`。

重复资源集中在装配时处理。相同资源直接复用，JSON 对象递归合并，数组去重，互相冲突的值使构建失败。

## 文档与世界数据

新联锁工程、模板、测绘文档、LKJ 工程和编译定义均校验格式版本。工程持久化使用显式 DTO，撤销使用独立的内存快照。世界设备保存编译定义及运行状态，恢复执行时无需重建可编辑工程。

本轮没有提供旧实验格式迁移或生产兼容读取。原有历史样例保持原样，回归测试通过仅存在于 test fixtures 的读取器复用历史场景。

物理列车的采集板链路和专项验收命令见 [物理列车采集板对接](physical-collectors.md)。
