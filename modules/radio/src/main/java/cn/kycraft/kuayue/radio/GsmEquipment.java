package cn.kycraft.kuayue.radio;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.storage.*;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.*;

/** The switch provides coverage. Station applications must use a local wired access terminal. */
public final class GsmEquipment {
    private static final ResourceLocation SWITCH = ResourceLocation.parse("kuayue:gsmr_switch");
    private static final ResourceLocation TERMINAL = ResourceLocation.parse("kuayue:gsmr_terminal");
    private static Block exchange, terminal;
    private static BlockEntityType<Terminal> type;

    private GsmEquipment() {}

    public static void register(IEventBus bus) {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) -> {
                    if (event.getServer().getTickCount() % 20 == 0)
                        GsmNetwork.get(event.getServer().overworld()).expire();
                });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.server.ServerStartedEvent event) -> {
                    for (var world : event.getServer().getAllLevels())
                        StationLinks.get(world).forEach(DeviceLinkEndpoint.Role.GSM_R_TERMINAL,
                                (pos, node) -> accessPoint(world, pos, node));
                });
        bus.addListener(
                net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent.class,
                GsmPanel::register);
        for (var id : List.of(SWITCH, TERMINAL)) {
            KuaYue.reserveClaim("minecraft:block", id);
            KuaYue.reserveClaim("minecraft:item", id);
        }
        KuaYue.reserveClaim("minecraft:block_entity_type", TERMINAL);
        bus.addListener(
                RegisterEvent.class,
                e -> {
                    e.register(
                            Registries.BLOCK,
                            r -> {
                                r.register(SWITCH, exchange = new ExchangeBlock());
                                r.register(TERMINAL, terminal = new AccessBlock());
                            });
                    e.register(
                            Registries.ITEM,
                            r -> {
                                r.register(SWITCH, new BlockItem(exchange, new Item.Properties()));
                                r.register(
                                        TERMINAL, new BlockItem(terminal, new Item.Properties()));
                            });
                    e.register(
                            Registries.BLOCK_ENTITY_TYPE,
                            r ->
                                    r.register(
                                            TERMINAL,
                                            type =
                                                    BlockEntityType.Builder.of(
                                                                    Terminal::new, terminal)
                                                            .build(null)));
                });
        bus.addListener(
                BuildCreativeModeTabContentsEvent.class,
                e -> {
                    if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                        e.accept(exchange);
                        e.accept(terminal);
                    }
                });
    }

    /** Resolve on every operation so that cutting a wire also disconnects an open application. */
    public static GsmNetwork.Port access(ServerLevel level, Workstation pc) {
        var choices = terminals(level, pc);
        return choices.size() == 1 ? choices.getFirst() : null;
    }

    /** All wired radios by permanent G number, independent of endpoint iteration order. */
    public static List<GsmNetwork.Port> terminals(ServerLevel level, Workstation pc) {
        if (pc == null || !pc.connected()) return List.of();
        var result = new TreeMap<String, GsmNetwork.Port>();
        for (var pos : pc.linkedEndpoints()) {
            GsmNetwork.Port port = null;
            if (level.hasChunkAt(pos)) {
                if (level.getBlockEntity(pos) instanceof Terminal t) port = t.port();
            } else {
                var node = StationLinks.get(level).at(pos);
                if (node != null && node.role() == DeviceLinkEndpoint.Role.GSM_R_TERMINAL)
                    port = accessPoint(level, pos, node);
            }
            if (port != null && port.attached()) result.put(port.number(), port);
        }
        return List.copyOf(result.values());
    }

    private static GsmNetwork.Port accessPoint(ServerLevel world, BlockPos pos, StationLinks.Node node) {
        var links = StationLinks.get(world);
        var network = GsmNetwork.get(world);
        var prior = network.installed(node.id(), world, pos);
        if (prior != null) return prior;
        var port = network.attach(node.id(), world, () -> pos, () -> {
            var current = links.at(pos);
            return current != null && current.role() == DeviceLinkEndpoint.Role.GSM_R_TERMINAL
                    && current.id().equals(node.id());
        }, node.channel());
        if (port != null) RadioDispatch.get(world).listen(port, desk -> {
            for (var peer : links.peers(pos)) {
                var station = links.at(peer);
                if (station.dispatch() && desk.equals(station.id())) return true;
                if (desk.equals(station.stpc()) && ServerRacks.get(world).connected(peer, station.wires())
                        .stream().anyMatch(r -> desk.equals(r.id()) && r.running("dmis"))) return true;
            }
            return false;
        });
        return port;
    }

    static boolean exchange(BlockState state) {
        return state.is(exchange);
    }

    private static final class ExchangeBlock extends Block {
        ExchangeBlock() {
            super(Properties.of().strength(3).pushReaction(PushReaction.BLOCK));
        }

        private String site(Level l, BlockPos p) {
            return l.dimension().location() + "/" + p.asLong();
        }

        @Override
        protected void onPlace(
                BlockState state, Level l, BlockPos p, BlockState old, boolean moving) {
            super.onPlace(state, l, p, old, moving);
            if (l instanceof ServerLevel server) GsmNetwork.get(server).exchange(site(l, p), true);
        }

        @Override
        protected void onRemove(
                BlockState state, Level l, BlockPos p, BlockState next, boolean moving) {
            if (!next.is(this) && l instanceof ServerLevel server)
                GsmNetwork.get(server).exchange(site(l, p), false);
            super.onRemove(state, l, p, next, moving);
        }

        @Override
        protected InteractionResult useWithoutItem(
                BlockState state, Level l, BlockPos p, Player player, BlockHitResult hit) {
            if (player instanceof ServerPlayer server) GsmPanel.open(server, p);
            return InteractionResult.sidedSuccess(l.isClientSide);
        }
    }

    private static final class AccessBlock extends Block implements EntityBlock {
        AccessBlock() {
            super(Properties.of().strength(3).pushReaction(PushReaction.BLOCK));
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos p, BlockState s) {
            return new Terminal(p, s);
        }

        @Override
        protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
            var drops = super.getDrops(state, params);
            if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof Terminal t) {
                for (var stack : drops) {
                    if (stack.is(asItem()))
                        CustomData.update(DataComponents.CUSTOM_DATA, stack, t::writeIdentity);
                }
            }
            return drops;
        }

        @Override
        public void setPlacedBy(
                Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            if (level.isClientSide || !(level.getBlockEntity(pos) instanceof Terminal t)) return;
            var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (data.hasUUID("Device")) {
                t.restoreIdentity(data);
                t.setChanged();
            }
            t.port();
        }

        @Override
        protected void onRemove(
                BlockState state, Level l, BlockPos p, BlockState next, boolean moving) {
            if (!next.is(this) && l instanceof ServerLevel server) {
                if (l.getBlockEntity(p) instanceof Terminal t) {
                    t.disconnect();
                    DeviceLinks.unlinkAll(l, p, t.links);
                }
                StationLinks.get(server).remove(p);
            }
            super.onRemove(state, l, p, next, moving);
        }

        @Override
        protected InteractionResult useWithoutItem(
                BlockState s, Level l, BlockPos p, Player player, BlockHitResult hit) {
            if (player instanceof ServerPlayer server) GsmPanel.open(server, p);
            return InteractionResult.sidedSuccess(l.isClientSide);
        }
    }

    /** One permanent G number for this terminal and all its directly connected applications. */
    public static final class Terminal extends BlockEntity implements DeviceLinkEndpoint {
        private UUID device = UUID.randomUUID();
        private final Set<BlockPos> links = new LinkedHashSet<>();
        private GsmNetwork.Port port;
        private int channel = GsmNetwork.DEFAULT;
        private boolean loadedFromNbt;

        boolean tune(int id) {
            if (port() == null || !port.tune(id)) return false;
            channel = id;
            publish();
            setChanged();
            return true;
        }

        private Terminal(BlockPos p, BlockState s) {
            super(type, p, s);
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (loadedFromNbt) port();
        }

        private void publish() {
            if (level instanceof ServerLevel server && !isRemoved())
                StationLinks.get(server).put(worldPosition,
                        new StationLinks.Node(device, linkRole(), links, null, false, channel));
        }

        private void disconnect() {
            if (port != null) {
                port.close();
                port = null;
            }
        }

        public GsmNetwork.Port port() {
            if (port != null && !port.attached()) disconnect();
            if (port == null && level instanceof ServerLevel server && !isRemoved()) {
                publish();
                port = accessPoint(server, worldPosition, StationLinks.get(server).at(worldPosition));
            }
            return port;
        }

        @Override
        public Role linkRole() {
            return Role.GSM_R_TERMINAL;
        }

        @Override
        public String linkLabel() {
            return linkRole().title + (port() == null ? "" : " G" + port.number());
        }

        @Override
        public boolean canLinkTo(DeviceLinkEndpoint other) {
            return other != null && other.linkRole() == Role.COMPUTER;
        }

        @Override
        public Collection<BlockPos> linkedPositions() {
            return List.copyOf(links);
        }

        @Override
        public boolean toggleLink(BlockPos otherPos, DeviceLinkEndpoint other) {
            if (!canLinkTo(other)) return false;
            boolean add = !links.remove(otherPos);
            if (add) links.add(otherPos.immutable());
            publish();
            setChanged();
            return add;
        }

        @Override
        public void unlink(BlockPos pos) {
            if (links.remove(pos)) {
                publish();
                setChanged();
            }
        }

        // A moved terminal keeps its identity. The old site's wiring never travels with it.
        private void writeIdentity(CompoundTag t) {
            t.putInt("Channel", channel);
            t.putUUID("Device", device);
        }

        private void restoreIdentity(CompoundTag t) {
            disconnect();
            channel = t.contains("Channel") ? t.getInt("Channel") : GsmNetwork.DEFAULT;
            if (t.hasUUID("Device")) device = t.getUUID("Device");
        }

        @Override
        protected void saveAdditional(CompoundTag t, HolderLookup.Provider registries) {
            super.saveAdditional(t, registries);
            writeIdentity(t);
            t.putLongArray("Links", links.stream().mapToLong(BlockPos::asLong).toArray());
        }

        @Override
        protected void loadAdditional(CompoundTag t, HolderLookup.Provider registries) {
            super.loadAdditional(t, registries);
            loadedFromNbt = true;
            restoreIdentity(t);
            links.clear();
            for (long raw : t.getLongArray("Links")) links.add(BlockPos.of(raw));
        }
    }
}
