# 构建与分发

正式模组由 `distribution` 项目装配。`core`、`signal`、`interlocking`、`driving`、`train-parts`、`scheduling`、`ui` 和 `provisions` 是库项目，使用同一模组身份。

`distribution/build.gradle` 显式声明发行组成，负责 NeoForge 入口、启动顺序、开发运行、模组元数据、资源合并及发布。`contentTesting` 和 GameTest 夹具仅加入相应开发运行。

## 常用命令

需要 JDK 21。相邻目录的 KasugaLibNext 通过 composite build 提供依赖。

```bash
./gradlew :distribution:assemble
./gradlew checkFeatureBoundaries :distribution:checkDistribution
./gradlew :distribution:runClient
./gradlew :distribution:runServer
KUAYUE_DEVICE_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer
```

发行 JAR 位于 `distribution/build/libs/`，名称为 `kuayue-<版本>.jar`。库项目的普通 JAR 用于模块依赖，安装游戏时使用 distribution 产物。Maven 的正式模组 publication 位于 `distribution`。

`KUAYUE_RUN_DIR` 可指定普通开发运行的游戏目录。启用 `kuayueCircuitGameTests` 时，GameTest 使用 `distribution/build/circuit-game-test`，测试依赖和夹具不会进入发行 JAR。

## 检查范围

`checkFeatureBoundaries` 读取编译后的 class 常量池，检查模块之间的禁止依赖。业务模块分别声明游戏 API、外部依赖和项目依赖。

`checkDistribution` 检查实际发布的 JAR，覆盖重复条目、全部发行模块的类、Micronaut 元数据、Mixin 配置及其实现、外部模组误打包、测试夹具泄漏和库项目误声明独立模组。两个任务均接入根项目 `check`。

重复资源集中在装配时处理。相同资源直接复用，JSON 对象递归合并，数组去重，互相冲突的值使构建失败。

## 文档与世界数据

新联锁工程、模板、测绘文档、LKJ 工程和编译定义均校验格式版本。工程持久化使用显式 DTO，撤销使用独立的内存快照。世界设备保存编译定义及运行状态，恢复执行时无需重建可编辑工程。

本轮没有提供旧实验格式迁移或生产兼容读取。原有历史样例保持原样，回归测试通过仅存在于 test fixtures 的读取器复用历史场景。
