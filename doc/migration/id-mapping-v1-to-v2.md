# KuaYue 1.0 → 2.0 Registry ID 映射表与自动化迁移测试指南

本文档总览 KuaYue 1.0（NeoKuayue）到 KuaYue 2.0 发生变更的注册表 ID。所有条目均集中声明在 [LegacyIdMappings.java](../../modules/update/src/main/java/cn/kycraft/kuayue/update/alias/LegacyIdMappings.java)，并在启动时由 [LegacyAliasRegistrar.java](../../modules/update/src/main/java/cn/kycraft/kuayue/update/alias/LegacyAliasRegistrar.java) 通过 NeoForge 原生 `Registry#addAlias(oldId, newId)` 自动注册。

---

## 1. BlockEntityType ID 映射

| 1.0 Legacy ID | 2.0 Target ID | 所属模块 | 说明 |
|---|---|---|---|
| `kuayue:editable_panel_entity` | `kuayue:editable_panel` | `:modules:train-parts` | 可编辑水牌/标识牌宿主 BE（`TrainPanelSignageBlockEntity`） |
| `kuayue:company_train_block_entity` | `kuayue:company_panel` | `:modules:train-parts` | 伴随多方块面板 BE（`CompanyTrainBlockEntity`） |
| `kuayue:blueprint_table_entity` | `kuayue:blueprint_table` | `:modules:tech-tree` | 科技树蓝图桌 BE（`BlueprintTableBlockEntity`） |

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
- `CouplingDeviceSystem` 与 `BogeyWeightDeviceSystem` 已注册到 KasugaLibNext `TrainDeviceRegistry`；
- `UpdateHistorySavedData` 在真实 `ServerLevel` 上的读写与幂等标记。
