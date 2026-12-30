package cn.kycraft.kuayue.interlocking.signal.turnout;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.ITrackBlock;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class TurnoutItem extends BlockItem {
    public TurnoutItem(Block block, Item.Properties p) {
        super(block, p);
    }

    public record Cycle(int amount) implements CustomPacketPayload {
        static final Type<Cycle> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:machine_direction"));

        public Type<Cycle> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent e) {
        e.registrar("1")
                .playToServer(
                        Cycle.TYPE,
                        ByteBufCodecs.VAR_INT.map(Cycle::new, Cycle::amount),
                        (packet, ctx) -> {
                            var player = ctx.player();
                            var stack = player.getMainHandItem();
                            if (!(stack.getItem() instanceof TurnoutItem)) return;
                            var sel = selection(stack, player.level());
                            if (sel == null) return;
                            if (sel.count() == 1) {
                                var graph = Create.RAILWAYS.getGraph(player.level(), sel.site());
                                var fan = graph == null ? null : SwitchGeometry.find(graph, sel.site());
                                if (fan == null || !DoubleSlip.matches(player.level(), graph, fan)) return;
                                var other = SwitchGeometry.find(graph, fan.stem());
                                if (other != null) select(stack, player, Selection.of(other, graph, 0), 0);
                                return;
                            }
                            select(
                                    stack,
                                    player,
                                    sel,
                                    Math.floorMod(
                                            sel.slot() + Integer.signum(packet.amount()),
                                            sel.count()));
                        });
    }

    record Selection(
            TrackNodeLocation site, Vec3 axis, int slot, int count, int normal, Vec3[] tips, long[] sites) {
        static Selection of(SwitchGeometry f, TrackGraph graph, int slot) {
            var edges = graph.getConnectionsFrom(graph.locateNode(f.site()));
            var tips = new Vec3[f.count() + 1];
            for (int i = 0; i < tips.length; i++) {
                var e = edges.get(graph.locateNode(f.exits().get(i)));
                double t = Math.min(.86, 5 / e.getLength());
                tips[i] = e.getPosition(graph, t);
            }
            return new Selection(f.site(), f.axis(), slot, f.count(), f.normal(), tips, new long[0]);
        }

        Selection withNormal(int exit) {
            return new Selection(site, axis, slot, count, exit, tips, sites);
        }

        void write(CompoundTag t) {
            var d = new DimensionPalette();
            t.put("Fork", site.write(d));
            d.write(t);
            t.putInt("Direction", slot);
            t.putInt("Pairs", count);
            t.putInt("Normal", normal);
            t.putDouble("X", axis.x);
            t.putDouble("Z", axis.z);
            for (int i = 0; i <= count; i++) {
                t.putDouble("x" + i, tips[i].x);
                t.putDouble("z" + i, tips[i].z);
            }
        }

        static Selection read(CompoundTag t) {
            if (!t.contains("Fork")) return null;
            var site = TrackNodeLocation.read(t.getCompound("Fork"), DimensionPalette.read(t));
            int count = t.getInt("Pairs"), slot = t.getInt("Direction");
            if (count < 1 || count > SwitchGeometry.MAX_DRIVES || slot < 0 || slot >= count)
                return null;
            Vec3[] tips = new Vec3[count + 1];
            for (int i = 0; i <= count; i++)
                tips[i] =
                        new Vec3(t.getDouble("x" + i), site.getLocation().y, t.getDouble("z" + i));
            return new Selection(
                    site,
                    new Vec3(t.getDouble("X"), 0, t.getDouble("Z")),
                    slot,
                    count,
                    t.getInt("Normal"),
                    tips, t.getLongArray("Sites"));
        }
    }

    static Selection selection(ItemStack stack, Level l) {
        var c = stack.get(DataComponents.CUSTOM_DATA);
        var sel = c == null ? null : Selection.read(c.copyTag().getCompound("Turnout"));
        return sel != null && sel.site.dimension.equals(l.dimension()) ? sel : null;
    }

    static void select(ItemStack stack, Player p, Selection base, int slot) {
        var n = new CompoundTag();
        String role = null;
        if (base != null) {
            var graph = Create.RAILWAYS.getGraph(p.level(), base.site);
            var fan = graph == null ? null : SwitchGeometry.find(graph, base.site);
            if (fan == null || fan.count() != base.count || fan.normal() != base.normal
                    || !fan.axis().equals(base.axis)) {
                fail(p, "道岔已变化，请重新选轨");
                return;
            }
            if (DoubleSlip.matches(p.level(), graph, fan))
                role = DoubleSlip.switchDrive(graph, fan) != null ? "心轨机" : "尖轨机";
            var selected = Selection.of(fan, graph, slot);
            selected.write(n);
            n.putLongArray("Sites", DoubleSlip.positions(p.level(), graph, fan, slot).stream()
                    .mapToLong(BlockPos::asLong).toArray());
        }
        CustomData.update(
                DataComponents.CUSTOM_DATA,
                stack,
                t -> {
                    if (base == null) t.remove("Turnout");
                    else t.put("Turnout", n);
                });
        if (base != null) {
            if (role != null) {
                var hint = n.getLongArray("Sites").length == 0 ? "本端已装齐" : "右键安装" + role;
                p.displayClientMessage(Component.literal("复式交分道岔　" + hint
                        + "　切换转辙机方向键 + 滚轮切换两端"), true);
                return;
            }
            String label = SwitchGeometry.driveLabel(slot, base.count, base.normal);
            p.displayClientMessage(
                    Component.literal(
                            "转辙机组　" + label + "　右键安装" + (base.count > 1 ? "　切换转辙机方向键 + 滚轮" : "")),
                    true);
        }
    }

    private static InteractionResult fail(Player p, String text) {
        p.displayClientMessage(Component.literal(text), true);
        return InteractionResult.FAIL;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext ctx) {
        var player = ctx.getPlayer();
        if (player == null) return InteractionResult.FAIL;
        var level = ctx.getLevel();
        if (level.isClientSide) return InteractionResult.SUCCESS;
        var clicked = ctx.getClickedPos();
        if (player.isShiftKeyDown()) {
            select(stack, player, null, 0);
            return InteractionResult.SUCCESS;
        }
        if (level.getBlockEntity(clicked) instanceof LogicalTurnoutBlockEntity be
                && be.selection != null) {
            select(stack, player, be.selection, be.selection.slot());
            return InteractionResult.SUCCESS;
        }
        if (level.getBlockState(clicked).getBlock() instanceof ITrackBlock) {
            double best = 49;
            Selection nearest = null;
            for (var graph : Create.RAILWAYS.trackNetworks.values())
                for (var node : graph.getNodes()) {
                    if (!node.dimension.equals(level.dimension())) continue;
                    double dist = node.getLocation().distanceToSqr(ctx.getClickLocation());
                    if (dist >= best) continue;
                    var fan = SwitchGeometry.find(graph, node);
                    if (fan == null) continue;
                    var rel = ctx.getClickLocation().subtract(node.getLocation());
                    if (Math.abs(rel.cross(fan.axis()).y) > .9 || rel.dot(fan.axis()) > 1.6)
                        continue;
                    best = dist;
                    nearest = Selection.of(fan, graph, 0);
                }
            if (nearest == null) return fail(player, "请右键岔尖前的基本轨");
            select(stack, player, nearest, 0);
            return InteractionResult.SUCCESS;
        }
        var target = selection(stack, level);
        if (target == null) return fail(player, "请先选择基本轨或组内转辙机");
        var context = new BlockPlaceContext(ctx);
        var pos = context.getClickedPos();
        var graph = Create.RAILWAYS.getGraph(level, target.site);
        var shape = graph == null ? null : SwitchGeometry.find(graph, target.site);
        if (shape == null
                || shape.count() != target.count
                || shape.normal() != target.normal
                || !shape.axis().equals(target.axis)) return fail(player, "道岔已变化，请重新选轨");
        // Never authorise a placement from the preview stored on the held item.
        if (!DoubleSlip.positions(level, graph, shape, target.slot).contains(pos))
            return fail(player, "请在与基本轨同高的高亮机位安装");
        var reason = LogicalTurnoutBlockEntity.check(level, graph, shape, target.slot, pos);
        if (!reason.isEmpty()) return fail(player, reason);
        var result = super.place(context);
        if (result.consumesAction()
                && level.getBlockEntity(pos) instanceof LogicalTurnoutBlockEntity be) {
            be.attach(graph, shape, target.slot);
            select(stack, player, null, 0);
            player.displayClientMessage(
                    Component.literal((be.slip ? "复式交分道岔" : shape.label(target.slot))
                            + "　" + be.role()), true);
        }
        return result;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        return InteractionResult.FAIL;
    }
}
