# 参与 KuaYue 开发

[English](CONTRIBUTING.en.md) | [简体中文](CONTRIBUTING.md)

感谢你愿意为 KuaYue（跨越）做出贡献！无论是车包内容、Java 代码、文档还是问题反馈，都欢迎参与。

本文是贡献入口。更细的技术说明请按下面的指引查阅对应文档，避免多处内容重复和过期。

## 项目概述

KuaYue（跨越）是一个基于 Minecraft 1.21.1 与 NeoForge 的中国铁路风格模组，以 Create（机械动力）的列车系统为基础，还原中国铁路历史上的经典机车、客车、货车、转向架、接触网硬横跨与站车设施等内容；代码层提供信号、联锁、驾驶、调度、科技树、标识、列车连接、补给、UI 等模块，以及数据驱动的车包系统。

- **主要依赖**：Minecraft 1.21.1、NeoForge、Create 6.0.x、LDLib2，以及 Lattice（渲染、建模、数据驱动与 Create 集成基础库）。
- **仓库结构**：`distribution` 负责发行装配（mod 元数据、资源合并与发布）；`modules/*` 是各业务与库模块；`modules/train-parts/resources/packs/` 是内置车包源；`doc/packs/v1/` 是车包规范；`docs/distribution.md` 是构建与发布说明。
- **相关链接**：[官网](https://www.kycraft.cn/) · [Lattice 文档](https://lib.kycraft.cn/) · [制品与 nightly 仓库](https://maven.kycraft.cn/)

## 社区与行为准则（Community & Code of Conduct）

本项目采用 [Contributor Covenant 2.1](https://www.contributor-covenant.org/version/2/1/code_of_conduct/) 作为社区行为准则（[中文版](https://www.contributor-covenant.org/zh-cn/version/2/1/code_of_conduct/)）。KuaYue 社区欢迎所有对铁路、Minecraft 模组开发和车包制作感兴趣的人，无论经验水平、背景、身份或参与方式如何，我们都承诺为所有参与者提供无骚扰的体验。

### 我们的准则

**鼓励的行为包括：**

- 尊重不同的观点、设计方案和实现方式，就事论事地讨论问题。
- 给出具体、可执行的反馈（复现步骤、日志、版本信息、改进建议），也耐心接受他人的反馈。
- 友善对待新手、玩家、车包作者和贡献者，帮助他人理解项目约定。
- 尊重他人的隐私与作品：引用或搬运模型、贴图、音效等资源前先确认许可并注明来源。
- 在 Issue、PR、评论与评审中使用项目提供的渠道，保持讨论聚焦。

**不可接受的行为包括：**

- 人身攻击、侮辱、贬低、歧视性言论，或针对个人/群体的骚扰。
- 未经允许的性暗示、性骚扰或不受欢迎的私人关注。
- 恶意刷屏、引战、重复提交无关内容，或故意扰乱 Issue/PR 讨论。
- 泄露他人隐私信息（真实姓名、住址、联系方式、账号凭证等）。
- 其他在合理判断下会被视为不专业或不受欢迎的行为。

### 适用范围

本准则适用于所有项目空间（GitHub Issues、Pull Requests、代码评审、Discussions 等），以及与项目相关的公开社区渠道和代表项目的公开活动；当个人在公开场合正式代表项目时同样适用。

### 举报与处理

- 如遇到违反本准则的行为，请通过 GitHub 私信联系维护者（[@LingshijunRenzy](https://github.com/LingshijunRenzy)、[@MegumiKasuga](https://github.com/MegumiKasuga)、[@TimeBather](https://github.com/TimeBather)），或在私密渠道向任一维护者说明情况；请勿在公开讨论中继续争执。所有举报都会被及时、认真地审阅和调查，维护者有义务尊重举报人的隐私与安全。
- 维护者有权删除、编辑或拒绝不符合本准则的评论、提交、代码、Issue 和其他贡献，并视违规程度采取纠正措施（包括提醒、警告、临时或永久禁止参与）。
- 维护者对本准则拥有解释与执行权；对于严重或重复违规，可能会直接限制参与权限。

### 参考

本准则基于 [Contributor Covenant 2.1](https://www.contributor-covenant.org/version/2/1/code_of_conduct/) 制定，保留并适配了其中的承诺、准则、执行职责、适用范围与处理流程；完整标准文本见上方链接。

## 贡献类型

### 1. 车包 / 模型内容

制作或修改车包通常不需要写 Java：

- 先读 [车包指南](doc/packs/v1/GUIDE.md) 和 [车包制作](doc/packs/v1/AUTHORING.md)，数据格式见 [车包 Schema 说明](doc/packs/v1/SCHEMAS.md)。
- 也可以使用仓库自带的 AI 工作流技能 `.agents/skills/kuayue-pack-authoring/SKILL.md`，它会带你完成模型分析、车包/parcel 选择、资源生成、客户端验证和 PR 提交流程。
- 内置预设包的**源码**位于 `modules/train-parts/resources/packs/`，不要直接修改 `build/`、`run/` 等目录中的生成或运行副本。
- 车包 `pack.json` 的宿主机依赖基线为 `neoforge >=21.1.219`、`create >=6.0.10`（`create 6.0.10` 自身要求 NeoForge 21.1.219）；除非有明确依据，不要随意抬高或降低。

### 2. Java / 模块代码

- 正式构建与开发运行入口是 `distribution` 项目，完整说明见 [构建与分发](docs/distribution.md)。
- `core`、`signal`、`interlocking`、`driving`、`train-parts`、`scheduling`、`ui`、`tech-tree`、`signage`、`coupling`、`update`、`provisions` 是库模块，共用同一个模组身份；不要在库模块中单独声明 mod 元数据。
- 发行组成、模块边界检查（`checkFeatureBoundaries`）、发行 JAR 检查（`checkDistribution`、`validatePublishArtifact`）都由 Gradle 任务自动执行。

### 3. 文档、翻译与问题反馈

- 文档改进请直接提 PR，说明修改原因即可。
- 问题反馈请使用仓库的 Issue 模板，并尽量提供完整的环境信息、复现步骤和日志。

## 开发环境与版本基线

### 环境要求

- **JDK 21**（Gradle 工具链会自动检查版本）。
- 使用仓库自带的 Gradle Wrapper（`./gradlew`，Windows 为 `gradlew.bat`），不要依赖本机 Gradle 版本。

### 当前基线

以下数值以仓库中的文件为权威，更新时请同步检查本文档：

| 项目 | 当前值 | 来源 |
| --- | --- | --- |
| Minecraft | `1.21.1` | `gradle.properties` 的 `minecraft_version` / `minecraft_version_range` |
| NeoForge 构建基线 | `21.1.268` | `gradle.properties` 的 `neo_version` |
| NeoForge 最低兼容范围 | `[21.1.181,)` | `gradle.properties` 的 `neo_version_range` |
| Create 构建基线 | `6.0.10-280` | `gradle.properties` 的 `create_version` |
| Create 最低兼容范围 | `[6.0.10,)` | `gradle.properties` 的 `create_version_range` |
| Lattice | `1.0.0` | `gradle.properties` 的 `latticeVersion` |
| LDLib2 构建版本 / 最低运行版本 | `2.2.52` / `2.2.19` | `gradle.properties` 的 `ldlib2_version` / `ldlib2_min_version` |
| Ponder / Flywheel / Registrate | `1.0.82` / `1.0.6` / `MC1.21-1.3.0+67` | `gradle.properties` |

说明：

- **构建基线**（`neo_version`、`create_version`、`ldlib2_version`）是本地编译和测试使用的版本；**最低兼容范围**（`neo_version_range`、`create_version_range`、`ldlib2_min_version`）是发布到 mod 元数据里的声明范围。LDLib2 的两个值分别维护，最低版本须保留实际使用的 API。
- 这些版本范围是根据 KuaYue 实际使用的 API 及加载器行为核对得出的。**不要为了让本地环境跑通或顺手升级而修改版本范围或构建基线**；确需调整时，请在 PR 中附上 API 最早出现版本或行为变化的证据。
- 车包依赖基线独立于 mod 元数据范围，见上一节。

### Lattice 依赖基线

KuaYue 依赖 Lattice 的 API 和 Gradle 插件：

- `gradle.properties` 中 `latticeDependencyMode=auto`：构建会自动在相邻目录查找 `Lattice`（优先）或 `KasugaLibNext` 源码，通过 Gradle composite build 直接参与编译。
- **本地开发推荐**：把 `LatticeTeam/Lattice` clone 到与 KuaYue 同级的 `../Lattice` 目录（或创建指向它的符号链接），即可直接使用 `./gradlew ...` 构建。
- 如果使用 Maven 产物，可传 `-PlatticeDependencyMode=off -PlatticeVersion=<版本> -PlatticeMavenUrl=<仓库地址>`；目前 `maven.kycraft.cn/maven/releases/` 尚未发布 Lattice 1.0.0，远程模式请以实际可用仓库为准。
- **CI 固定基线**：`.github/ci/lattice.lock.json` 固定了 `KuaYue CI` 使用的 Lattice 源码提交；nightly 构建则解析 `LatticeTeam/Lattice` 默认分支 HEAD。除非任务明确要求，不要修改锁文件来绕过检查。

### 不要提交的文件与内容

请保持工作区干净，不要把以下本地目录/文件提交进仓库：

```text
build/
.gradle/
run/
runs/
doc/local/
manual_test/
```

另外：

- **不要提交各种草案文档或临时文件**（例如设计草稿、个人笔记、临时 `.md`/`.txt`、调试脚本、日志、截图等）；需要长期保留的设计说明请放入对应正式文档或 PR 描述，临时内容请在提交前清理。
- **不要提交大二进制文件**（如大型模型源文件、贴图集、视频、音频、JAR、日志压缩包等）；确需新增资源时请先与维护者沟通存放位置与许可方式。

提交前请用 `git status` 和 `git diff --cached` 检查，避免使用 `git add .` 把无关文件一并暂存。

## 构建与验证

常用命令（完整说明见 [构建与分发](docs/distribution.md)）：

```bash
# 构建可安装的发行 JAR（输出在 distribution/build/libs/kuayue-<版本>.jar）
./gradlew :distribution:assemble

# 启动完整客户端 / 服务端
./gradlew :distribution:runClient
./gradlew :distribution:runServer

# 模块检查与边界检查
./gradlew :modules:build:check checkFeatureBoundaries

# 发行产物校验与已发布 JAR 启动检查
./gradlew :distribution:validatePublishArtifact :distribution:publishedJarCheck

# 客户端集成测试（无显示器 Linux 环境使用 xvfb-run -a）
./gradlew :distribution:integrationTest

# 设备真实世界验收（需要时）
KUAYUE_DEVICE_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer
```

修改车包时还建议运行：

```bash
# 校验车包（需要 --require-durable-source 时按车包 skill 说明执行）
python3 .agents/skills/kuayue-pack-authoring/scripts/validate_pack.py PACK_ROOT --require-schema --require-durable-source

# 重新生成内置预设包并运行相关测试
./gradlew :modules:train-parts:generateKuaYuePresetPacks
./gradlew :modules:train-parts:test :modules:core:test --console=plain
```

Windows 下将 `./gradlew` 换成 `gradlew.bat`、`python3` 换成 `py -3`。

### CI

- PR 和 push 会触发 `KuaYue CI`，合并前必须通过必需检查 **`KuaYue CI Required`**。
- CI 使用 `.github/ci/lattice.lock.json` 固定的 Lattice 源码提交验证；不要通过修改锁文件或绕过检查来让 PR 变绿。
- 如果本地没有条件运行完整测试矩阵，请在 PR 描述中写明实际运行了哪些命令、结果如何，以及哪些未运行。

## 代码与资源约定

- **模块边界**：遵守 `checkFeatureBoundaries` 的约束；测试、`contentTesting` 和 GameTest 夹具不得泄漏进发行 JAR。
- **代码风格**：沿用现有代码风格；新增或修改公共 API 时补充 Javadoc（说明契约、参数、返回值、单位和生命周期/线程限制）。
- **资源合并**：装配阶段会处理重复资源——相同资源复用、JSON 对象递归合并、数组去重；互相冲突的值会使构建失败，请解决冲突而不是绕过检查。
- **数据与车包格式**：schema 有版本号，修改格式时需同步更新文档、示例和内置预设包，并保持旧数据兼容或明确说明迁移方式。
- **许可证**：代码采用 MIT 许可证，资源采用 CC BY-SA 4.0（见 `LICENSE` 与 `LICENSE-RESOURCES`）。提交贡献即表示你同意按对应许可证发布；第三方模型、贴图、音效等资源必须注明来源和许可证，不得提交无授权素材。

## 分支、提交与 Pull Request

### 分支与版本规则

- **`main` 是主要开发分支**，所有日常开发和最终合入都面向 `main`。
- **新功能分支**使用 `feat/` 或 `dev/` 前缀（例如 `feat/xxx`、`dev/xxx`），从 `main` 创建；修复和文档改动可使用 `fix/xxx`、`docs/xxx`。
- **所有 stable、alpha、beta、rc 版本均使用 Git tag 标记**，不创建发布分支；具体 tag 由维护者在发布时创建。

### 提交流程

1. Fork 仓库并从 `main` 创建分支：新功能用 `feat/` 或 `dev/`，修复用 `fix/`，文档用 `docs/`。
2. 一个 PR 聚焦一件事，避免混入无关改动。
3. 提交信息使用 Conventional Commits 风格，例如：
   - `feat(packs): add ...`
   - `fix(build): ...`
   - `ci: ...`
4. 如果使用 fork，请推送到自己的 fork 并向 `KuaYueTeam/KuaYue` 的 `main` 分支发起 PR。
5. PR 描述请包含：
   - 改动内容与原因；
   - 涉及的模块/内容范围；
   - 验证证据（实际运行的命令与结果）；
   - 视觉改动请附截图或视频；
   - 是否影响车包、存档或版本依赖范围。
6. 等待 `KuaYue CI Required` 通过并由维护者 review。

## AI 辅助开发

欢迎使用 AI 工具（如 Copilot、Claude、Codex、OpenCode 等）辅助开发，但贡献者需要对最终提交的内容负责：

- 开始前请让 AI 阅读本文件和相关权威文档（`docs/distribution.md`、`doc/packs/v1/`、`.agents/skills/kuayue-pack-authoring/`），不要仅依据 README 或模型记忆操作。
- **遵守基线**：使用仓库声明的 Lattice 依赖方式（相邻 `Lattice` 源码或 `.github/ci/lattice.lock.json` 固定提交）；不要擅自升级/降级 Lattice、NeoForge、Create 版本，也不要修改 `neo_version_range`、`create_version_range` 或车包依赖基线——确需调整必须附上 API 版本证据。
- **必须验证**：AI 生成的代码和资源需要人工审阅，并实际运行对应的构建/测试/校验命令；不要提交未经验证或伪造结果的改动。
- 建议在 PR 描述中注明使用了 AI 辅助（工具和范围），方便 review。
- 车包制作请优先使用 `.agents/skills/kuayue-pack-authoring/` 的流程与校验脚本。

## 问题反馈（Issue）

- Bug 报告请使用仓库的 **Bug 报告** Issue 模板，提供 KuaYue 版本（含 nightly SHA，如有）、Lattice 版本、Minecraft / NeoForge / Create / LDLib2 / Ponder 版本、其他模组或光影、复现步骤和日志。
- 车包相关问题请注明使用的是内置预设包还是外部车包；必要时附上 `kuayue/reports/packs/startup.json` 或诊断码。
- 新功能或大改动建议先开 Issue 讨论方案，再开始实现。
- 请勿在 Issue 中粘贴访问令牌、密钥或其他隐私信息。

## 许可证

- 代码：MIT，见 [LICENSE](LICENSE)。
- 资源：CC BY-SA 4.0，见 [LICENSE-RESOURCES](LICENSE-RESOURCES)。
