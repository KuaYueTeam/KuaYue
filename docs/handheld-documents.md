# 手持行车单据

在创造模式的「工具与实用物品」中搜索中文名称，或用下方的物品 ID 获取。主手持单且副手空闲时双手展开，低头能看清纸面。另一只手有物品或单据在副手时单手展示。对空使用打开查阅界面，滚轮以指针为中心缩放，按住左键平移，Esc 退出。界面显示打开时的快照。

本功能只展示物品上的内容。它不改变闭塞、信号或 LKJ 状态。没有增加生存配方、填单界面或自动签发逻辑。以下表式用于游戏，不能用作现实行车依据。

## 表式依据

- [《铁路技术管理规程》普速铁路部分，第 184–189 页](https://jacksing.top/upload/sucai/中国铁路总公司《铁路技术管理规程》（普速铁路部分）.pdf#page=189) 的附件 1 至 10。路票以原图预印的延安至延安北、编号 123456 为默认值。副页加盖「副」字戳。红色许可证连同下半部通知书，出站与跟踪调车通知书保留同一张表的上下选项。编组隔离表保留列、分组、数字及三角标记，备注与表下注释用简写。
- [《铁路技术管理规程》高速铁路部分，第 173–175 页](https://jacksing.top/upload/sucai/中国铁路总公司《铁路技术管理规程》（高速铁路部分）.pdf#page=179) 的附件 1 至 3。调度命令和登记簿沿用普速同表，CTC 登记簿单独收录。
- [中职教学材料第 143 页](https://anli.chinazy.org/upload_dir/files/2015/08/28/63704c9eaaef46ef712a986a43c14bba.pdf#page=144) 的甲种、乙种调车作业通知单。按示例省略线两端的序号展开 30 行和 20 行。乙种另有线路示意图、旅客列车到开时刻和签字栏。
- 所有文字随 Minecraft 当前字体显示。**猜测部分**包括纸张及油墨的具体色值、内边距、表内字距与行距、副戳的位置、调车单展开后的纸高和隔离表的整页比例。原图示意比例与标注的纸张尺寸不一致时以尺寸为准，纸外的规格说明不印入单据。游戏图标为另行绘制。

## 按物品填值

使用 Minecraft 1.21.1 的 `minecraft:custom_data`，字段都放在 `kuayue_document` 子对象里。填写值用字符串以保留前导零，缺省留白。登记簿和调车单的 `rows` 按顺序排列，空行写 `{}`，超出原表的行不显示。单据物品不堆叠。

```mcfunction
/give @s kuayue:route_ticket[minecraft:custom_data={kuayue_document:{record:"022",train:"K123",from:"延安",to:"延安北",number:"0051"}}]
/give @s kuayue:green_permit[minecraft:custom_data={kuayue_document:{number:"0051",train:"K123",track:"3",station:"延安",duty:"李明",year:"2026",month:"12",day:"30"}}]
/give @s kuayue:shunting_notice[minecraft:custom_data={kuayue_document:{number:"05",train:"45001",compiler:"王强",rows:[{via:"牵出线",line:"4",attach:"12",notes:"试拉"},{via:"道岔",line:"6",detach:"3"}]}}]
```

下表省略 ID 前缀 `kuayue:`。日期用 `year/month/day`，签发栏用 `station/duty`，起止时间用 `startHour/startMinute/endHour/endMinute`。斜线分隔的是独立字段。

| 名称 | ID | 可填内容 |
| --- | --- | --- |
| 路票、路票副页 | `route_ticket`、`route_ticket_copy` | 电话记录号 record，车次 train，区间 from/to，站名 station 默认随 from，编号 number |
| 绿色许可证 | `green_permit` | number、train、track、日期、签发栏 |
| 红色许可证 | `red_permit` | number、train、from/to、previousHour/previousMinute/previousTrain、receiveTrain、firstHour/firstMinute/firstTrain、secondHour/secondMinute/secondTrain、日期、签发栏 |
| 调度命令 | `dispatch_order` | 日期、hour/minute、number、recipient、dispatcher、content、签发栏 |
| 出站／跟踪调车通知书 | `shunting_authority` | number、hour/minute、locomotive、section、日期、签发栏 |
| 轻型车辆使用书 | `light_vehicle_permit` | month/day、type、from/fromKm、to/toKm、direction、起止时间、purpose、leader、number、duty、notes |
| 调度命令登记簿 | `dispatch_order_log` | 每行 date、time、number、recipient、content、repeater、receiver、dispatcher、read，共 9 行 |
| 书面通知 | `written_notice` | train、日期、签发栏 |
| 半自动闭塞发车进路通知书 | `departure_route_notice` | number、train、track、signal、passingTrain、日期、签发栏 |
| 铁路车辆编组隔离表 | `separation_chart` | 固定查阅表 |
| 调车作业通知单（甲种） | `shunting_notice` | number、train、日期、起止时间、compiler。每行 via、line、attach、detach、notes |
| 调车作业通知单（乙种） | `shunting_notice_b` | number、train、日期、起止时间、diagram（文字示意）、passenger、arrival、leader、supervisor、duty。行字段同甲种 |
| CTC 控制模式转换登记簿 | `ctc_mode_log` | 每行 number、reason、inDate、inTime、inDispatcher、inDuty、outDate、outTime、outDispatcher、outDuty、notes，共 12 行 |

## 注册任意物品

使用提供 [HandheldDocuments API](https://github.com/LatticeTeam/Lattice/pull/173) 的 Lattice 构建。开发时可将 Lattice 检出到跨越的同级目录，版本见 `.github/ci/lattice.lock.json`。

在客户端的 `FMLClientSetupEvent` 中通过 `enqueueWork` 主线程注册。每个物品注册一次，宽高必须为正，决定逻辑坐标和纸张比例。原物品的使用行为、背包模型和第三人称模型保留。若希望自己的使用动作打开查阅界面，在客户端调用 `HandheldDocuments.inspect(stack)`。未注册的物品返回 false。

```java
import cn.kycraft.lattice.content.document.HandheldDocuments;
import net.minecraft.world.item.Items;

// 放在客户端初始化方法内。示例只注册原版纸的手持效果。
event.enqueueWork(() -> HandheldDocuments.register(Items.PAPER, 400, 160, (stack, page) -> {
    page.fill(0, 0, page.width(), page.height(), 0xfffffdf5);
    page.line(20, 44, 380, 44, 2, 0xff152d63);
    page.text(stack.getHoverName().getString(), 20, 14, 360, 24, 0xff152d63);
}));
```

`HandheldDocuments.Renderer` 在手持和查阅时收到相同坐标系。左上角为原点，向右、向下为正，负 Z 朝向读者。可以通过 `DocumentCanvas` 的 `pose()`、`buffers()`、`light()` 自定义绘制。自行配对矩阵的压栈和出栈。

## 维护表格

`RailwayForm` 声明尺寸，`FormLayout` 定义填写区域，`FormArtwork` 排列表格线和固定字样。`RailwayFormRenderer` 使用 `DocumentCanvas` 绘制纸张、线条和文字。固定字与填入值均经 `Minecraft.getInstance().font` 测宽和绘制，采用当前客户端的字体资源。没有内嵌字体或带字底图。物品栏图标仍使用 16 × 16 PNG。

修改版面后运行 `./gradlew :modules:dispatch:test`，检查区域边界、重叠、栏位及表格行数。游戏内再用中文检查整页和放大后的显示。
