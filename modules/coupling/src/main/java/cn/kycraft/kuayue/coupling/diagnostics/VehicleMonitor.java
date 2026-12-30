package cn.kycraft.kuayue.coupling.diagnostics;

import cn.kycraft.kuayue.coupling.air.CarriageAir;
import cn.kycraft.kuayue.coupling.attachment.*;
import cn.kycraft.kuayue.coupling.diagnostics.VehiclePackets.*;
import cn.kycraft.kuayue.spi.ui.ClientUiHooks;
import cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers;
import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.security.*;
import cn.kycraft.lattice.create.interaction.*;

import com.lowdragmc.lowdraglib2.gui.factory.*;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.math.Size;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.*;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

public final class VehicleMonitor implements PlayerUIMenuType.PlayerUIHolder {
    public static final ResourceLocation ID = ResourceLocation.parse("kuayue:vehicle_tester");
    /** These stationary blocks handle the shared tester through normal block interaction. */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> TESTER_TARGETS =
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,
                    ResourceLocation.parse("kuayue:tester_targets"));
    public static final int WIDTH = 496, HEIGHT = 236;
    private final Player owner;
    private BlockPos anchor;
    private int entity = -1;
    private UUID vehicle;
    private CarriageDeviceManager car;
    private final List<Runnable> stop = new ArrayList<>();
    private final ArrayDeque<Event> pending = new ArrayDeque<>();
    private final Map<ResourceLocation, VehicleBus.Sample> samples = new LinkedHashMap<>();
    private final Map<ResourceLocation, ArrayDeque<Event>> history = new HashMap<>();
    private Update last;

    private VehicleMonitor(Player owner) {
        this.owner = owner;
    }

    public static void register(IEventBus bus) {
        bus.addListener(VehiclePackets::register);
        bus.addListener(
                (FMLCommonSetupEvent event) ->
                        event.enqueueWork(
                                () -> {
                                    PlayerUIMenuType.register(ID, VehicleMonitor::new);
                                    VehicleBus.types();
                                }));
        NeoForge.EVENT_BUS.addListener(VehicleMonitor::tick);
        NeoForge.EVENT_BUS.addListener(VehicleMonitor::closed);
        NeoForge.EVENT_BUS.addListener(VehicleMonitor::useBlock);
    }

    private static boolean holding(Player player) {
        return player.isAlive()
                && !player.isSpectator()
                && player.getMainHandItem().is(EndFittings.TESTER.get());
    }

    public record Target(int entity, BlockPos pos) {}

    public static Target pick(Player player) {
        var socket = SocketHit.pick(player, 1);
        if (socket != null) return new Target(socket.entity().getId(), socket.fitting().pos());
        double reach = player.blockInteractionRange() + 3;
        var hit =
                CarriagePartPicker.<BlockPos>pick(
                        player,
                        1,
                        (e, c, ray) -> {
                            var level = new ContraptionBlockView(c, player.level());
                            for (var entry : c.getBlocks().values()) {
                                var pos = entry.pos();
                                if (pos.distToCenterSqr(ray.origin()) > reach * reach) continue;
                                var state = entry.state();
                                var shape =
                                        ContraptionInteractionShapes.shape(
                                                state,
                                                c,
                                                player.level(),
                                                pos,
                                                () -> state.getShape(level, pos));
                                if (shape.isEmpty()) continue;
                                shape.forAllBoxes(
                                        (a, b, d, x, y, z) ->
                                                ray.box(
                                                        pos,
                                                        pos,
                                                        new AABB(a, b, d, x, y, z).move(pos)));
                            }
                        });
        return hit == null ? null : new Target(hit.entity().getId(), hit.owner());
    }

    static void inspectTrain(ServerPlayer player) {
        if (!holding(player) || player.containerMenu != player.inventoryMenu) return;
        var hit = pick(player);
        if (hit == null
                || !(player.level().getEntity(hit.entity)
                        instanceof CarriageContraptionEntity entity)) return;
        var found = TrainDeviceManager.getManager(entity, hit.pos);
        if (found == null) return;
        var menu = new VehicleMonitor(player);
        menu.anchor = hit.pos;
        menu.entity = hit.entity;
        menu.car = found.getFirst().carriage(found.getSecond());
        menu.vehicle = menu.car.id();
        menu.open(player);
    }

    /** Sable translates native block clicks to the moving plot, including ordinary hull blocks. */
    private static void useBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !holding(event.getEntity())) return;
        if (event.getLevel().getBlockState(event.getPos()).is(TESTER_TARGETS)) return;
        event.setUseBlock(net.neoforged.neoforge.common.util.TriState.FALSE);
        if (!(event.getEntity() instanceof ServerPlayer player)
                || player.containerMenu != player.inventoryMenu) return;
        var pos = event.getPos();
        var hit = ExternalTrainCarriers.inspect(player.serverLevel(), pos);
        if (hit == null
                || player.getEyePosition().distanceTo(hit.worldPosition())
                        > player.blockInteractionRange() + 1
                || player.level().getBlockState(pos).isAir()) return;
        var menu = new VehicleMonitor(player);
        menu.anchor = pos.immutable();
        menu.vehicle = hit.id();
        menu.car = hit.devices();
        menu.open(player);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private void open(ServerPlayer player) {
        if (!isStillValid(player)) return;
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inv, p) ->
                                new ModularUIContainerMenu(
                                        LDMenuTypes.PLAYER_UI.get(), id, inv, this),
                        Component.translatable("item.kuayue.vehicle_tester")),
                buf -> buf.writeResourceLocation(ID));
        if (car != null
                && player.containerMenu instanceof ModularUIContainerMenu m
                && m.uiHolder == this) {
            for (var type : VehicleBus.types()) {
                var bus = type.eventBus(car);
                if (bus != null)
                    stop.add(
                            bus.observe(
                                    t -> {
                                        if (pending.size() >= 96) pending.removeFirst();
                                        pending.add(
                                                new Event(
                                                        type.id,
                                                        t.delivered(),
                                                        t.sequence(),
                                                        t.source(),
                                                        t.type(),
                                                        summary(t.payload())));
                                    }));
            }
        }
    }

    private static String summary(Object value) {
        return switch (value) {
            case CarriageEventBus.Readout r -> r.readout();
            case TrainInputEvents.Speed s ->
                    String.format(Locale.ROOT, "%.2f km/h", s.metersPerSecond() * 3.6);
            case TrainInputEvents.SourceValidity v ->
                    v.valid() ? "有效" : Objects.toString(v.reason(), "无效").replace("本tick", "本周期");
            case TrainInputEvents.JointLevel j -> j.high() ? "高电平" : "低电平";
            case TrainInputEvents.JointPassage j -> j.direction() > 0 ? "正向" : "反向";
            case TrainInputEvents.TrackCodes c ->
                    c.forward().isEmpty() && c.reverse().isEmpty()
                            ? "双端掉码"
                            : codes(c.forward()) + " / " + codes(c.reverse());
            case TrainInputEvents.Signal s -> !s.valid() ? "无效" : s.red() ? "红灯" : "非红灯";
            case CarriageAir.Reading a ->
                    String.format(
                            Locale.ROOT, "列%.0f 总%.0f 缸%.0f", a.train(), a.main(), a.cylinder());
            case String s -> s;
            case Number n -> n.toString();
            case Boolean b -> b ? "1" : "0";
            default -> value.getClass().getSimpleName();
        };
    }

    private static String codes(Map<String, String> codes) {
        return codes.isEmpty() ? "掉码" : String.join(" ", codes.values());
    }

    public boolean isStillValid(Player p) {
        if (p.level().isClientSide) return true;
        if (p != owner || !(p instanceof ServerPlayer sp) || !holding(p) || anchor == null)
            return false;
        if (entity < 0) {
            var hit = ExternalTrainCarriers.inspect(sp.serverLevel(), anchor);
            return hit != null
                    && vehicle.equals(hit.id())
                    && hit.devices() == car
                    && p.distanceToSqr(hit.worldPosition()) <= 64
                    && !p.level().getBlockState(anchor).isAir();
        }
        if (!(p.level().getEntity(entity) instanceof CarriageContraptionEntity c)
                || c.isRemoved()
                || c.getContraption() == null
                || !c.getContraption().getBlocks().containsKey(anchor)
                || p.distanceToSqr(c.toGlobalVector(anchor.getCenter(), 1)) > 64) return false;
        var found = TrainDeviceManager.getManager(c, anchor);
        return found != null
                && vehicle.equals(found.getSecond().carriageId())
                && found.getFirst().findCarriage(vehicle) == car;
    }

    private static void closed(PlayerContainerEvent.Close event) {
        if (event.getContainer() instanceof ModularUIContainerMenu m
                && m.uiHolder instanceof VehicleMonitor vm) {
            vm.stop.forEach(Runnable::run);
            vm.stop.clear();
        }
    }

    private static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p
                && p.containerMenu instanceof ModularUIContainerMenu m
                && m.uiHolder instanceof VehicleMonitor vm) {
            if (!vm.isStillValid(p)) {
                p.closeContainer();
                return;
            }
            if (vm.last == null || p.tickCount % 4 == 0) vm.publish(p, m.containerId);
        }
    }

    private void publish(ServerPlayer player, int menu) {
        var changes = new ArrayList<VehicleBus.Sample>();
        var removed = new LinkedHashSet<>(samples.keySet());
        if (car != null)
            for (var type : VehicleBus.types()) {
                var sample = type.sample(car);
                if (sample == null) continue;
                removed.remove(type.id);
                if (!sample.equals(samples.put(type.id, sample))) changes.add(sample);
            }
        removed.forEach(samples::remove);
        var train = car == null ? null : car.getTrain();
        String name = train == null || train.name == null ? "" : train.name.getString();
        int index = car == null ? 0 : car.index(),
                count = train == null ? 0 : train.carriages.size();
        if (last != null
                && pending.isEmpty()
                && changes.isEmpty()
                && removed.isEmpty()
                && last.index() == index
                && last.count() == count
                && last.train().equals(name)) return;
        last =
                new Update(
                        menu,
                        car == null ? vehicle : car.id(),
                        index,
                        count,
                        entity < 0,
                        name,
                        List.copyOf(removed),
                        changes,
                        List.copyOf(pending));
        pending.clear();
        PacketDistributor.sendToPlayer(player, last);
    }

    public Update header() {
        return last;
    }

    public VehicleBus.Sample sample(VehicleBus bus) {
        return samples.get(bus.id);
    }

    public List<Event> events(VehicleBus bus) {
        var rows = history.get(bus.id);
        return rows == null ? List.of() : List.copyOf(rows);
    }

    void accept(Update next) {
        last = next;
        next.removed()
                .forEach(
                        id -> {
                            samples.remove(id);
                            history.remove(id);
                        });
        for (var data : next.changed()) samples.put(data.id(), data);
        for (var event : next.events()) {
            var rows = history.computeIfAbsent(event.bus(), k -> new ArrayDeque<>());
            rows.addFirst(event);
            if (rows.size() > 160) rows.removeLast();
        }
    }

    public ModularUI createUI(Player p) {
        return ClientUiHooks.create(
                this,
                p,
                () ->
                        ModularUI.of(
                                UI.of(
                                        new UIElement().layout(l -> l.width(WIDTH).height(HEIGHT)),
                                        List.of(),
                                        s -> Size.of(WIDTH, HEIGHT)),
                                p));
    }
}
