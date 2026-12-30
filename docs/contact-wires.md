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

接触网在同一挂点有两跨时可接续相同类型的导线。双腕臂的左右挂点独立。服务端可使用 `ContactLines.conductor(LineNetwork.get(level), wireRef)` 获取受电弓选中的导线。供电模组根据 `Line.type()` 处理相应制式，实际电源与能量传输由供电模组提供。

开发环境使用相邻的 Lattice `feat/line` 工作树。运行 `KUAYUE_CONTACT_LINE_TESTS=1 ./gradlew -PkuayueCircuitGameTests :distribution:runGameTestServer` 验证注册、架设、接触查询与拆除。
