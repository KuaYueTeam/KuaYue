package cn.kycraft.kuayue.storage;

import cn.kycraft.kuayue.spi.ModuleService;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.util.*;
import java.util.function.*;

/** Server-side contract between the computer and independently packaged applications. */
public interface Workstation {
    interface Terminal {
        /** Peripheral blocks can share this implementation but cannot install software. */
        boolean computer();
        /** Ask for confirmation on this display. The server checks the held disk on acceptance. */
        void offerInstall(ServerPlayer player, ResourceLocation id);
        Workstation connect(ResourceLocation software);

        /** Open the program on this physical display for a nearby operator. */
        default void open(ServerPlayer player, ResourceLocation software, Workstation host) {
            Programs.launch(software, player, host);
        }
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

    /** Volatile application memory. One instance per physical computer and program, never per player. */
    final class Session {
        private final Map<Class<?>, Object> values = new HashMap<>();

        /** Find or create state on the server thread without retaining a player or menu. */
        public <T> T get(Class<T> type, Supplier<T> create) {
            return type.cast(values.computeIfAbsent(type, k -> Objects.requireNonNull(create.get())));
        }
    }

    /** Called on the server thread. Standalone test hosts can use a private instance. */
    default <T> T shared(Class<T> type, Supplier<T> create) { return create.get(); }

    /** Track an application changing its menu on the same physical display, e.g. after login. */
    default void menuChanged(ServerPlayer player) {}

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
        String apply(ServerPlayer player, Terminal pc, String action, String file) throws IOException;
    }

    final class Programs {
        private static final ModuleService<Publisher> publisher =
                new ModuleService<>("运行图发布");
        public static void publisher(Publisher handler) { publisher.bind(handler); }
        public static String publish(ServerPlayer player, Terminal pc, String action, String file) throws IOException {
            return publisher.require().apply(player, pc, action, file);
        }

        private static final ModuleService<Drawings> drawings =
                new ModuleService<>("测绘扫描与打印");

        private Programs() {}

        /** Checks the full distribution's file services after all common modules have started. */
        public static void verify() {
            publisher.require();
            drawings.require();
        }

        public static void launch(ResourceLocation app, ServerPlayer player, Workstation host) {
            var open = SoftwareReg.require(app).launcher();
            if (open == null) throw new IllegalArgumentException("缺少对应的软件模块");
            if (!host.valid(player)) throw new IllegalArgumentException("电脑已断开");
            open.accept(player, host);
        }

        /** Operator shortcuts use the same installed programs and physical media as the desktop. */
        public static void nearby(ServerPlayer player, ResourceLocation software) {
            for (var pos : net.minecraft.core.BlockPos.withinManhattan(player.blockPosition(), 6, 6, 6)) {
                if (!player.level().hasChunkAt(pos)
                        || !(player.level().getBlockEntity(pos) instanceof Terminal terminal)) continue;
                var host = terminal.connect(software);
                if (host != null && host.valid(player)) {
                    terminal.open(player, software, host);
                    return;
                }
            }
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("请在附近的电脑安装" + SoftwareReg.require(software).title()));
        }

        public static void drawings(Drawings codec) { drawings.bind(codec); }
        public static Drawings drawings() {
            return drawings.require();
        }
    }
}
