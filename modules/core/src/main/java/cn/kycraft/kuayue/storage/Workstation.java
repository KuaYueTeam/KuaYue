package cn.kycraft.kuayue.storage;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.util.*;
import java.util.function.*;

/** Server-side contract between the computer and independently packaged applications. */
public interface Workstation {
    enum Software {
        TRS("TRS5.0 售票"), DMKF("DMKF2000"), THINKER("跨越 IC 卡管理"), DESIGN("6502 联锁设计台"),
        TIMETABLE("列车运行图编制"), CBI("计算机联锁操表"), DMIS("DMIS 行调台"),
        STPC("车务终端"), DMIS_MAINT("DMIS 系统维护");
        public final String title;
        Software(String title) { this.title = title; }
        public String key() { return name().toLowerCase(Locale.ROOT); }
    }

    interface Terminal {
        Workstation connect(Software software);
    }

    interface Card { UUID initialize(ItemStack stack); }

    interface Reader {
        ItemStack card();
        long revision();
        boolean connected();
    }

    interface Drawings {
        byte[] scan(ItemStack source) throws IOException;
        ItemStack print(byte[] scan, ItemStack paper) throws IOException;
        boolean isDrawing(ItemStack stack);
        boolean isBlank(ItemStack stack);
    }

    /** Stable origin for receipts addressed to one desk behind a shared terminal. */
    default UUID diskId() { return null; }

    /** Server-side computer location and wired machines. No user-supplied routing information. */
    default net.minecraft.core.BlockPos position() { return null; }
    default List<ServerRacks.Rack> racks() { return List.of(); }
    /** The last choice belongs to this application. Only STPC uses it for background collection. */
    default UUID selectedRack() { return null; }
    default void selectRack(UUID id) { throw new IllegalArgumentException("未连接机柜"); }
    default void clearSelectedRack() {}

    boolean connected();
    boolean valid(ServerPlayer player);
    WorkVolume volume();
    byte[] scan() throws IOException;
    List<String> scans() throws IOException;
    String selectedScan();
    void selectScan(String path) throws IOException;
    Reader reader();

    /** Validate paper and output space before compiling and publishing blueprint sheets. */
    void printSheets(int count, Supplier<List<ItemStack>> job);

    /** Borrowed view of the inserted USB drive VFS volume, or {@code null} when absent. */
    default WorkVolume usb() { return null; }

    /** External endpoint positions linked to this computer via device cable. */
    default List<net.minecraft.core.BlockPos> linkedEndpoints() { return List.of(); }

    /** VFS commands operate on a verified server-side volume only. */
    interface Publisher {
        String apply(ServerPlayer player, Workstation pc, String action, String file) throws IOException;
    }

    final class Programs {
        private static volatile Publisher publisher;
        public static void publisher(Publisher handler) { publisher = handler; }
        public static String publish(ServerPlayer player, Workstation pc, String action, String file) throws IOException {
            var handler = publisher;
            if (handler == null) throw new IllegalArgumentException("缺少运行图模块");
            return handler.apply(player, pc, action, file);
        }

        private static final Map<Software, BiConsumer<ServerPlayer, Workstation>> LAUNCHERS =
                new EnumMap<>(Software.class);
        private static Drawings drawings;

        private Programs() {}

        public static synchronized void register(Software app, BiConsumer<ServerPlayer, Workstation> launch) {
            LAUNCHERS.put(app, launch);
        }

        public static void launch(Software app, ServerPlayer player, Workstation host) {
            var open = LAUNCHERS.get(app);
            if (open == null) throw new IllegalArgumentException("缺少对应的软件模块");
            if (!host.valid(player)) throw new IllegalArgumentException("电脑已断开");
            open.accept(player, host);
        }

        /** Operator shortcuts use the same installed programs and physical media as the desktop. */
        public static void nearby(ServerPlayer player, Software software) {
            for (var pos : net.minecraft.core.BlockPos.withinManhattan(player.blockPosition(), 6, 6, 6)) {
                if (!player.level().hasChunkAt(pos)
                        || !(player.level().getBlockEntity(pos) instanceof Terminal terminal)) continue;
                var host = terminal.connect(software);
                if (host != null && host.valid(player)) {
                    launch(software, player, host);
                    return;
                }
            }
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("请在附近的电脑安装" + software.title));
        }

        public static void drawings(Drawings codec) { drawings = codec; }
        public static Drawings drawings() {
            if (drawings == null) throw new IllegalArgumentException("缺少测绘模块");
            return drawings;
        }
    }
}
