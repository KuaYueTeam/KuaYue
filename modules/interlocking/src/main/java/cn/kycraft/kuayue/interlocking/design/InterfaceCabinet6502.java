package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.RelayPlant.Kind;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.StationTelemetrySnapshot;
import cn.kycraft.kuayue.storage.DeviceLinkEndpoint;
import cn.kycraft.kuayue.storage.DeviceLinks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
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

import java.util.*;
import java.util.function.Supplier;

/**
 * {@code kuayue:interface_cabinet_6502}: dual-sided hardware bridge connecting a 6502 relay rack
 * electrical island (via {@code signal_wire}) to one or more workstation computers running CBI
 * operator software (via {@code signal_wire} or horizontal adjacency).
 */
public final class InterfaceCabinet6502 {
    public static final String ID = "interface_cabinet_6502";
    static final int COMBO_OVERLAP_TICKS = 10;
    static final int TRANSIENT_PULSE_TICKS = 6;

    static CabinetBlock BLOCK;
    static BlockEntityType<Tile> TILE_TYPE;

    private InterfaceCabinet6502() {}

    /**
     * Pure-Java host bridge delegate implementing {@link InterlockingHostEndpoint}. Used directly by
     * {@link Tile} at runtime and by unit tests without requiring a booted {@link ServerLevel}.
     */
    static final class Bridge implements InterlockingHostEndpoint {
        private final UUID sourceUnitId;
        private final Supplier<RelayPlant> plantLookup;
        private String hostName;
        private UUID plantId;
        private UUID rackUnitId;
        private boolean attached;
        private final Set<UUID> activeClients = new LinkedHashSet<>();

        Bridge(UUID sourceUnitId, String hostName, Supplier<RelayPlant> plantLookup) {
            this.sourceUnitId = Objects.requireNonNull(sourceUnitId, "sourceUnitId");
            this.hostName = hostName == null || hostName.isBlank() ? "6502 接口柜" : hostName;
            this.plantLookup = Objects.requireNonNull(plantLookup, "plantLookup");
        }

        UUID sourceUnitId() {
            return sourceUnitId;
        }

        UUID plantId() {
            return plantId;
        }

        UUID rackUnitId() {
            return rackUnitId;
        }

        boolean isAttached() {
            return attached;
        }

        void setHostName(String hostName) {
            if (hostName != null && !hostName.isBlank()) this.hostName = hostName;
        }

        void restoreBinding(UUID plantId, UUID rackUnitId, boolean attached) {
            this.plantId = plantId;
            this.rackUnitId = rackUnitId;
            this.attached = attached;
        }

        void ensureAttached() {
            if (!attached || plantId == null || rackUnitId == null) return;
            var plant = plantLookup.get();
            if (plant == null || !plant.units.containsKey(rackUnitId)) return;
            if (plant.sourceIsland(sourceUnitId) < 0) {
                plant.attachControlSource(
                        sourceUnitId, rackUnitId, plant.plan.panelElements.keySet());
            }
        }

        String bindToRack(RelayPlant plant, RelayPlant.Unit rackUnit) {
            Objects.requireNonNull(plant, "plant");
            Objects.requireNonNull(rackUnit, "rackUnit");
            if (rackUnit.kind() != Kind.RACK) {
                throw new IllegalArgumentException("6502 接口柜只能绑定到组合架");
            }
            if (this.plantId != null && !this.plantId.equals(plant.id)) {
                detach();
            }
            this.plantId = plant.id;
            this.rackUnitId = rackUnit.id();
            this.attached = true;
            plant.attachControlSource(
                    sourceUnitId, rackUnit.id(), plant.plan.panelElements.keySet());
            return hostName + " 已连接 " + plant.name + " · " + rackUnit.label();
        }

        void detach() {
            var plant = plantLookup.get();
            if (plant != null) {
                dropAllTransient(plant);
                plant.detachControlSource(sourceUnitId);
            }
            attached = false;
        }

        void unbind() {
            detach();
            plantId = null;
            rackUnitId = null;
        }

        private void dropAllTransient(RelayPlant plant) {
            plant.dropTransientPresses(sourceUnitId);
            for (UUID client : activeClients) {
                plant.dropTransientPresses(effectiveSource(client));
            }
            activeClients.clear();
        }

        private UUID effectiveSource(UUID clientSourceId) {
            if (clientSourceId == null) return sourceUnitId;
            return new UUID(
                    sourceUnitId.getMostSignificantBits() ^ clientSourceId.getMostSignificantBits(),
                    sourceUnitId.getLeastSignificantBits() ^ clientSourceId.getLeastSignificantBits());
        }

        private RelayPlant activePlant() {
            if (!attached || plantId == null || rackUnitId == null) return null;
            var plant = plantLookup.get();
            if (plant == null || !plant.active()) return null;
            var unit = plant.units.get(rackUnitId);
            if (unit == null || unit.kind() != Kind.RACK) return null;
            if (plant.sourceIsland(sourceUnitId) < 0) {
                plant.attachControlSource(
                        sourceUnitId, rackUnitId, plant.plan.panelElements.keySet());
            }
            return plant.sourceIsland(sourceUnitId) >= 0 ? plant : null;
        }

        @Override
        public UUID hostId() {
            return sourceUnitId;
        }

        @Override
        public String hostName() {
            var plant = activePlant();
            if (plant != null) return hostName + " (" + plant.name + ")";
            return hostName;
        }

        @Override
        public String stationName(String area) {
            var plant = activePlant();
            if (plant == null) return "";
            for (var sheet : plant.plan.sheets) {
                if (sheet.id() != null
                        && area.equals(sheet.id().toString())
                        && !sheet.name().isBlank()) return sheet.name();
            }
            return plant.name;
        }

        @Override
        public String hostKind() {
            return "6502_INTERFACE";
        }

        @Override
        public boolean hostOnline() {
            return activePlant() != null;
        }

        @Override
        public Set<String> managedAreas() {
            var plant = plantLookup.get();
            if (plant == null) return Set.of();
            var areas = new LinkedHashSet<String>();
            for (var s : plant.plan.sheets) {
                if (s.id() != null) areas.add(s.id().toString());
            }
            return Collections.unmodifiableSet(areas);
        }

        private boolean descriptorReachable(
                RelayPlant plant, int myIsland, PortBindingDescriptor d) {
            return plant.reachable(myIsland, d);
        }

        @Override
        public List<PortBindingDescriptor> availablePorts() {
            var plant = activePlant();
            if (plant == null) return List.of();
            int myIsland = plant.sourceIsland(sourceUnitId);
            var out = new ArrayList<PortBindingDescriptor>();
            for (var d : plant.plan.portBindings()) {
                if (descriptorReachable(plant, myIsland, d)) out.add(d);
            }
            var controls = new ArrayList<>(out);
            for (var binding : out) {
                if (binding.primaryPort() instanceof StandardPorts.ZonePort zone
                        && zone.role() == StandardPorts.Role.ZRA
                        && plant.plan.indications.zones().stream().anyMatch(z ->
                                z.area().equals(zone.area()) && z.zoneId().equals(zone.zoneId())
                                && out.stream().anyMatch(b -> b.primaryPort() instanceof StandardPorts.SectionPort sec
                                        && sec.role() == StandardPorts.Role.SGA
                                        && sec.area().equals(zone.area()) && z.tracks().contains(sec.sectionId()))))
                    controls.add(new PortBindingDescriptor(binding.elementKey(), zone.withRole(StandardPorts.Role.QJA),
                            binding.memberForks(), false, true, binding.targetRacks()));
            }
            return List.copyOf(controls);
        }

        @Override
        public boolean latched(PortBindingDescriptor binding) {
            var plant = activePlant();
            return plant != null && plant.isLatched(binding.elementKey());
        }

        @Override
        public StationTelemetrySnapshot telemetrySnapshot() {
            var plant = activePlant();
            if (plant == null) {
                var known = plantLookup.get();
                if (known != null) {
                    return known.sampleTelemetry(i -> false);
                }
                return new StationTelemetrySnapshot(
                        List.of(), List.of(), List.of(), List.of(), List.of(), false,
                        managedAreas());
            }
            int myIsland = plant.sourceIsland(sourceUnitId);
            return plant.sampleTelemetry(i -> i == myIsland);
        }

        @Override
        public ActionResult pressPort(
                UUID clientSourceId, StandardPortId port, long now, boolean confirmed) {
            var plant = activePlant();
            if (plant == null) return ActionResult.reject("6502 接口柜未连接或组合架离线");
            if (port == null) return ActionResult.reject("无效端口");
            var res = PortBindingDescriptor.resolve(availablePorts(), port);
            if (!res.matched()) return ActionResult.reject(res.reason());
            var binding = res.binding();
            if (binding.maintained()) {
                return setLatchPort(clientSourceId, port, !plant.isLatched(binding.elementKey()));
            }
            if (binding.requiresSealConfirm() && !confirmed) {
                if (port.role() == StandardPorts.Role.FLA)
                    return ActionResult.confirm("已人工确认列车完整到达、区间无车，破封办理计轴复零？");
                return ActionResult.confirm("事故复原/故障解锁须核实状态，确认破封操作？");
            }
            if (clientSourceId != null) activeClients.add(clientSourceId);
            String msg =
                    plant.pressTransient(
                            plant.cabinetClient(sourceUnitId, effectiveSource(clientSourceId)),
                            binding.elementKey(),
                            now,
                            TRANSIENT_PULSE_TICKS,
                            confirmed);
            return msg.isEmpty() ? ActionResult.reject("端口不可操作") : ActionResult.ok(msg);
        }

        @Override
        public ActionResult setLatchPort(
                UUID clientSourceId, StandardPortId port, boolean locked) {
            var plant = activePlant();
            if (plant == null) return ActionResult.reject("6502 接口柜未连接或组合架离线");
            if (port == null) return ActionResult.reject("无效端口");
            var res = PortBindingDescriptor.resolve(availablePorts(), port);
            if (!res.matched()) return ActionResult.reject(res.reason());
            var binding = res.binding();
            if (!binding.maintained()) return ActionResult.reject("该按钮不是保持式锁闭按钮");
            String msg =
                    plant.setLatch(sourceUnitId, binding.elementKey(), locked);
            return msg.isEmpty() ? ActionResult.reject("端口不可操作") : ActionResult.ok(msg);
        }

        @Override
        public ActionResult pressComboPorts(
                UUID clientSourceId,
                StandardPortId prefix,
                StandardPortId target,
                long now,
                boolean confirmed) {
            var plant = activePlant();
            if (plant == null) return ActionResult.reject("6502 接口柜未连接或组合架离线");
            if (prefix == null || target == null) return ActionResult.reject("无效组合端口");
            if (prefix instanceof StandardPorts.ZonePort zp && !zp.zoneId().isEmpty()) {
                var area = plant.plan.indications.zones().stream()
                        .filter(z -> z.area().equals(zp.area()) && z.zoneId().equals(zp.zoneId()))
                        .findFirst().orElse(null);
                if (area == null || !CbiScreenLayout.validPair(zp, target)
                        || target instanceof StandardPorts.SignalPort sig && !area.signals().contains(sig.signalId())
                        || target instanceof StandardPorts.SectionPort sec && !area.tracks().contains(sec.sectionId()))
                    return ActionResult.reject("目标不属于所选咽喉");
            }
            var available = availablePorts();
            var prefixRes = PortBindingDescriptor.resolve(available, prefix);
            if (!prefixRes.matched()) return ActionResult.reject(prefixRes.reason());
            var targetRes = PortBindingDescriptor.resolve(available, target);
            if (!targetRes.matched()) return ActionResult.reject(targetRes.reason());
            if ((prefixRes.binding().requiresSealConfirm()
                            || targetRes.binding().requiresSealConfirm())
                    && !confirmed) {
                return ActionResult.confirm("组合破封操作须核实状态，确认执行？");
            }
            if (clientSourceId != null) activeClients.add(clientSourceId);
            boolean ok =
                    plant.pressCombo(
                            plant.cabinetClient(sourceUnitId, effectiveSource(clientSourceId)),
                            prefixRes.binding().elementKey(),
                            targetRes.binding().elementKey(),
                            now,
                            COMBO_OVERLAP_TICKS,
                            confirmed);
            return ok ? ActionResult.ok("已发送组合操作脉冲") : ActionResult.reject("组合操作被拒绝");
        }

        @Override
        public void clientDisconnected(UUID clientSourceId) {
            if (clientSourceId == null) return;
            activeClients.remove(clientSourceId);
            var plant = plantLookup.get();
            if (plant != null) {
                plant.dropTransientPresses(effectiveSource(clientSourceId));
            }
        }
    }

    public static final class Tile extends BlockEntity
            implements DeviceLinkEndpoint, InterlockingHostEndpoint {
        private static final String KEY_SOURCE_ID = "SourceUnitId";
        private static final String KEY_PLANT_ID = "PlantId";
        private static final String KEY_RACK_ID = "RackUnitId";
        private static final String KEY_ATTACHED = "Attached";
        private static final String KEY_LINKS = "LinkedComputers";

        private UUID sourceUnitId = UUID.randomUUID();
        private final Set<BlockPos> linkedComputers = new LinkedHashSet<>();
        private Bridge bridge = buildBridge();

        public Tile(BlockPos pos, BlockState state) {
            super(TILE_TYPE, pos, state);
        }

        private Bridge buildBridge() {
            return new Bridge(
                    sourceUnitId,
                    "6502 接口柜（" + worldPosition.toShortString() + "）",
                    this::resolvePlant);
        }

        private RelayPlant resolvePlant() {
            if (!(level instanceof ServerLevel server) || bridge == null || bridge.plantId() == null) {
                return null;
            }
            return RelayWorld.get(server).resolve(bridge.plantId());
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (level instanceof ServerLevel) {
                publishLinks();
                bridge.ensureAttached();
                indexRack();
            }
        }

        private void publishLinks() {
            if (level instanceof ServerLevel server) {
                WireIndex.registerHost(server, this);
                cn.kycraft.kuayue.storage.StationLinks.get(server).put(worldPosition,
                        new cn.kycraft.kuayue.storage.StationLinks.Node(sourceUnitId, linkRole(), linkedComputers, null, false, 0));
            }
        }

        RelayPlant.Unit rack() {
            var plant = resolvePlant();
            return bridge.isAttached() && plant != null ? plant.units.get(bridge.rackUnitId()) : null;
        }

        String wireLabel() {
            var plant = resolvePlant();
            return plant == null || !bridge.isAttached()
                    ? Role.INTERFACE_CABINET.title
                    : plant.name + " · " + Role.INTERFACE_CABINET.title;
        }

        private void indexRack() {
            if (level instanceof ServerLevel server) {
                var unit = rack();
                WireIndex.update(server, worldPosition, unit == null ? Set.of() : Set.of(unit.origin()));
            }
        }

        String bindToRack(RelayPlant plant, RelayPlant.Unit rackUnit) {
            String msg = bridge.bindToRack(plant, rackUnit);
            indexRack();
            setChanged();
            return msg;
        }

        String unbindRack() {
            bridge.unbind();
            indexRack();
            setChanged();
            return linkLabel() + " 已与组合架断开";
        }

        void detachFromPlant() {
            bridge.detach();
        }

        public UUID sourceUnitId() {
            return sourceUnitId;
        }

        // ---- DeviceLinkEndpoint ----

        @Override
        public Role linkRole() {
            return Role.INTERFACE_CABINET;
        }

        @Override
        public String linkLabel() {
            return Role.INTERFACE_CABINET.title + "（" + worldPosition.toShortString() + "）";
        }

        @Override
        public boolean canLinkTo(DeviceLinkEndpoint other) {
            return other != null && other.linkRole() == Role.COMPUTER;
        }

        @Override
        public boolean toggleLink(BlockPos otherPos, DeviceLinkEndpoint other) {
            BlockPos immutable = otherPos.immutable();
            boolean added;
            if (linkedComputers.remove(immutable)) {
                added = false;
            } else {
                linkedComputers.add(immutable);
                added = true;
            }
            setChanged();
            publishLinks();
            return added;
        }

        @Override
        public void unlink(BlockPos otherPos) {
            if (otherPos != null && linkedComputers.remove(otherPos)) {
                publishLinks();
                setChanged();
            }
        }

        @Override
        public Collection<BlockPos> linkedPositions() {
            return Collections.unmodifiableSet(linkedComputers);
        }

        // ---- InterlockingHostEndpoint ----

        @Override
        public UUID hostId() {
            return bridge.hostId();
        }

        @Override
        public String hostName() {
            return bridge.hostName();
        }

        @Override
        public String stationName(String area) {
            return bridge.stationName(area);
        }

        @Override
        public String hostKind() {
            return bridge.hostKind();
        }

        @Override
        public boolean hostOnline() {
            return bridge.hostOnline();
        }

        @Override
        public Set<String> managedAreas() {
            return bridge.managedAreas();
        }

        @Override
        public List<PortBindingDescriptor> availablePorts() {
            return bridge.availablePorts();
        }

        @Override
        public boolean latched(PortBindingDescriptor binding) {
            return bridge.latched(binding);
        }

        @Override
        public StationTelemetrySnapshot telemetrySnapshot() {
            return bridge.telemetrySnapshot();
        }

        @Override
        public ActionResult pressPort(
                UUID clientSourceId, StandardPortId port, long now, boolean confirmed) {
            return bridge.pressPort(clientSourceId, port, now, confirmed);
        }

        @Override
        public ActionResult setLatchPort(
                UUID clientSourceId, StandardPortId port, boolean locked) {
            return bridge.setLatchPort(clientSourceId, port, locked);
        }

        @Override
        public ActionResult pressComboPorts(
                UUID clientSourceId,
                StandardPortId prefix,
                StandardPortId target,
                long now,
                boolean confirmed) {
            return bridge.pressComboPorts(clientSourceId, prefix, target, now, confirmed);
        }

        @Override
        public void clientDisconnected(UUID clientSourceId) {
            bridge.clientDisconnected(clientSourceId);
        }

        // ---- NBT persistence ----

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putUUID(KEY_SOURCE_ID, sourceUnitId);
            if (bridge.plantId() != null) tag.putUUID(KEY_PLANT_ID, bridge.plantId());
            if (bridge.rackUnitId() != null) tag.putUUID(KEY_RACK_ID, bridge.rackUnitId());
            tag.putBoolean(KEY_ATTACHED, bridge.isAttached());
            var links = new ListTag();
            for (var p : linkedComputers) links.add(LongTag.valueOf(p.asLong()));
            tag.put(KEY_LINKS, links);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            sourceUnitId = tag.hasUUID(KEY_SOURCE_ID) ? tag.getUUID(KEY_SOURCE_ID) : UUID.randomUUID();
            bridge = buildBridge();
            UUID pId = tag.hasUUID(KEY_PLANT_ID) ? tag.getUUID(KEY_PLANT_ID) : null;
            UUID rId = tag.hasUUID(KEY_RACK_ID) ? tag.getUUID(KEY_RACK_ID) : null;
            boolean att = tag.getBoolean(KEY_ATTACHED);
            bridge.restoreBinding(pId, rId, att);
            linkedComputers.clear();
            var links = tag.getList(KEY_LINKS, Tag.TAG_LONG);
            for (var entry : links) {
                linkedComputers.add(BlockPos.of(((LongTag) entry).getAsLong()).immutable());
            }
        }
    }

    public static final class CabinetBlock extends Block implements EntityBlock {
        public CabinetBlock() {
            super(Properties.of().noOcclusion().strength(2f).pushReaction(PushReaction.BLOCK));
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
            return new Tile(pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(
                BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof Tile tile) {
                String status = tile.hostOnline() ? "在线" : "离线/未绑定组合架";
                RelayEquipment.tell(
                        player,
                        tile.linkLabel()
                                + " · "
                                + status
                                + " · 已连电脑 "
                                + DeviceLinks.connectedPositions(level, pos, tile).size()
                                + " 台");
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        @Override
        protected void onRemove(
                BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
            if (!state.is(next.getBlock()) && level instanceof ServerLevel server) {
                if (server.getBlockEntity(pos) instanceof Tile tile) {
                    tile.detachFromPlant();
                    WireIndex.removeHost(server, pos);
                    DeviceLinks.unlinkAll(server, pos, tile.linkedPositions());
                }
            }
            super.onRemove(state, level, pos, next, moved);
        }
    }
}
