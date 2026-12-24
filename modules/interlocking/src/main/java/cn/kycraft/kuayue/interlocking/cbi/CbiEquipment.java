package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.interlocking.design.InterlockingHostEndpoint;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.StationTelemetrySnapshot;
import cn.kycraft.kuayue.interlocking.design.WireIndex;
import cn.kycraft.kuayue.storage.DeviceLinkEndpoint;
import cn.kycraft.kuayue.storage.DeviceLinks;
import cn.kycraft.kuayue.storage.UsbDrives;
import cn.kycraft.kuayue.storage.WorkVolume;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.io.IOException;
import java.util.*;

/**
 * Registers {@code kuayue:cbi_interlocking} block, item, and {@link CbiInterlockingBlockEntity}.
 * Supports USB VFS {@code .cbi_plan} installation, signal wire and adjacent linking to computers, and
 * Plan B direct connection to {@code kuayue:distribution_frame}.
 */
public final class CbiEquipment {
    public static final ResourceLocation BLOCK_ID =
            ResourceLocation.fromNamespaceAndPath("kuayue", "cbi_interlocking");
    public static final ResourceLocation DISTRIBUTION_FRAME_ID =
            ResourceLocation.fromNamespaceAndPath("kuayue", "distribution_frame");

    public static Block BLOCK;
    public static Item ITEM;
    public static BlockEntityType<CbiInterlockingBlockEntity> BLOCK_ENTITY_TYPE;

    private CbiEquipment() {}

    public static void register(IEventBus modBus) {
        KuaYue.reserveClaim("minecraft:block", BLOCK_ID);
        KuaYue.reserveClaim("minecraft:item", BLOCK_ID);
        KuaYue.reserveClaim("minecraft:block_entity_type", BLOCK_ID);
        modBus.addListener(
                RegisterEvent.class,
                e -> {
                    e.register(
                            Registries.BLOCK,
                            registry -> registry.register(BLOCK_ID, BLOCK = new CbiInterlockingBlock()));
                    e.register(
                            Registries.ITEM,
                            registry ->
                                    registry.register(
                                            BLOCK_ID,
                                            ITEM = new BlockItem(BLOCK, new Item.Properties())));
                    e.register(
                            Registries.BLOCK_ENTITY_TYPE,
                            registry ->
                                    registry.register(
                                            BLOCK_ID,
                                            BLOCK_ENTITY_TYPE =
                                                    BlockEntityType.Builder.of(
                                                                    CbiInterlockingBlockEntity::new,
                                                                    BLOCK)
                                                            .build(null)));
                });
        modBus.addListener(
                BuildCreativeModeTabContentsEvent.class,
                e -> {
                    if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES && ITEM != null) {
                        e.accept(ITEM);
                    }
                });
    }

    public static final class CbiInterlockingBlock extends Block implements EntityBlock {
        CbiInterlockingBlock() {
            super(Properties.of().strength(2.5f).pushReaction(PushReaction.BLOCK));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
            b.add(BlockStateProperties.HORIZONTAL_FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState()
                    .setValue(
                            BlockStateProperties.HORIZONTAL_FACING,
                            ctx.getHorizontalDirection().getOpposite());
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new CbiInterlockingBlockEntity(pos, state);
        }

        @Override
        protected ItemInteractionResult useItemOn(
                ItemStack stack,
                BlockState state,
                Level level,
                BlockPos pos,
                Player player,
                InteractionHand hand,
                BlockHitResult hit) {
            if (UsbDrives.isUsb(stack)) {
                if (player instanceof ServerPlayer sp
                        && level.getBlockEntity(pos) instanceof CbiInterlockingBlockEntity be) {
                    String msg = be.loadPlanFromUsb(sp, stack);
                    sp.displayClientMessage(Component.literal(msg), false);
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        @Override
        protected InteractionResult useWithoutItem(
                BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (player instanceof ServerPlayer sp
                    && level.getBlockEntity(pos) instanceof CbiInterlockingBlockEntity be) {
                var plant = be.plant();
                if (plant == null) {
                    sp.displayClientMessage(
                            Component.literal("CBI 联锁机尚未装机，请手持存有 .cbi_plan 的 U 盘右击装载"),
                            true);
                } else {
                    sp.displayClientMessage(
                            Component.literal(
                                    "CBI · "
                                            + plant.hostName()
                                            + " | 进路 "
                                            + plant.plan.table().routes().size()
                                            + " 条 | 分线盘 "
                                            + be.activeFrames().size()
                                            + " 面 | "
                                            + (plant.hostOnline() ? "在线" : "离线")),
                            true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        @Override
        protected void onRemove(
                BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
            if (!state.is(next.getBlock()) && level instanceof ServerLevel server) {
                if (level.getBlockEntity(pos) instanceof CbiInterlockingBlockEntity be) {
                    DeviceLinks.unlinkAll(level, pos, be.linkedPositions());
                }
                WireIndex.update(server, pos, Set.of());
                CbiWorld.get(server).removeAt(pos);
            }
            super.onRemove(state, level, pos, next, moved);
        }
    }

    public static final class CbiInterlockingBlockEntity extends BlockEntity
            implements DeviceLinkEndpoint, InterlockingHostEndpoint {
        private UUID plantId;
        private final Set<BlockPos> linkedDevices = new LinkedHashSet<>();
        private final Set<BlockPos> linkedFrames = new LinkedHashSet<>();
        private int usbPlanIndex;

        public CbiInterlockingBlockEntity(BlockPos pos, BlockState state) {
            super(BLOCK_ENTITY_TYPE, pos, state);
        }

        public CbiPlant plant() {
            if (!(level instanceof ServerLevel server)) return null;
            var world = CbiWorld.get(server);
            if (plantId != null) {
                var p = world.plant(plantId);
                if (p != null) return p;
            }
            return world.plantAt(worldPosition);
        }

        /** Loads (or cycles through) {@code cbi_plans/*.cbi_plan} files from a USB drive VFS. */
        public String loadPlanFromUsb(ServerPlayer player, ItemStack usbStack) {
            var server = player.getServer();
            if (server == null || !(level instanceof ServerLevel serverLevel)) {
                return "无法访问服务端存储";
            }
            try {
                WorkVolume volume = UsbDrives.open(server, usbStack);
                var files = CbiPlanCodec.listInVolume(volume);
                if (files.isEmpty()) {
                    return "U 盘未找到 cbi_plans/*.cbi_plan 联锁计划文件";
                }
                int idx = Math.floorMod(usbPlanIndex, files.size());
                String selected = files.get(idx);
                CbiPlan plan = CbiPlanCodec.readFromVolume(volume, selected);
                var plant =
                        CbiWorld.get(serverLevel)
                                .install(
                                        worldPosition,
                                        serverLevel.dimension().location().toString(),
                                        plan,
                                        activeFrames());
                usbPlanIndex = (idx + 1) % files.size();
                plantId = plant.id;
                // Automatic neighbours are live contacts, not manually installed wires.
                setChanged();
                String prefix = files.size() > 1 ? "[" + (idx + 1) + "/" + files.size() + "] " : "";
                return prefix
                        + "已装载 CBI 联锁计划: "
                        + plan.stationName()
                        + " | 进路 "
                        + plan.table().routes().size()
                        + " 条 | 端口 "
                        + plan.portBindings().size()
                        + " 个 | 文件 "
                        + selected;
            } catch (IOException | RuntimeException ex) {
                return "装载 CBI 计划失败: " + ex.getMessage();
            }
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (level instanceof ServerLevel server) WireIndex.update(server, worldPosition, linkedFrames);
        }

        /** Explicit wire ends. Adjacent frames are discovered separately, even without a plan. */
        public Set<BlockPos> wiredFrames() {
            return Collections.unmodifiableSet(linkedFrames);
        }

        /** Toggle a manual frame wire and keep the installed plan and reverse lookup in sync. */
        public boolean linkFrame(BlockPos framePos) {
            if (!(level instanceof ServerLevel serverLevel)
                    || !isDistributionFrame(serverLevel, framePos)) return false;
            BlockPos imm = framePos.immutable();
            boolean added = linkedFrames.add(imm);
            if (!added) linkedFrames.remove(imm);
            updateFrames(serverLevel);
            return added;
        }

        /** Remove a wire whose frame has been dismantled without touching neighbouring contacts. */
        public void forgetFrame(BlockPos pos) {
            if (level instanceof ServerLevel server && linkedFrames.remove(pos)) updateFrames(server);
        }

        private void updateFrames(ServerLevel server) {
            var plant = plant();
            if (plant != null) {
                plant.setLinkedFrames(activeFrames());
                CbiWorld.get(server).setDirty();
            }
            WireIndex.update(server, worldPosition, linkedFrames);
            setChanged();
        }

        /** Present manual and automatic frame contacts, excluding broken or unloaded blocks. */
        public Set<BlockPos> activeFrames() {
            var result = new LinkedHashSet<BlockPos>();
            for (var pos : linkedFrames) if (isDistributionFrame(level,pos)) result.add(pos);
            for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                var pos = worldPosition.relative(dir);
                if (isDistributionFrame(level,pos)) result.add(pos);
            }
            return result;
        }

        public boolean hasActiveFrame(ServerLevel serverLevel) {
            if (serverLevel == null) return false;
            for (var framePos : linkedFrames) {
                if (isDistributionFrame(serverLevel, framePos)) return true;
            }
            for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                if (isDistributionFrame(serverLevel, worldPosition.relative(dir))) return true;
            }
            return false;
        }

        public static boolean isDistributionFrame(Level level, BlockPos pos) {
            if (level == null || pos == null || !level.hasChunkAt(pos)) return false;
            var id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
            return DISTRIBUTION_FRAME_ID.equals(id);
        }

        // ---- DeviceLinkEndpoint (Role.INTERLOCKING_HOST) ----

        @Override
        public Role linkRole() {
            return Role.INTERLOCKING_HOST;
        }

        @Override
        public String linkLabel() {
            var p = plant();
            return p != null ? "CBI 联锁机 (" + p.hostName() + ")" : "CBI 联锁机 (未装机)";
        }

        @Override
        public boolean canLinkTo(DeviceLinkEndpoint other) {
            return other != null && other.linkRole() == Role.COMPUTER;
        }

        @Override
        public boolean toggleLink(BlockPos otherPos, DeviceLinkEndpoint other) {
            if (otherPos == null || !canLinkTo(other)) return false;
            BlockPos imm = otherPos.immutable();
            boolean created = linkedDevices.add(imm);
            if (!created) linkedDevices.remove(imm);
            setChanged();
            return created;
        }

        @Override
        public void unlink(BlockPos otherPos) {
            if (otherPos != null && linkedDevices.remove(otherPos)) {
                setChanged();
            }
        }

        @Override
        public Collection<BlockPos> linkedPositions() {
            return Collections.unmodifiableSet(linkedDevices);
        }

        // ---- InterlockingHostEndpoint delegation ----

        @Override
        public InterlockingHostEndpoint currentInstallation() {
            var running = plant();
            return running == null ? this : running;
        }

        @Override
        public UUID hostId() {
            var p = plant();
            return p != null ? p.hostId() : new UUID(0L, worldPosition.asLong());
        }

        @Override
        public String hostName() {
            var p = plant();
            return p != null ? p.hostName() : "CBI 联锁机 (未装机)";
        }

        @Override
        public String hostKind() {
            return "CBI";
        }

        @Override
        public boolean hostOnline() {
            var p = plant();
            return p != null && p.hostOnline();
        }

        @Override
        public Set<String> managedAreas() {
            var p = plant();
            return p != null ? p.managedAreas() : Set.of();
        }

        @Override
        public List<PortBindingDescriptor> availablePorts() {
            var p = plant();
            return p != null ? p.availablePorts() : List.of();
        }

        @Override
        public boolean latched(PortBindingDescriptor binding) {
            var p = plant();
            return p != null && p.latched(binding);
        }

        @Override
        public StationTelemetrySnapshot telemetrySnapshot() {
            var p = plant();
            if (p != null) return p.telemetrySnapshot();
            return new StationTelemetrySnapshot(
                    List.of(), List.of(), List.of(), List.of(), List.of(), false, Set.of());
        }

        @Override
        public ActionResult pressPort(
                UUID clientSourceId, StandardPortId port, long now, boolean confirmed) {
            var p = plant();
            return p != null
                    ? p.pressPort(clientSourceId, port, now, confirmed)
                    : ActionResult.reject("CBI 联锁机未装机");
        }

        @Override
        public ActionResult setLatchPort(
                UUID clientSourceId, StandardPortId port, boolean locked) {
            var p = plant();
            return p != null
                    ? p.setLatchPort(clientSourceId, port, locked)
                    : ActionResult.reject("CBI 联锁机未装机");
        }

        @Override
        public ActionResult pressComboPorts(
                UUID clientSourceId,
                StandardPortId prefix,
                StandardPortId target,
                long now,
                boolean confirmed) {
            var p = plant();
            return p != null
                    ? p.pressComboPorts(clientSourceId, prefix, target, now, confirmed)
                    : ActionResult.reject("CBI 联锁机未装机");
        }

        @Override
        public void clientDisconnected(UUID clientSourceId) {
            var p = plant();
            if (p != null) p.clientDisconnected(clientSourceId);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registry) {
            super.saveAdditional(tag, registry);
            if (plantId != null) tag.putUUID("PlantId", plantId);
            tag.putInt("UsbIndex", usbPlanIndex);
            tag.putLongArray(
                    "LinkedDevices", linkedDevices.stream().mapToLong(BlockPos::asLong).toArray());
            tag.putLongArray(
                    "LinkedFrames", linkedFrames.stream().mapToLong(BlockPos::asLong).toArray());
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registry) {
            super.loadAdditional(tag, registry);
            plantId = tag.hasUUID("PlantId") ? tag.getUUID("PlantId") : null;
            usbPlanIndex = tag.getInt("UsbIndex");
            linkedDevices.clear();
            for (long raw : tag.getLongArray("LinkedDevices")) linkedDevices.add(BlockPos.of(raw));
            linkedFrames.clear();
            for (long raw : tag.getLongArray("LinkedFrames")) linkedFrames.add(BlockPos.of(raw));
        }
    }
}
