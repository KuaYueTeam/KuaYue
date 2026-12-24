# 构建与分发

正式模组由 `distribution` 项目装配。`core`、`signal`、`interlocking`、`driving`、`train-parts`、`scheduling`、`ui`、`tech-tree`、`signage`、`coupling`、`update` 和 `provisions` 是库项目，使用同一模组身份。

`distribution/build.gradle` 显式声明发行组成，负责 NeoForge 入口、启动顺序、开发运行、模组元数据、资源合并及发布。`contentTesting` 和 GameTest 夹具仅加入相应开发运行。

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
```

发行 JAR 位于 `distribution/build/libs/`，名称为 `kuayue-<版本>.jar`。库项目的普通 JAR 用于模块依赖，安装游戏时使用 distribution 产物。Maven 的正式模组 publication 位于 `distribution`。`modules:build` 保留上游的聚合任务入口，委托 `distribution` 装配和发布。

发行包包含 KuaYue 使用的 Micronaut 与 Lattice inject 运行时。Lattice 模组已重定位自己的注入框架，KuaYue 的这部分依赖继续随本模组打包。其他 Lattice 游戏模块、Create 和 LDLib 均由外部模组提供。

## 发布与 CI

`gradle/publication-channel.gradle` 按 Lattice 的仓库映射发布：`nightly` 对应 `https://maven.kycraft.cn/maven/nightly/`，`alpha`/`beta`/`rc` 对应 `.../maven/snapshots/`，`internal` 对应 `.../maven/internal/`，`release` 对应 `.../maven/releases/`。旧属性名 `kuayueMavenSnapshotUrl` / `kuayueMavenReleaseUrl` 会被明确拒绝。发行版本由 `kuayueChannel`、`mod_version` 和 `kuayueSourceSha` 的 12 位前缀生成；nightly POM 记录完整 `kuayue.sourceSha`、`kuayue.buildId` 与可选的 `kuayue.lattice.sourceSha`（由 `-PkuayueLatticeSourceSha=<40 位 SHA>` 提供，缺失不写）。

`./gradlew :distribution:writeNightlyPlan -PkuayueNightlyPlanFile=<path>` 输出机器可读的 nightly 计划 JSON（`groupId`、`artifactId`、`version`、`repository`、`kuayueSha`、`latticeSha` 与可选 `latticeVersion`），供 CI 暂存、校验与发布脚本使用。构建出的归档固定文件顺序并去除文件时间戳，以支持可复现归档核对。

GitHub Actions 由三部分组成：`KuaYue CI` 在 push 和 PR 上使用 `.github/ci/lattice.lock.json` 固定的 Lattice 源码提交验证并给出 `KuaYue CI Required` 门禁；`build nightly for KuaYue` 定时解析 `LatticeTeam/Lattice` 默认分支 HEAD，验证后在本地 Maven 暂存并由受信任 job 发布到 nightly 仓；`reuse-*.yml` 和 `.github/ci/` 脚本承载共享输入锁定、验证与发布校验。迁移期保留 `.github/workflows/build.yml`。

`KUAYUE_RUN_DIR` 可指定普通开发运行的游戏目录。启用 `kuayueCircuitGameTests` 时，GameTest 使用 `distribution/build/circuit-game-test`，测试依赖和夹具不会进入发行 JAR。

## 检查范围

`checkFeatureBoundaries` 读取编译后的 class 常量池，检查模块之间的禁止依赖。业务模块分别声明游戏 API、外部依赖和项目依赖。

`checkDistribution` 检查实际发布的 JAR，覆盖重复条目、全部发行模块的类、Micronaut 元数据、Mixin 配置及其实现、外部模组误打包、测试夹具泄漏和库项目误声明独立模组。两个任务均接入根项目 `check`。

`validatePublishArtifact` 校验发行版本、依赖声明和必要运行时类。`publishedJarCheck` 使用发行 JAR 和必需外部模组执行服务端初始化，并检查日志中的完成判据。生产包没有 GameTest，NeoForge 完成初始化后会报告 `No test functions were given!`。设备的真实世界验收使用上述 `kuayueCircuitGameTests` 命令。

`integrationTest` 启动客户端，执行预设包形状验收并自动退出。在无显示器的 Linux 环境中可使用 `xvfb-run -a`。

重复资源集中在装配时处理。相同资源直接复用，JSON 对象递归合并，数组去重，互相冲突的值使构建失败。

## 文档与世界数据

新联锁工程、模板、测绘文档、LKJ 工程和编译定义均校验格式版本。工程持久化使用显式 DTO，撤销使用独立的内存快照。世界设备保存编译定义及运行状态，恢复执行时无需重建可编辑工程。

本轮没有提供旧实验格式迁移或生产兼容读取。原有历史样例保持原样，回归测试通过仅存在于 test fixtures 的读取器复用历史场景。

物理列车的采集板链路和专项验收命令见 [物理列车采集板对接](physical-collectors.md)。
