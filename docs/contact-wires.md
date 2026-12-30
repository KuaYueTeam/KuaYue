# 注册接触线类型

在 Lattice 内容文件的 `items` 数组中使用跨越的 `contact_wire` 工厂。下面的条目来自 `modules/overhead_line/resources/overhead_line/data/kuayue/lattice_content/overhead_line.json`。

```json
{
  "id": "kuayue:fe_contact_wire",
  "type": "contact_wire",
  "properties": { "tab": "kuayue:power_grid" },
  "params": {
    "line_type": "kuayue:fe",
    "wire_dia": 0.05
  }
}
```

- `id` 是施工物品的注册名。新增物品时一并提供翻译与物品模型。
- `line_type` 是固定导线的类型标识，供用电模组识别。相同制式可以共用这个标识。原有电线安装到接触线挂点时使用 `kuayue:traction`。
- `wire_dia` 是以格为单位的显示直径。接触线沿用现有的悬挂模型和线形计算。

手持接触线依次右键两个接触线挂点。每跨占用一件物品，创造模式免耗材。每个 `kuayue:contact_span` 载体只有一个槽位，索引为 0。内部导线固定在整跨上，外观由接触网渲染器负责。调节支架时载体和导线一起移动。潜行使用扳手拆除整跨时按原有规则返还施工物品。

接触网在同一挂点有两跨时可接续相同类型的导线。双腕臂的左右挂点独立。服务端可使用 `ContactLines.conductor(LineNetwork.get(level), wireRef, contactPoint)` 获取受电弓选中的导线。供电模组根据 `Line.type()` 处理相应制式，实际电源与能量传输由供电模组提供。

## 安装分相绝缘器

在工作台上横放绝缘子、电线、绝缘子，电线正下方放铜锭，合成一只 `kuayue:phase_insulator`。在「跨越·电网」分类也能找到它。

1. 手持分相绝缘器，瞄准接触线右键。绝缘滑道沿导线占用 2 格，瞄准点两侧各需留出超过 1 格的连续导线。
2. 在中性段另一端再装一只。两只绝缘器可以在同一跨，也可以隔着多跨，中间的导线仍可通过其他路径受电。
3. 手持机械动力扳手右键绝缘器，拆回这一只并接通两侧导线。生存模式潜行扳手拆除整跨时，绝缘器随施工物品掉落。

每只绝缘器的两个接口沿载体 A 到 B 的方向分别接入一段固定导线。两端彼此电气隔离。调整挂点时绝缘器随线移动，保持原长。可用空间不足时整次调整失败。

受电弓经过滑道时保留机械接触，高度查询仍返回 `FOUND`。此处的 `conductor` 返回空，供电状态为 `DEENERGIZED`。相邻导线的状态由供电模组提供，缺少供电数据时为 `UNAVAILABLE`。一刻内扫过滑道时，接触查询记录 `INSULATOR_PASSED`，不会产生丢失接触线的事件。

## 开发验证

Lattice 线路存档格式已升到第 3 版，请用新测试世界验证。开发环境使用相邻的 Lattice `feat/line` 工作树。运行 `KUAYUE_CONTACT_LINE_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer` 验证注册、架设、接触查询与拆除。
