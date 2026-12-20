package cn.kycraft.kuayue.content.booking;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.core.Direction;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

final class TicketPrinting {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("kuayue");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("kuayue");
    static final net.neoforged.neoforge.registries.DeferredBlock<TicketPrinterBlock> PRINTER =
            BLOCKS.registerBlock("ticket_printer", TicketPrinterBlock::new, BlockBehaviour.Properties.of().strength(1.5f).noOcclusion());
    private static final net.neoforged.neoforge.registries.DeferredItem<net.minecraft.world.item.BlockItem> PRINTER_ITEM = ITEMS.registerSimpleBlockItem(PRINTER);
    static final net.neoforged.neoforge.registries.DeferredItem<PaperTicketItem> TICKET =
            ITEMS.registerItem("paper_ticket", PaperTicketItem::new, new Item.Properties().stacksTo(1));
    private static final Map<ServerPlayer, Long> LAST_PRINT = new WeakHashMap<>();
    static final int MAX_BATCH = 64;
    private static final int RANGE = 8;

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener(TicketPrinting::network);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey().equals(CreativeModeTabs.FUNCTIONAL_BLOCKS)) {
                event.accept(PRINTER_ITEM.get());
                event.accept(TICKET.get());
            }
        });
    }

    static boolean hasPrinter(Player player, BlockPos computer) {
        if (computer == null || player.blockPosition().distSqr(computer) > RANGE * RANGE) return false;
        var level = player.level();
        if (!level.hasChunkAt(computer)) return false;
        var state = level.getBlockState(computer);
        if (!state.is(TicketOfficeComputer.BLOCK.get())) return false;
        var right = computer.relative(state.getValue(TicketOfficeComputer.FACING).getCounterClockWise());
        return level.hasChunkAt(right) && level.getBlockState(right).is(PRINTER.get());
    }

    record Request(CompoundTag data) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "print_paper_tickets"));
        @Override public Type<Request> type() { return TYPE; }
    }

    record Reply(CompoundTag data) implements CustomPacketPayload {
        static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "print_paper_tickets_reply"));
        @Override public Type<Reply> type() { return TYPE; }
    }

    private static void network(RegisterPayloadHandlersEvent event) {
        var registry = event.registrar("ticketing-1").optional();
        registry.playToServer(Request.TYPE, StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, Request::data, Request::new),
                (request, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        var reply = new CompoundTag();
                        reply.putInt("id", request.data.getInt("id"));
                        reply.putString("error", deliver(player, request.data));
                        context.reply(new Reply(reply));
                    }
                }));
        registry.playToClient(Reply.TYPE, StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, Reply::data, Reply::new),
                (reply, context) -> context.enqueueWork(() -> Client.receive(reply.data)));
    }

    private static String deliver(ServerPlayer player, CompoundTag data) {
        var tickets = data.getList("tickets", Tag.TAG_COMPOUND);
        if (tickets.isEmpty() || tickets.size() > MAX_BATCH) return "制票数量无效。";
        for (Tag tag : tickets) if (!PaperTicketData.valid((CompoundTag) tag)) return "票面数据无效。";
        BlockPos computer = BlockPos.of(data.getLong("computer"));
        if (!hasPrinter(player, computer)) return "电脑右侧没有软纸票打印机。";
        var level = player.serverLevel();
        Direction front = level.getBlockState(computer).getValue(TicketOfficeComputer.FACING);
        BlockPos printer = computer.relative(front.getCounterClockWise());
        Direction output = level.getBlockState(printer).getValue(TicketPrinterBlock.FACING);
        long now = System.nanoTime();
        Long previous = LAST_PRINT.get(player);
        if (previous != null && now - previous < 300_000_000L) return "打印机忙，请稍后重试。";
        LAST_PRINT.put(player, now);
        for (Tag tag : tickets) {
            var stack = PaperTicketItem.printed((CompoundTag) tag);
            // Eject the printed ticket through the front of the printer.
            var entity = new ItemEntity(level,
                    printer.getX() + .5 + output.getStepX() * .58,
                    printer.getY() + .38,
                    printer.getZ() + .5 + output.getStepZ() * .58, stack);
            entity.setDeltaMovement(output.getStepX() * .08, .06, output.getStepZ() * .08);
            entity.setDefaultPickUpDelay();
            level.addFreshEntity(entity);
        }
        return "";
    }

    static final class Client {
        private static int sequence;
        private static final Map<Integer, Consumer<String>> PENDING = new java.util.HashMap<>();
        static boolean send(BlockPos computer, net.minecraft.nbt.ListTag tickets, Consumer<String> callback) {
            var minecraft = net.minecraft.client.Minecraft.getInstance();
            var connection = minecraft.getConnection();
            if (connection == null || !net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(connection, Request.TYPE.id())) {
                return false;
            }
            int id = ++sequence;
            var request = new CompoundTag();
            request.putInt("id", id);
            request.putLong("computer", computer.asLong());
            request.put("tickets", tickets);
            PENDING.put(id, callback);
            PacketDistributor.sendToServer(new Request(request));
            return true;
        }
        static void receive(CompoundTag reply) {
            var callback = PENDING.remove(reply.getInt("id"));
            if (callback != null) callback.accept(reply.getString("error"));
        }
    }
}
