<div style="text-align: center; padding-top:30px;padding-bottom: 0;">
<img alt="logo.png" src="assets/mod_logo.png" style="width: 300px"/>
</div>

<div style="text-align: center;">

[![MIT License](https://img.shields.io/badge/License-MIT-blue)](./LICENSE)
[![Resources License](https://img.shields.io/badge/Resources%20License-CC%20BY--SA%204.0-lightgrey)](./LICENSE-RESOURCES)
![Minecraft Version](https://img.shields.io/badge/Minecraft%20版本-1.21.1-success)
![Mod Loader NeoForge](https://img.shields.io/badge/Loader-NeoForge-red)
![Create](https://img.shields.io/badge/Create-6.0.x-orange)

[![GitHub Issues](https://img.shields.io/github/issues/KuaYueTeam/KuaYue?label=Issues)](https://github.com/KuaYueTeam/KuaYue/issues)
[![KuaYue CI](https://img.shields.io/github/actions/workflow/status/KuaYueTeam/KuaYue/ci.yml?label=KuaYue%20CI&logo=githubactions)](https://github.com/KuaYueTeam/KuaYue/actions)
[![Website](https://img.shields.io/badge/官网-www.kycraft.cn-blue)](https://www.kycraft.cn/)
[![Maven](https://img.shields.io/badge/制品库-maven.kycraft.cn-blue)](https://maven.kycraft.cn/)

<hr/>

</div>

[English](README.en.md) | [简体中文](README.md)

## 介绍

跨越 2.0（KuaYue）是一个基于 Minecraft 1.21.1、NeoForge 与机械动力（Create 6.0）的中国铁路风格模组，前身为跨越 1.0（NeoKuaYue）。

作为机械动力的铁路扩展，跨越为机械动力的列车系统添加了中国铁路正在使用或已被淘汰的机车、客车、货车、转向架、接触网与站车设施等内容，并在数据驱动的车包系统之上提供信号、联锁、驾驶、调度、科技树、标识、列车连接、补给与 UI 等扩展功能。

2.0 使用全新的车包（pack）系统：车包与车辆部件以数据驱动方式组织和加载，既包含内置预设包，也支持外部安装的车包。

## 相关链接

- [KuaYue 官网](https://www.kycraft.cn/)
- [Lattice 文档](https://lib.kycraft.cn/)（2.0 使用的渲染、建模、数据驱动与 Create 集成基础库）
- [制品与 nightly 仓库](https://maven.kycraft.cn/)
- [构建与分发说明](docs/distribution.md)
- [车包指南](doc/packs/v1/GUIDE.md) · [车包制作](doc/packs/v1/AUTHORING.md)
- [贡献指南](CONTRIBUTING.md)

## 运行环境

| 组件 | 版本 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.181+（开发基线 21.1.268） |
| 机械动力 Create | 6.0.10+（开发基线 6.0.10-280） |
| Lattice | 1.0.0+ |
| LDLib2 | 2.2.19+ |
| Ponder / Flywheel / Registrate | 1.0.82 / 1.0.6 / MC1.21-1.3.0+67 |
| Java | 21 |

以上版本以 `gradle.properties` 与发布元数据为准；安装 2.0 时需要同时安装对应的 Lattice、Create、LDLib2 等依赖模组。

## 下载与构建

- **nightly 版本**：由 GitHub Actions 定时构建并发布到 [maven.kycraft.cn/maven/nightly/](https://maven.kycraft.cn/maven/nightly/)，同时包含 KuaYue 与配套的 Lattice 制品。
- **版本发布**：stable、alpha、beta、rc 版本使用 Git tag 标记，并按发布通道发布到 [制品库](https://maven.kycraft.cn/)（`releases` / `snapshots`）。2.0 仍在持续开发中，具体可用版本以制品库和 GitHub Actions 为准。
- **从源码构建**：

```bash
# 构建可安装的发行 JAR（输出在 distribution/build/libs/kuayue-<版本>.jar）
./gradlew :distribution:assemble

# 启动开发客户端
./gradlew :distribution:runClient
```

完整构建、测试与发布说明见 [构建与分发说明](docs/distribution.md)。

## 进度

2.0 正在持续开发中。当前仓库包含 `core`、`train-parts`、`signal`、`interlocking`、`driving`、`scheduling`、`tech-tree`、`signage`、`coupling`、`provisions`、`ui`、`update` 等模块，以及数据驱动的车包系统；具体进度以仓库代码和 GitHub Issues 为准。

## 开发组

KuaYueTeam 及所有贡献者。

## 特别鸣谢

感谢所有为跨越做出贡献的人，以及 Lattice、Create（机械动力）、LDLib2、Ponder、Flywheel 等上游项目与社区。

![Contributors](https://contrib.rocks/image?repo=KuaYueTeam/KuaYue)

## 许可证

本项目的代码使用 MIT 许可证，详见 [LICENSE](./LICENSE)。

本项目的美术资产和配方文件以 CC BY-SA 4.0 协议进行许可，详见 [LICENSE-RESOURCES](./LICENSE-RESOURCES)。使用本模组制作视频等内容时，请在较为显著的位置（如视频本体、简介、评论区；独立游戏、软件请放置于开源授权部分及 README 底部等）标注本模组，推荐引用 GitHub 链接。

[Creative Commons Attribution-ShareAlike 4.0 International License][cc-by-sa].

[![CC BY-SA 4.0](https://licensebuttons.net/l/by-sa/4.0/88x31.png)](./LICENSE-RESOURCES)

[cc-by-sa]: https://creativecommons.org/licenses/by-sa/4.0/
