# KuaYue 1.0 → 2.0 Registry ID 映射表与自动化迁移测试指南

本文档总览 KuaYue 1.0（NeoKuayue）到 KuaYue 2.0 发生变更的注册表 ID。所有条目均集中声明在 [LegacyIdMappings.java](../../modules/update/src/main/java/cn/kycraft/kuayue/update/alias/LegacyIdMappings.java)，并在启动时由 [LegacyAliasRegistrar.java](../../modules/update/src/main/java/cn/kycraft/kuayue/update/alias/LegacyAliasRegistrar.java) 通过 NeoForge 原生 `Registry#addAlias(oldId, newId)` 自动注册。

---

## 1. BlockEntityType ID 映射

| 1.0 Legacy ID | 2.0 Target ID | 所属模块 | 说明 |
|---|---|---|---|
| `kuayue:editable_panel_entity` | `kuayue:editable_panel` | `:modules:train-parts` | 按面板类型恢复普通标牌实体或原有的代理模型实体 |
| `kuayue:company_train_block_entity` | `kuayue:company_panel` | `:modules:train-parts` | 伴随多方块面板 BE（`CompanyTrainBlockEntity`） |
| `kuayue:blueprint_table_entity` | `kuayue:blueprint_table` | `:modules:tech-tree` | 科技树蓝图桌 BE（`BlueprintTableBlockEntity`） |

### 面板标牌

普通可编辑面板由 `TrainPanelSignageBlockEntity` 保存标牌，代理面板由原来的 `TrainPanelProxyBlockEntity` 保存。两者都使用 `PanelSignage`。编辑只更新方块实体的 `signage_type`、`data` 和编辑版本 `signage_revision`。Create 组装的车厢通过方块实体更新标签同步这些字段。

读取旧区块时，Minecraft 忽略方块状态中已删除的 `edit_type`。已有 `signage_type` 的标牌沿用原始文档。更早的方块实体由 `update` 模块解析 `edit_type` 或可识别的数据字段。旧版曾把代理面板的实体替换为 `kuayue:editable_panel`，加载时会按照当前方块选择正确的代理实体。区块下次保存时使用该实体自己的 ID 和新字段。只有旧方块状态、没有标牌数据的面板保持空白。

升级时先备份世界，并同步更新客户端和服务端。旧版 KuaYue 引用了已移除的 Lattice `UnModeledBlockProperty` 类，需要一起更新。

## 2. Block ID 映射

| 1.0 Legacy ID | 2.0 Target ID | 所属模块 | 说明 |
|---|---|---|---|
| `kuayue:company_train_panel` | `kuayue:company_panel_block` | `:modules:train-parts` | 伴随车厢面板方块 |
| `kuayue:company_train_door` | `kuayue:company_panel_door` | `:modules:train-parts` | 伴随车厢门方块 |
| `kuayue:company_sliding_door` | `kuayue:company_panel_sliding_door` | `:modules:train-parts` | 伴随滑移门方块 |
| `kuayue:company_floor` | `kuayue:company_panel_floor` | `:modules:train-parts` | 伴随车厢地板方块 |
| `kuayue:company_carport` | `kuayue:company_panel_carport` | `:modules:train-parts` | 伴随车顶方块 |

## 3. Item ID 映射

| 1.0 Legacy ID | 2.0 Target ID | 所属模块 | 说明 |
|---|---|---|---|
| *(待补充)* | | | 如有物品 ID 变更，直接追加到 `LegacyIdMappings.ALL_MAPPINGS` |

---

## 4. 新增 ID 映射规范

1. 在 `LegacyIdMappings.ALL_MAPPINGS` 中新增一条 `IdMapping(RegistryKind, legacyId, targetId, notes)`。
2. 同步更新本文档对应表格。
3. 运行 `.\gradlew.bat :modules:update:test`，`DataMigrationAutomationTest` 会自动校验映射表无重复旧 ID、无自指、无链式/循环别名。

---

## 5. 数据迁移自动化测试

### 第一层：离线 / 磁盘级端到端自动化测试（CI 默认执行）
```powershell
.\gradlew.bat :modules:update:test
```
覆盖：
- `DataMigrationAutomationTest`：在 `@TempDir` 写入真实 GZIP 压缩的 1.0 `train_extension_store.dat` 与 `tech_tree_data.dat`，验证磁盘读取 → 升级 → 写回 2.0 格式 → `UpdateHistorySavedData` 持久化与幂等性，以及 `LegacyIdMappings` 完整性校验。
- `UpdateModuleTest`：覆盖 P0 / P1 / P3 全部数据模型升级器与损坏数据回归测试。

### 第二层：NeoForge GameTest 服务端实机自动化测试
```powershell
.\gradlew.bat :modules:build:runGameTestServer
```
`DataMigrationGameTests` 在真实 NeoForge 服务端中自动验证：
- NeoForge Registry Alias（如 `kuayue:editable_panel_entity` → `kuayue:editable_panel`、`kuayue:company_train_block_entity` → `kuayue:company_panel`）在 `BuiltInRegistries` 中正确解析到同一个注册项；
- `CouplingDeviceSystem` 与 `BogeyWeightDeviceSystem` 已注册到 Lattice `TrainDeviceRegistry`；
- `UpdateHistorySavedData` 在真实 `ServerLevel` 上的读写与幂等标记。

### 标牌与 Create 组装测试

在 KuaYue 根目录运行以下命令。车站测试会校验旧实体 ID、普通面板和代理面板的编辑、车厢存档与同步数据，以及拆解后的方块状态和标牌内容。

```sh
./gradlew :modules:train-parts:test :modules:update:test
KUAYUE_SIGNAGE_TESTS=1 ./gradlew -PkuayueCircuitGameTests -PkuayueGameTestFolder=signage-game-test :distribution:runGameTestServer
```

客户端测试会在首次加载和资源重载后检查面板模型 ID、渲染层及标牌渲染器。要同时测试 NeoContinuity，将对应 1.21.1 NeoForge 的 JAR 放入测试目录的 `mods`，在该目录的 `options.txt` 中启用 `mod/continuity:resourcepacks/default`。日志应出现 `CtmBakedModel` 和 `PANEL_MODEL_CLIENT_PASS`。

```sh
KUAYUE_SIGNAGE_TESTS=1 ./gradlew -PlatticeClientDirectory="$PWD/distribution/build/signage-client" :distribution:runClientHeadless
```
