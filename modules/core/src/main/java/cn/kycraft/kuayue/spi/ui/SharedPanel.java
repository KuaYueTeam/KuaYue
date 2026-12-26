package cn.kycraft.kuayue.spi.ui;

import cn.kycraft.kuayue.storage.Workstation;
import cn.kycraft.lattice.core.ui.SharedAttachment;
import cn.kycraft.lattice.core.ui.SharedFields;
import cn.kycraft.lattice.core.ui.SharedFrames;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.*;

/** Application presentation channel for the computer's custom-drawn panels. */
public final class SharedPanel {
    /** A separate attachment for every open menu, backed by the program's volatile state. */
    public interface Holder {
        /** Return this menu's stable attachment. */
        SharedPanel panel();
    }

    private final SharedFields state;
    private final SharedAttachment attachment = new SharedAttachment();
    private final SharedFrames.Receiver incoming = new SharedFrames.Receiver(160 << 10, 256L << 10);
    private long sent = -1, revision = -1, ack, pending;
    private UUID token;
    private CompoundTag latest = new CompoundTag(), queue = new CompoundTag();
    private int menu;

    /** Pass the physical program host on the server, null for the client menu factory. */
    public SharedPanel(Workstation pc) {
        state = pc == null ? null : pc.shared(SharedFields.class, SharedFields::new);
    }

    private record Frame(int menu, UUID token, long key, long revision, CompoundTag part)
            implements CustomPacketPayload {
        static final Type<Frame> TYPE = new Type<>(ResourceLocation.parse("kuayue:program_view"));
        public Type<Frame> type() { return TYPE; }
    }

    private static SharedPanel find(Player player, int id) {
        return player.containerMenu instanceof ModularUIContainerMenu m && m.containerId == id
                && m.uiHolder instanceof Holder holder && m.stillValid(player) ? holder.panel() : null;
    }

    /** Install ordered presentation patches and authoritative views on the mod network. */
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playBidirectional(Frame.TYPE, StreamCodec.of(
                (b, v) -> {
                    b.writeVarInt(v.menu);
                    b.writeUUID(v.token);
                    b.writeVarLong(v.key);
                    b.writeVarLong(v.revision);
                    b.writeNbt(v.part);
                },
                (RegistryFriendlyByteBuf b) -> new Frame(b.readVarInt(), b.readUUID(), b.readVarLong(),
                        b.readVarLong(), Objects.requireNonNull(b.readNbt()))), (v, c) -> {
            var panel = find(c.player(), v.menu);
            if (panel == null) return;
            if (c.player() instanceof ServerPlayer) {
                if (panel.state == null || !panel.attachment.id().equals(v.token)) return;
                var data = panel.decode(v.part);
                if (data == null || !panel.attachment.consume(v.token, v.key)) return;
                panel.state.apply(data);
                panel.ack = v.key;
                panel.sent = -1;
            } else {
                if (panel.token != null && !panel.token.equals(v.token)) return;
                var data = panel.decode(v.part);
                if (data == null || panel.revision > v.revision) return;
                panel.menu = v.menu;
                panel.token = v.token;
                panel.latest = data;
                panel.revision = v.revision;
                if (panel.pending == v.key) panel.pending = 0;
                panel.send();
            }
        });
    }

    /** Publish a full first view and changes on the server's player tick. */
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)
                || !(p.containerMenu instanceof ModularUIContainerMenu m)
                || !(m.uiHolder instanceof Holder holder)) return;
        var panel = holder.panel();
        if (panel.state == null || panel.sent == panel.state.revision() || !m.stillValid(p)) return;
        panel.sent = panel.state.revision();
        SharedFrames.encode(panel.state.snapshot()).send(part -> PacketDistributor.sendToPlayer(p,
                new Frame(m.containerId, panel.attachment.id(), panel.ack, panel.sent, part)));
    }

    private CompoundTag decode(CompoundTag part) {
        try { return incoming.accept(part); }
        catch (java.io.IOException | IllegalArgumentException e) { incoming.reset(); return null; }
    }

    private void send() {
        if (pending != 0 || queue.isEmpty() || token == null) return;
        pending = SharedAttachment.requestKey();
        SharedFrames.encode(queue).send(part ->
                PacketDistributor.sendToServer(new Frame(menu, token, pending, revision, part)));
        queue = new CompoundTag();
    }

    /**
     * Bind a custom canvas to its menu. Read presentation values and restore without running actions.
     * Register this after the canvas handlers. LDLib runs the most recently registered
     * capture listener first, and a keyboard handler may stop immediate propagation.
     * @return a callback to mark an asynchronous local edit (for example a completed save)
     *         for the same comparison that follows mouse and keyboard events
     */
    public static Runnable bind(Player owner, UIElement root, BooleanSupplier ready,
            Supplier<CompoundTag> capture, Consumer<CompoundTag> restore) {
        var binding = new Object() {
            boolean edited, dragging;
            long shown = -1;
            CompoundTag base;
            void update() {
                if (!(owner.containerMenu instanceof ModularUIContainerMenu m)
                        || !(m.uiHolder instanceof Holder host) || !ready.getAsBoolean()) {
                    base = null;
                    edited = dragging = false;
                    shown = -1;
                    return;
                }
                var panel = host.panel();
                if (edited && base != null) {
                    var now = capture.get();
                    panel.queue.merge(SharedFields.changes(base, now));
                    base = now;
                    panel.send();
                }
                edited = false;
                if (panel.pending == 0 && panel.queue.isEmpty() && panel.revision != shown) {
                    shown = panel.revision;
                    base = capture.get();
                    // A menu may contain independent canvases. An echo or another canvas's
                    // changes must not disturb the active editor's caret, focus or local drag.
                    if (base.getAllKeys().stream().anyMatch(k -> panel.latest.contains(k)
                            && !Objects.equals(base.get(k), panel.latest.get(k)))) {
                        restore.accept(base.merge(panel.latest));
                        base = capture.get();
                    }
                } else if (base == null) base = capture.get();
            }
        };
        for (var event : List.of(UIEvents.MOUSE_DOWN, UIEvents.MOUSE_UP, UIEvents.MOUSE_WHEEL,
                UIEvents.KEY_DOWN, UIEvents.CHAR_TYPED, UIEvents.DRAG_SOURCE_UPDATE))
            root.addEventListener(event, e -> binding.edited = true, true);
        root.addEventListener(UIEvents.MOUSE_DOWN, e -> binding.dragging = true, true);
        root.addEventListener(UIEvents.MOUSE_UP, e -> binding.dragging = false, true);
        root.addEventListener(UIEvents.MOUSE_MOVE, e -> { if (binding.dragging) binding.edited = true; }, true);
        root.addEventListener(UIEvents.TICK, e -> binding.update());
        return () -> binding.edited = true;
    }
}
