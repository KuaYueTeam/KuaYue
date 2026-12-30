package cn.kycraft.kuayue.interlocking.design;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;

import cn.kycraft.lattice.core.saved.ExternalNbtView;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

final class RelayMenu implements PlayerUIMenuType.PlayerUIHolder {
    static final ResourceLocation ID = RelayEquipment.id("relay_drawing");
    static final UUID KEY = new UUID(0, 23);
    static final ExternalNbtView<CompoundTag> VIEW = new ExternalNbtView<>(ID, (t, r) -> t);
    enum Mode {
        PLAN, DESK, FRAME, TESTER;

        boolean paper() { return this == PLAN || this == DESK; }
        boolean accepts(String key) {
            return key.isEmpty() || (!paper() && key.equals("?"))
                    || (this == FRAME && key.length() > 1 && (key.startsWith("+") || key.startsWith("-")));
        }
    }

    private RelayPlant plant;
    private Mode mode;
    private boolean following;
    private InteractionHand hand;
    private BlockPos position;
    private RelayPlant.Unit unit;

    RelayMenu(Player p) {
        if (p.level().isClientSide) VIEW.clear();
    }

    static void paper(ServerPlayer p, InteractionHand hand) {
        var stack = p.getItemInHand(hand);
        var plant = RelayWorld.get(p.serverLevel()).resolve(RelayEquipment.read(stack, "Station"));
        if (plant == null) {
            RelayEquipment.tell(p, "当前世界没有这份图纸");
            return;
        }
        open(p, plant, stack.is(RelayEquipment.desk) ? Mode.DESK : Mode.PLAN, hand, null);
    }

    static void inspect(ServerPlayer p, BlockPos pos, InteractionHand hand) {
        var plant = RelayWorld.get(p.serverLevel()).at(pos);
        if (plant == null) {
            RelayEquipment.tell(p, "此处未装机");
            return;
        }
        open(p, plant, Mode.TESTER, hand, pos);
    }

    static void frame(ServerPlayer p, BlockPos pos) {
        var plant = RelayWorld.get(p.serverLevel()).at(pos);
        if (plant != null) open(p, plant, Mode.FRAME, null, pos);
    }

    private static void open(ServerPlayer p, RelayPlant plant, Mode mode, InteractionHand hand, BlockPos pos) {
        var menu = new RelayMenu(p);
        menu.plant = plant;
        menu.mode = mode;
        menu.hand = hand;
        if (pos != null) {
            menu.position = pos.immutable();
            menu.unit = plant.tiles.get(pos);
        }
        if (!menu.isStillValid(p)) return;
        p.openMenu(
                new net.minecraft.world.SimpleMenuProvider(
                        (i, inv, pl) ->
                                new ModularUIContainerMenu(
                                        com.lowdragmc.lowdraglib2.gui.factory.LDMenuTypes.PLAYER_UI
                                                .get(),
                                        i,
                                        inv,
                                        menu),
                        Component.literal("6502 电气集中联锁")),
                buf -> buf.writeResourceLocation(ID));
    }

    @Override
    public boolean isStillValid(Player p) {
        if (!p.isAlive()) return false;
        if (!(p instanceof ServerPlayer server)) return true;
        var level = server.serverLevel();
        if (mode == null || !level.dimension().location().toString().equals(plant.dimension)) return false;
        if (mode.paper()) {
            var paper = p.getItemInHand(hand);
            return paper.is(mode == Mode.DESK ? RelayEquipment.desk : RelayEquipment.indoor)
                    && plant.id.equals(RelayEquipment.read(paper, "Station"));
        }
        return unit != null && level.hasChunkAt(position)
                && p.distanceToSqr(position.getCenter()) < 100
                && level.getBlockState(position).is(RelayEquipment.blocks.get(unit.kind()))
                && RelayWorld.get(level).plants.get(plant.id) == plant
                && plant.tiles.get(position) == unit && plant.units.get(unit.id()) == unit
                && (mode == Mode.FRAME ? unit.kind() == RelayPlant.Kind.FRAME
                        : p.getItemInHand(hand).is(RelayEquipment.TESTERS));
    }

    @Override
    public ModularUI createUI(Player p) {
        return cn.kycraft.kuayue.spi.ui.ClientUiHooks.create(
                this, p, () -> ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p));
    }

    record Action(int menu, String key) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(ID);

        public Type<Action> type() {
            return TYPE;
        }
    }

    static void request(Player p, String key) {
        PacketDistributor.sendToServer(new Action(p.containerMenu.containerId, key));
    }

    static void register(RegisterPayloadHandlersEvent e) {
        e.registrar("1")
                .playToServer(
                        Action.TYPE,
                        StreamCodec.of(
                                (b, r) -> {
                                    b.writeVarInt(r.menu);
                                    b.writeUtf(r.key, 96);
                                },
                                b -> new Action(b.readVarInt(), b.readUtf(96))),
                        (r, c) ->
                                c.enqueueWork(
                                        () -> {
                                            if (c.player() instanceof ServerPlayer p) {
                                                var reply = dispatch(p, r);
                                                if (reply != null) VIEW.send(p, r.menu, KEY, reply);
                                            }
                                        }));
    }

    static CompoundTag dispatch(ServerPlayer p, Action request) {
        if (!(p.containerMenu instanceof ModularUIContainerMenu menu)
                || menu.containerId != request.menu || !(menu.uiHolder instanceof RelayMenu view)
                || !view.isStillValid(p) || !view.mode.accepts(request.key)) return null;
        return view.handle(p, request);
    }

    // Wait for the client to confirm it decoded the drawing. Otherwise a fast relay change
    // could replace the initial, potentially multi-part drawing in the menu's document slot.
    static void indications(ServerPlayer p, long now) {
        if (!(p.containerMenu instanceof ModularUIContainerMenu menu)
                || !(menu.uiHolder instanceof RelayMenu view) || !view.following
                || !view.plant.indicationsChanged(now) || !view.isStillValid(p)) return;
        var reply = new CompoundTag();
        view.status(reply);
        VIEW.send(p, menu.containerId, KEY, reply);
    }

    private CompoundTag handle(ServerPlayer p, Action a) {
        following = mode == Mode.TESTER && a.key.equals("?");
        var reply = new CompoundTag();
        if (a.key.isEmpty()) {
            reply.put("Design", plant.plan.source());
            reply.put("Definition", RelayPlanCodec.encode(plant.plan));
            reply.putString("Name", plant.name);
            reply.putString("Mode", mode.name().toLowerCase(Locale.ROOT));
            if (mode.paper()) return reply;
            if (mode == Mode.TESTER && unit.kind() == RelayPlant.Kind.DESK)
                reply.putInt("Board", unit.number());
        } else if (mode == Mode.FRAME && !a.key.equals("?")) {
            var frame = unit.id();
            String key = a.key.substring(1);
            var world = RelayWorld.get(p.serverLevel());
            if (p.isSpectator()) {
                reply.putString("Operation", "旁观者只读");
            } else if (!plant.plan.terminals.contains(key)) {
                reply.putString("Operation", "端子已变更，请重新选择");
            } else if (a.key.startsWith("-") && frame.equals(plant.bindings.get(key))) {
                plant.unbind(key);
                world.setDirty();
                reply.putString("Operation", "已解除绑定 " + plant.plan.name(key));
            } else if (a.key.startsWith("+") && !plant.bindings.containsKey(key)) {
                var level = p.serverLevel();
                var snapshot = FieldControl.refresh(level, level.getGameTime());
                var proposed = new LinkedHashSet<>(plant.bindings.keySet());
                proposed.add(key);
                var next = plant.field.proposal(snapshot.index(), proposed);
                plant.bind(plant.units.get(frame), key);
                world.control.reconcile(List.of(next));
                world.setDirty();
                reply.putString("Operation", "已绑定 " + plant.plan.name(key));
            } else {
                reply.putString("Operation", "绑定已变更，请核对");
            }
        }
        if (mode == Mode.FRAME && plant.field.rescan && !plant.bindings.isEmpty())
            FieldControl.refresh(p.serverLevel(), p.serverLevel().getGameTime());
        status(reply);
        return reply;
    }

    // Each refresh can supersede an earlier asynchronous transfer. Keep wiring,
    // warnings and indications together, without retransmitting the project.
    private void status(CompoundTag reply) {
        var frame = mode == Mode.FRAME ? unit.id() : null;
        var status = new CompoundTag();
        plant.bindings.forEach(
                (k, v) ->
                        status.putInt(
                                k,
                                (plant.field.missing.contains(k) ? -1 : 1)
                                        * (v.equals(frame) ? 1 : 2)));
        reply.put("Status", status);
        if (mode == Mode.TESTER) indications(reply);
        var alarms = new ArrayList<String>();
        if (!plant.sim.fault.isEmpty()) alarms.add(plant.sim.fault);
        plant.field.control.conflict().ifPresent(key -> alarms.add("现场输出冲突 " + plant.plan.name(key)));
        plant.field.control.duplicate().ifPresent(key -> alarms.add("重复接线，仍在运行 " + plant.plan.name(key)));
        reply.putString("Error", String.join(" · ", alarms));
    }

    private void indications(CompoundTag reply) {
        reply.putLongArray("Installed", plant.sim.installed.toLongArray());
        reply.putLongArray("Up", plant.sim.up.toLongArray());
        var panels = new CompoundTag();
        for (var desk : plant.units.values()) {
            if (desk.kind() != RelayPlant.Kind.DESK) continue;
            var lights = new CompoundTag();
            var starts = new CompoundTag();
            plant.lights(desk).forEach((id, level) -> {
                lights.putInt(id, level);
                if (level == 2) starts.putLong(id, plant.flashStart(desk, id));
            });
            var panel = new CompoundTag();
            panel.put("Levels", lights);
            panel.put("Starts", starts);
            panels.put(Integer.toString(desk.number()), panel);
        }
        reply.put("Panels", panels);
    }
}
