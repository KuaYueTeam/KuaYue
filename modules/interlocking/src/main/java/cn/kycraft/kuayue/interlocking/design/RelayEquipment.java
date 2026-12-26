package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.RelayPlant.*;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignalBlock;
import cn.kycraft.kuayue.interlocking.signal.SignalConfigurationChangedEvent;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounterBlock;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulatorBlock;
import cn.kycraft.kuayue.interlocking.signal.turnout.LogicalTurnoutBlock;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.simibubi.create.content.trains.track.ITrackBlock;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.*;

public final class RelayEquipment {
    static final Map<Kind, Cabinet> blocks = new EnumMap<>(Kind.class);
    static final Map<RelayPlan.Type, Item> relays = new EnumMap<>(RelayPlan.Type.class);
    static BlockEntityType<RelayTile> tile;
    static Item indoor, desk, wire, pliers, seal;
    static final net.minecraft.tags.TagKey<Item> TESTERS =
            net.minecraft.tags.TagKey.create(Registries.ITEM, id("relay_testers"));

    static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath("kuayue", key);
    }

    public static void register(IEventBus bus) {
        bus.addListener(WirePackets::register);
        for (var key :
                List.of(
                        "relay_rack",
                        "distribution_frame",
                        "signal_console",
                        InterfaceCabinet6502.ID)) {
            cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block", id(key));
            cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", id(key));
        }
        for (var key : List.of("relay_blueprint", "console_blueprint", "signal_wire", "electrician_pliers", "lead_seal")) {
            cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:item", id(key));
        }
        for (var type : RelayPlan.Type.values()) {
            cn.kycraft.kuayue.KuaYue.reserveClaim(
                    "minecraft:item", id("relay_" + type.name().toLowerCase(Locale.ROOT)));
        }
        cn.kycraft.kuayue.KuaYue.reserveClaim("minecraft:block_entity_type", id("relay_equipment"));
        cn.kycraft.kuayue.KuaYue.reserveClaim(
                "minecraft:block_entity_type", id(InterfaceCabinet6502.ID));
        bus.addListener(
                RegisterEvent.class,
                e -> {
                    e.register(
                            Registries.SOUND_EVENT,
                            registry -> {
                                for (var group :
                                        List.of(RelayRackSync.PICKUP, RelayRackSync.RELEASE))
                                    for (var sound : group)
                                        registry.register(sound.getLocation(), sound);
                            });
                    e.register(
                            Registries.BLOCK,
                            registry -> {
                                for (var kind : Kind.values()) {
                                    var block = new Cabinet(kind);
                                    blocks.put(kind, block);
                                    registry.register(id(block.key()), block);
                                }
                                InterfaceCabinet6502.BLOCK = new InterfaceCabinet6502.CabinetBlock();
                                registry.register(
                                        id(InterfaceCabinet6502.ID), InterfaceCabinet6502.BLOCK);
                            });
                    e.register(
                            Registries.ITEM,
                            registry -> {
                                for (var block : blocks.values())
                                    registry.register(
                                            id(block.key()),
                                            new BlockItem(block, new Item.Properties()));
                                registry.register(
                                        id(InterfaceCabinet6502.ID),
                                        new BlockItem(
                                                InterfaceCabinet6502.BLOCK, new Item.Properties()));
                                registry.register(id("relay_blueprint"), indoor = new Paper());
                                registry.register(id("console_blueprint"), desk = new Paper());
                                registry.register(id("signal_wire"), wire = new SignalTool(false));
                                registry.register(id("lead_seal"), seal = new HandTool());
                                registry.register(id("electrician_pliers"), pliers = new SignalTool(true));
                                e.getRegistry().addAlias(id("relay_harness"), id("signal_wire"));
                                e.getRegistry().addAlias(id("device_cable"), id("signal_wire"));
                                for (var type : RelayPlan.Type.values()) {
                                    var item = new HandTool();
                                    relays.put(type, item);
                                    registry.register(
                                            id("relay_" + type.name().toLowerCase(Locale.ROOT)),
                                            item);
                                }
                            });
                    e.register(
                            Registries.BLOCK_ENTITY_TYPE,
                            registry -> {
                                registry.register(
                                        id("relay_equipment"),
                                        tile =
                                                BlockEntityType.Builder.of(
                                                                RelayTile::new,
                                                                blocks.values()
                                                                        .toArray(Block[]::new))
                                                        .build(null));
                                registry.register(
                                        id(InterfaceCabinet6502.ID),
                                        InterfaceCabinet6502.TILE_TYPE =
                                                BlockEntityType.Builder.of(
                                                                InterfaceCabinet6502.Tile::new,
                                                                InterfaceCabinet6502.BLOCK)
                                                        .build(null));
                            });
                });
        bus.addListener(
                BuildCreativeModeTabContentsEvent.class,
                e -> {
                    if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                        blocks.values().forEach(e::accept);
                        e.accept(InterfaceCabinet6502.BLOCK);
                        relays.values().forEach(e::accept);
                    }
                    if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES
                            || e.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                        e.accept(wire);
                        e.accept(pliers);
                        e.accept(seal);
                    }
                });
        PlayerUIMenuType.register(RelayMenu.ID, RelayMenu::new);
        PlayerUIMenuType.register(CbiPlanMenu.ID, CbiPlanMenu::new);
        NeoForge.EVENT_BUS.addListener(RelayWorld::tick);
        NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent ev) -> {
                    if (ev.getLevel() instanceof ServerLevel server
                            && isFieldRelevant(ev.getPlacedBlock()))
                        RelayWorld.markRescan(server);
                });
        NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.level.BlockEvent.BreakEvent ev) -> {
                    if (ev.getLevel() instanceof ServerLevel server
                            && isFieldRelevant(ev.getState()))
                        RelayWorld.markRescan(server);
                });
        NeoForge.EVENT_BUS.addListener(
                (SignalConfigurationChangedEvent ev) -> RelayWorld.markRescan(ev.level));
        NeoForge.EVENT_BUS.addListener(
                (cn.kycraft.kuayue.interlocking.signal.line.TerminalLinesChangedEvent ev) ->
                        RelayWorld.markRescan(ev.level));
        NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent ev) -> {
                    if (ev.getEntity() instanceof ServerPlayer sp) WirePackets.clear(sp);
                });
        NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent
                                ev) -> {
                    if (ev.getEntity() instanceof ServerPlayer sp) WirePackets.clear(sp);
                });
    }

    static boolean isFieldRelevant(BlockState state) {
        Block block = state.getBlock();
        return block instanceof Cabinet
                || block instanceof ITrackBlock
                || block instanceof ConfiguredSignalBlock<?>
                || block instanceof LogicalTurnoutBlock
                || block instanceof TrackInsulatorBlock
                || block instanceof AxleCounterBlock
                || block instanceof cn.kycraft.kuayue.interlocking.signal.line.TerminalBox;
    }

    static UUID read(ItemStack stack, String key) {
        var t = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return t.hasUUID(key) ? t.getUUID(key) : null;
    }

    static String print(ServerPlayer player, String name, InterlockingProject project,
                        cn.kycraft.kuayue.storage.Workstation computer) {
        var result = new StringBuilder();
        var job = planPrint(project);
        computer.printSheets(
                job.sheetCount(), () -> preparePrint(player, name, project, result, job));
        return result.toString();
    }

    record PrintJob(RelayPlan plan, int sheetCount, boolean includesDesk) {}

    static PrintJob planPrint(InterlockingProject p) {
        var stationAreas = p.edits.blockCabinet ? Set.<String>of() : p.station.managedStationAreas();
        for (var area : stationAreas)
            if (!p.edits.panels.containsKey(area))
                throw new IllegalArgumentException("请先为所有受管站场编制控制盘");
        for (var end : p.station.ends.values()) {
            if (!p.station.manages(end.area())) continue;
            String reason = p.station.problem(end.gate());
            if (!reason.isEmpty())
                throw new IllegalArgumentException(p.name(end.gate()) + " · " + reason);
        }
        var blockIssues = Station6502.blockProblems(p);
        if (!blockIssues.isEmpty())
            throw new IllegalArgumentException(blockIssues.getFirst().getMessage());
        var errors = p.check();
        if (!errors.isEmpty()) throw new IllegalArgumentException(errors.getFirst());
        var plan = new RelayPlan(p);
        boolean includesDesk = !stationAreas.isEmpty();
        return new PrintJob(plan, includesDesk ? 2 : 1, includesDesk);
    }

    private static List<ItemStack> preparePrint(
            ServerPlayer player,
            String name,
            InterlockingProject p,
            StringBuilder result,
            PrintJob job) {
        var plan = job.plan();
        String dimension = player.level().dimension().location().toString();
        String stationName = name.isBlank() ? p.sheets.getFirst().name() : name;
        String hash = planDigest(plan, dimension, stationName);
        var world = RelayWorld.get(player.serverLevel());
        var existing = world.existing(dimension, hash);
        RelayPlant station;
        if (existing != null) {
            station = existing;
        } else {
            station = new RelayPlant(UUID.randomUUID(), stationName, dimension, plan, hash);
        }
        var items = job.includesDesk() ? List.of(indoor, desk) : List.of(indoor);
        var outputs = new ArrayList<ItemStack>();
        for (var item : items) {
            var stack = new ItemStack(item);
            CustomData.update(
                    DataComponents.CUSTOM_DATA,
                    stack,
                    t -> {
                        t.putUUID("Station", station.id);
                        t.putString("Name", station.name);
                    });
            outputs.add(stack);
        }
        if (existing == null) {
            world.plants.put(station.id, station);
            world.archiveUnplaced();
            world.setDirty();
        }
        result.append(
                (existing != null
                                ? "已复用图纸 · "
                                : outputs.size() == 1 ? "已出室内图纸 · " : "已出两张图纸 · ")
                        + plan.racks
                        + " 架 · "
                        + plan.list.size()
                        + " 只继电器");
        return outputs;
    }

    private static String planDigest(RelayPlan plan, String dimension, String name) {
        try {
            var md = java.security.MessageDigest.getInstance("SHA-256");
            md.update(dimension.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(RelayPlanCodec.encode(plan).getByteArray("Definition"));
            return java.util.HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static void give(ServerPlayer player, ItemStack stack) {
        if (!player.addItem(stack)) player.drop(stack, false);
    }

    static void tell(Player player, String text) {
        if (text != null && !text.isBlank())
            player.displayClientMessage(Component.literal(text), true);
    }

    static class HandTool extends Item {
        HandTool() {
            super(new Item.Properties());
        }

        @Override
        public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext ctx) {
            var block = ctx.getLevel().getBlockState(ctx.getClickedPos()).getBlock();
            if (ctx.getPlayer() != null && block instanceof Cabinet cabinet) {
                if (stack.is(seal) && (cabinet.kind != Kind.DESK
                        || ctx.getClickedFace() != ctx.getLevel().getBlockState(ctx.getClickedPos())
                                .getValue(BlockStateProperties.HORIZONTAL_FACING))) return InteractionResult.FAIL;
                if (ctx.getPlayer() instanceof ServerPlayer server)
                    RelayWorld.use(server, ctx.getClickedPos(), ctx.getClickLocation(), stack);
                return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
            }
            return InteractionResult.PASS;
        }
    }

    static final class Paper extends HandTool {
        @Override
        public Component getName(ItemStack stack) {
            String name =
                    stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                            .copyTag()
                            .getString("Name");
            return name.isBlank()
                    ? super.getName(stack)
                    : Component.translatable(getDescriptionId()).append(" · " + name);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(
                Level level, Player player, InteractionHand hand) {
            var stack = player.getItemInHand(hand);
            if (player instanceof ServerPlayer sp)
                RelayMenu.paper(sp, hand);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
    }

    static final class Cabinet extends Block implements EntityBlock {
        final Kind kind;
        private static final VoxelShape SOUTH = Block.box(0, 0, 0, 16, 16, 13),
                NORTH = Block.box(0, 0, 3, 16, 16, 16),
                EAST = Block.box(0, 0, 0, 13, 16, 16),
                WEST = Block.box(3, 0, 0, 16, 16, 16);

        String key() {
            return switch (kind) {
                case RACK -> "relay_rack";
                case FRAME -> "distribution_frame";
                case DESK -> "signal_console";
            };
        }

        Cabinet(Kind kind) {
            super(
                    Properties.of()
                            .noOcclusion()
                            .strength(2f)
                            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK));
            this.kind = kind;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
            b.add(BlockStateProperties.HORIZONTAL_FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext c) {
            return defaultBlockState()
                    .setValue(
                            BlockStateProperties.HORIZONTAL_FACING,
                            c.getHorizontalDirection().getOpposite());
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new RelayTile(pos, state);
        }

        @Override
        protected VoxelShape getShape(
                BlockState state, BlockGetter level, BlockPos pos, CollisionContext c) {
            if (kind != Kind.DESK) return Shapes.block();
            return switch (state.getValue(BlockStateProperties.HORIZONTAL_FACING)) {
                case NORTH -> NORTH;
                case SOUTH -> SOUTH;
                case WEST -> WEST;
                case EAST -> EAST;
                default -> throw new IllegalStateException("Vertical console facing");
            };
        }

        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            if (!stack.is(TESTERS)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (player instanceof ServerPlayer server) RelayMenu.inspect(server, pos, hand);
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }

        @Override
        protected InteractionResult useWithoutItem(
                BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            // Placing the next panel/cabinet tile should not require sneaking.
            if (player.getMainHandItem().getItem() instanceof BlockItem)
                return InteractionResult.PASS;
            if (kind == Kind.DESK
                    && hit.getDirection() != state.getValue(BlockStateProperties.HORIZONTAL_FACING))
                return InteractionResult.PASS;
            if (player instanceof ServerPlayer sp)
                RelayWorld.use(sp, pos, hit.getLocation(), ItemStack.EMPTY);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
            super.onPlace(state, level, pos, old, moved);
            if (kind == Kind.FRAME && !state.is(old.getBlock()) && level instanceof ServerLevel server)
                WireIndex.ensureFrame(server, pos);
        }

        @Override
        protected void onRemove(
                BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
            if (!state.is(next.getBlock()) && level instanceof ServerLevel server)
                RelayWorld.get(server).breakAt(server, pos);
            super.onRemove(state, level, pos, next, moved);
        }
    }
}
