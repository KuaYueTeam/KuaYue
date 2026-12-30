package cn.kycraft.kuayue.content.booking.client;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** A single-player railway adventure reached through the KYN BBS. */
final class KynRailwayMud {
    private enum Room {
        PLATFORM("白桦站·二站台", "雨滴从站棚边缘落下。远处，214 次的白色头灯停在进站信号外。", "timetable"),
        OFFICE("值班室", "电台指示灯还亮着。值班台旁挂着一串钥匙。", "radio, timetable, key"),
        STORE("材料间", "工具柜半开着。木架上压着一本浸过水的检修手册。", "fuse, lamp, manual"),
        TUNNEL("电缆通道", "电缆顺着潮湿的墙伸向站场。配电箱后是一段无灯的通道。", "panel, gate"),
        YARD("咽喉区", "一组旧道岔横在雨里。铭牌还看得出编号 12 和 14。", "points"),
        SIGNAL_BOX("信号楼", "联锁台照亮一张褪色的站场图。信号柄上贴着手写的交接条。", "desk, signal");

        final String name;
        final String description;
        final String objects;
        final Map<Direction, Room> exits = new EnumMap<>(Direction.class);

        Room(String name, String description, String objects) {
            this.name = name;
            this.description = description;
            this.objects = objects;
        }
    }

    private enum Direction {
        NORTH("north", "n"), SOUTH("south", "s"), EAST("east", "e"), WEST("west", "w");

        final String word;
        final String shortcut;

        Direction(String word, String shortcut) {
            this.word = word;
            this.shortcut = shortcut;
        }
    }

    private enum Item {
        KEY("key", "配电箱钥匙", Room.OFFICE),
        FUSE("fuse", "备用熔断器", Room.STORE),
        LAMP("lamp", "手提应急灯", Room.STORE);

        final String command;
        final String name;
        final Room location;

        Item(String command, String name, Room location) {
            this.command = command;
            this.name = name;
            this.location = location;
        }
    }

    static {
        connect(Room.PLATFORM, Direction.WEST, Room.STORE, Direction.EAST);
        connect(Room.PLATFORM, Direction.EAST, Room.OFFICE, Direction.WEST);
        connect(Room.PLATFORM, Direction.NORTH, Room.SIGNAL_BOX, Direction.SOUTH);
        connect(Room.STORE, Direction.NORTH, Room.TUNNEL, Direction.SOUTH);
        connect(Room.TUNNEL, Direction.NORTH, Room.YARD, Direction.SOUTH);
        connect(Room.YARD, Direction.EAST, Room.SIGNAL_BOX, Direction.WEST);
    }

    int[] snapshot() {
        int items = 0;
        for (var item : inventory) items |= 1 << item.ordinal();
        return new int[]{room.ordinal(), items, orderReceived ? 1 : 0, panelOpen ? 1 : 0,
                fuseFitted ? 1 : 0, power ? 1 : 0, point12Reverse ? 1 : 0, point14Reverse ? 1 : 0,
                arrived ? 1 : 0, reported ? 1 : 0};
    }

    static KynRailwayMud restore(int[] state) {
        if (state.length != 10 || state[0] < 0 || state[0] >= Room.values().length) return null;
        var game = new KynRailwayMud();
        game.room = Room.values()[state[0]];
        for (var item : Item.values()) if ((state[1] & (1 << item.ordinal())) != 0) game.inventory.add(item);
        game.orderReceived = state[2] != 0;
        game.panelOpen = state[3] != 0;
        game.fuseFitted = state[4] != 0;
        game.power = state[5] != 0;
        game.point12Reverse = state[6] != 0;
        game.point14Reverse = state[7] != 0;
        game.arrived = state[8] != 0;
        game.reported = state[9] != 0;
        return game;
    }

    private static void connect(Room first, Direction out, Room second, Direction back) {
        first.exits.put(out, second);
        second.exits.put(back, first);
    }

    private final EnumSet<Item> inventory = EnumSet.noneOf(Item.class);
    private Room room = Room.PLATFORM;
    private boolean orderReceived;
    private boolean panelOpen, fuseFitted, power;
    private boolean point12Reverse, point14Reverse = true;
    private boolean arrived, reported;

    void enter(Consumer<String> out) {
        out.accept("BAIHUA JUNCTION MUD v1.2 // TERMINAL 03");
        out.accept("CONNECT 9600  |  00:47  |  雷雨");
        out.accept("调度电话断了，214 次正停在站外。你是今夜的值班员。");
        out.accept("输入 help 查看命令，quit 返回 BBS。");
        look(out);
    }

    void command(String verb, String argument, Consumer<String> out, Consumer<String> art) {
        String target = argument.toLowerCase(Locale.ROOT);
        switch (verb) {
            case "help", "?" -> {
                out.accept("移动：north/south/east/west（n/s/e/w），或 go <方向>");
                out.accept("查看：look [物件]、inspect <物件>、map、inventory");
                out.accept("操作：take <物件>、use <物件>、radio <频道>、set <道岔> <位置>");
                out.accept("查看任务：status；返回论坛：quit，之后输入 mud 可续玩。");
            }
            case "look", "l" -> {
                if (target.isEmpty()) look(out);
                else inspect(target, out);
            }
            case "inspect", "read", "examine" -> inspect(target, out);
            case "map" -> {
                art.accept("[YARD]----------------[SIGNAL BOX]");
                art.accept("   |                       |");
                art.accept("[CABLE]                    |");
                art.accept("   |                       |");
                art.accept("[STORE]---------------[PLATFORM]------[OFFICE]");
                out.accept("地图上方为北。当前位置：" + room.name);
            }
            case "status" -> status(out);
            case "inventory", "i" -> out.accept(inventory.isEmpty() ? "背包是空的。"
                    : "背包：" + String.join("、", inventory.stream().map(item -> item.name + " (" + item.command + ")").toList()));
            case "go" -> move(target, out);
            case "north", "south", "east", "west", "n", "s", "e", "w" -> move(verb, out);
            case "take", "get" -> take(target, out);
            case "use" -> use(target, out);
            case "radio" -> radio(target, out);
            case "set" -> setPoints(target, out);
            default -> out.accept("? 未知命令。输入 help 查询。");
        }
    }

    private void look(Consumer<String> out) {
        out.accept("[" + room.name + "]");
        out.accept(room == Room.PLATFORM && arrived ? "214 次停稳，站台上响起车门开启的声音。" : room.description);
        out.accept("可查看：" + room.objects);
        out.accept("出口：" + String.join(" / ", room.exits.keySet().stream().map(direction -> direction.word).toList()));
    }

    private void move(String target, Consumer<String> out) {
        Room next = null;
        for (Direction direction : Direction.values()) {
            if (direction.word.equals(target) || direction.shortcut.equals(target)) next = room.exits.get(direction);
        }
        if (next == null) out.accept("那个方向没有出口。");
        else if ((room == Room.TUNNEL && next == Room.YARD || room == Room.YARD && next == Room.TUNNEL)
                && !inventory.contains(Item.LAMP)) out.accept("通道里伸手不见五指。需要带一盏灯。");
        else {
            room = next;
            look(out);
        }
    }

    private void take(String target, Consumer<String> out) {
        for (Item item : Item.values()) {
            if (item.location != room || !item.command.equals(target)) continue;
            if (item == Item.FUSE && fuseFitted) out.accept("备用熔断器已装入配电箱。");
            else if (inventory.add(item)) out.accept("已拿起：" + item.name + "。");
            else out.accept("这件物品已经在背包里。");
            return;
        }
        out.accept("这里没有可拿取的该物品。");
    }

    private boolean visible(String item) {
        for (String object : room.objects.split(", ")) if (object.equals(item)) return true;
        return false;
    }

    private void inspect(String target, Consumer<String> out) {
        if (!visible(target)) {
            out.accept("这里看不到那个物件。");
            return;
        }
        switch (target) {
            case "timetable" -> out.accept("214 次原定 00:45 到站。夜间临时进路由调度指定。");
            case "radio" -> out.accept("值班便签：应急调度频道 7（radio 7），列车停稳后用同一频道报点。");
            case "manual" -> {
                out.accept("停电处置：用钥匙打开配电箱，装入备用熔断器，再合闸。");
                out.accept("维护期间须在咽喉区现场扳动道岔。联锁台只允许在道岔对位后开放信号。");
            }
            case "panel" -> out.accept(power ? "配电箱已经合闸。" : fuseFitted ? "熔断器已装好，可用 use breaker 合闸。"
                    : panelOpen ? "熔断器位置空着。输入 use fuse 安装备用件。" : "配电箱上锁了。输入 use key 开锁。");
            case "gate" -> out.accept("北门通向咽喉区，通道没有照明。");
            case "points" -> out.accept("12 号：" + position(point12Reverse) + "；14 号：" + position(point14Reverse)
                    + "。操作格式：set 12 normal 或 set 12 reverse。");
            case "desk" -> {
                out.accept(power ? "联锁台已通电。" : "联锁台断电。");
                if (orderReceived) out.accept("调度令 017：214 次进二道。12 号反位，14 号定位。");
                else out.accept("请先在值班室取得调度令。");
            }
            case "signal" -> out.accept(arrived ? "214 次已通过进站信号机。" : "信号柄处于关闭位。用 use signal 请求开放。");
            default -> out.accept("可以用 take " + target + " 拿取它。");
        }
    }

    private static String position(boolean reverse) {
        return reverse ? "反位 (reverse)" : "定位 (normal)";
    }

    private void use(String target, Consumer<String> out) {
        if (room == Room.TUNNEL) {
            switch (target) {
                case "key" -> {
                    if (!inventory.contains(Item.KEY)) out.accept("你没有配电箱钥匙。");
                    else {
                        panelOpen = true;
                        out.accept("配电箱打开了，烧断的熔断器挂在插槽里。");
                    }
                }
                case "fuse" -> {
                    if (fuseFitted) out.accept("熔断器已更换。");
                    else if (!panelOpen || !inventory.contains(Item.FUSE)) out.accept("先打开配电箱并准备备用熔断器。");
                    else {
                        fuseFitted = true;
                        inventory.remove(Item.FUSE);
                        out.accept("熔断器已换好。输入 use breaker 合闸。");
                    }
                }
                case "breaker" -> {
                    if (!fuseFitted) out.accept("没有完好的熔断器，合闸无效。");
                    else {
                        power = true;
                        out.accept("继电器咔嗒一声，站场控制电源恢复。");
                    }
                }
                default -> out.accept("这里可操作 key、fuse 或 breaker。");
            }
        } else if (room == Room.SIGNAL_BOX && target.equals("signal")) {
            if (arrived) out.accept("214 次已经进站。回值班室向调度报点。");
            else if (!power) out.accept("联锁拒绝开放：控制电源断开。");
            else if (!orderReceived) out.accept("联锁拒绝开放：尚未收到临时进路命令。");
            else if (!point12Reverse || point14Reverse) out.accept("联锁拒绝开放：12 或 14 号道岔位置与调度令不符。");
            else {
                arrived = true;
                out.accept("进路锁闭，信号转绿。214 次通过两组道岔，在二站台停稳。");
                out.accept("广播响起：列车已到，请回值班室报点。");
            }
        } else out.accept("这个物件在此处无法使用。");
    }

    private void radio(String channel, Consumer<String> out) {
        if (room != Room.OFFICE) out.accept("电台在值班室。");
        else if (!channel.equals("7")) out.accept("只有静电杂音。看看电台旁的便签（look radio）。");
        else if (!orderReceived) {
            orderReceived = true;
            out.accept("<调度/07> 调度令 017：214 次进二道。12 号反位，14 号定位。列车停稳后报点。");
        } else if (arrived && !reported) {
            reported = true;
            out.accept("<调度/07> 收到，214 次 00:52 到达。白桦站恢复办理接车。");
            out.accept("*** SHIFT COMPLETE / 夜班信号 ***");
        } else out.accept(reported ? "<调度/07> 本次故障处置已登记。" : "<调度/07> 仍在等待 214 次到达。");
    }

    private void setPoints(String target, Consumer<String> out) {
        String[] parts = target.split("\s+");
        if (room != Room.YARD) out.accept("道岔要到咽喉区现场操作。");
        else if (!power) out.accept("停电保护未解除，道岔锁闭。");
        else if (arrived) out.accept("进路已交付，禁止再扳道岔。");
        else if (parts.length != 2 || !(parts[0].equals("12") || parts[0].equals("14"))
                || !(parts[1].equals("normal") || parts[1].equals("reverse"))) {
            out.accept("用法：set <12|14> <normal|reverse>");
        } else {
            boolean reverse = parts[1].equals("reverse");
            if (parts[0].equals("12")) point12Reverse = reverse;
            else point14Reverse = reverse;
            out.accept(parts[0] + " 号道岔已扳到" + position(reverse) + "。");
        }
    }

    private void status(Consumer<String> out) {
        out.accept("调度令：" + (orderReceived ? "017 已接收" : "待接收") + "；控制电源：" + (power ? "已恢复" : "断开")
                + "；214 次：" + (reported ? "已报点" : arrived ? "已到站，待报点" : "站外待令") + "。");
    }
}
