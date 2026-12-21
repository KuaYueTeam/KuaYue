package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.kuayue.interlocking.signal.entry.StationEntry;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.*;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

public final class SurveyPaper extends cn.kycraft.lattice.core.saved.ExternalSaveItem {
    public SurveyPaper(Properties properties) {
        super(properties.stacksTo(1));
    }

    public static boolean isSheet(ItemStack stack) {
        return stack.is(SignalModule.STATION_PLAN.getEntry());
    }

    @Override
    public Component getName(ItemStack stack) {
        var doc = PaperArchive.get(stack);
        if (doc == null) return super.getName(stack);
        var sheet = new StationSheet(doc.sheet);
        var name = sheet.isStation() ? sheet.name() : sheet.document.name;
        return name.isBlank()
                ? super.getName(stack)
                : Component.translatable(getDescriptionId()).append(" · " + name);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(
            Level level, Player player, InteractionHand hand) {
        var item = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(item);
        if (player instanceof ServerPlayer server) {
            if (isSheet(item)) apply(server, null, null);
            else open(server, item, false);
        }
        return InteractionResultHolder.sidedSuccess(item, level.isClientSide);
    }

    private static void open(ServerPlayer player, ItemStack item, boolean desk) {
        if (!available(player, item)) return;
        PlayerUIMenuType.openUI(
                player, desk ? PaperMenu.DESK : isSheet(item) ? PaperMenu.PLAN : PaperMenu.ATLAS);
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack item, UseOnContext ctx) {
        if (ctx.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!isSheet(item)) {
            if (!ctx.getLevel().getBlockState(ctx.getClickedPos()).is(Blocks.CARTOGRAPHY_TABLE))
                return InteractionResult.PASS;
            if (ctx.getPlayer() instanceof ServerPlayer server && available(server, item))
                PlayerUIMenuType.openUI(server, PaperMenu.PRINT);
            return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
        }
        var level = ctx.getLevel();
        var pos = ctx.getClickedPos();
        if (ctx.getPlayer() instanceof ServerPlayer player) apply(player, pos, null);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    static boolean available(ServerPlayer player, ItemStack item) {
        if (PaperArchive.id(item) == null || PaperArchive.get(item) != null) return true;
        player.displayClientMessage(
                Component.literal("图纸档案缺失或无法读取 · " + PaperArchive.id(item)), false);
        return false;
    }

    static void apply(ServerPlayer player, BlockPos pos, BezierTrackPointLocation curve) {
        var level = player.serverLevel();
        var stack = player.getMainHandItem();
        if (!isSheet(stack) || !available(player, stack)) return;
        var session = StockSurvey.get(player);
        if (session.action(player)) return;
        if (session.tool == SurveyToolState.Tool.VIEW) {
            open(
                    player,
                    stack,
                    pos != null
                            && level.hasChunkAt(pos)
                            && player.canInteractWithBlock(pos, 0)
                            && level.getBlockState(pos).is(Blocks.CARTOGRAPHY_TABLE));
            return;
        }
        if (pos == null
                || !level.hasChunkAt(pos)
                || !level.mayInteract(player, pos)
                || curve == null && !player.canInteractWithBlock(pos, 0)) return;
        var state = level.getBlockState(pos);
        var be = level.getBlockEntity(pos);
        var target =
                be instanceof SmartBlockEntity smart
                        ? smart.getBehaviour(TrackTargetingBehaviour.TYPE)
                        : null;
        TrackGraphLocation loc = null;
        if (curve != null && be instanceof TrackBlockEntity track) {
            var conn = track.getConnections().get(curve.curveTarget());
            if (conn != null && curve.segment() >= 0 && curve.segment() < conn.getSegmentCount())
                loc =
                        TrackGraphHelper.getBezierGraphLocationAt(
                                level, pos, Direction.AxisDirection.POSITIVE, curve);
            if (loc == null) return;
            var p = CreateSurveyRails.point(loc).xyz();
            if (player.getEyePosition().distanceTo(p) > player.blockInteractionRange()
                    || !level.hasChunkAt(BlockPos.containing(p))
                    || !level.mayInteract(player, BlockPos.containing(p))) return;
        } else if (target != null
                && level.hasChunkAt(target.getGlobalPosition())
                && target.hasValidTrack()) loc = target.determineGraphLocation();
        else if (state.getBlock() instanceof ITrackBlock track) {
            var axis = track.getNearestTrackAxis(level, pos, state, player.getLookAngle());
            loc =
                    TrackGraphHelper.getGraphLocationAt(
                            level, pos, axis.getSecond(), axis.getFirst());
        }
        if (loc == null) return;
        var sheet = StationSheet.of(stack);
        if (session.tool == SurveyToolState.Tool.APPEND
                || (session.tool == SurveyToolState.Tool.SURVEY && !sheet.measured()))
            BoundaryLinks.get(level).prepareSurvey(level, loc.graph);
        String result;
        try {
            var device = target == null ? null : target.getEdgePoint();
            var live = CreateSurveyRails.point(loc);
            var point =
                    sheet.measured()
                            ? sheet.map()
                                    .rebind(
                                            live,
                                            loc.graph
                                                    .getConnection(
                                                            loc.edge.map(loc.graph::locateNode))
                                                    .getDirectionAt(loc.position))
                            : live;
            if (session.tool == SurveyToolState.Tool.APPEND) {
                result = session.previewAddition(sheet, loc);
            } else if (session.tool == SurveyToolState.Tool.SURVEY && !sheet.measured()) {
                result = sheet.survey(loc);
                sheet.save(stack);
            } else if (point == null || !sheet.measured()) result = "未测绘";
            else if (session.draft != null
                    || session.tool == SurveyToolState.Tool.STOCK
                    || session.tool == SurveyToolState.Tool.MAINLINE)
                result = session.select(player, sheet, point);
            else if (session.tool == SurveyToolState.Tool.SURVEY) {
                var gates =
                        sheet.map().gates.stream()
                                .filter(g -> device != null && g.id().equals(device.getId()))
                                .toList();
                var offhand = player.getOffhandItem();
                var other = isSheet(offhand) ? PaperArchive.get(offhand) : null;
                if (gates.size() == 1
                        && !stationPairing(
                                device instanceof StationEntry,
                                other == null ? null : other.sheet)) {
                    var gate = gates.getFirst();
                    session.signal(gate.id(), gate.number());
                    return;
                }
                sheet.mode(StationSheet.Mode.SURVEY);
                sheet.save(stack);
                openField(player, sheet, loc, pos, device);
                return;
            } else {
                PaperMenu.resume(player, sheet);
                sheet.selectVisitAt(point);
                sheet.mode(StationSheet.Mode.MILEAGE);
                if (session.tool == SurveyToolState.Tool.CENTRE) {
                    result =
                            sheet.field(
                                    StationSheet.Mark.CENTRE,
                                    loc,
                                    device,
                                    "",
                                    player.getLookAngle());
                    sheet.save(stack);
                } else {
                    sheet.save(stack);
                    openField(player, sheet, loc, pos, device);
                    return;
                }
            }
        } catch (IllegalArgumentException e) {
            result = e.getMessage();
        }
        session.report(result);
    }

    /** Preserve the existing explicit pair-station form; merely pointing never writes a link. */
    static boolean stationPairing(boolean entrySignal, SurveyDocument other) {
        return entrySignal && other != null && other.stationId() != null && other.map() != null;
    }

    private static void openField(
            ServerPlayer player,
            StationSheet sheet,
            TrackGraphLocation loc,
            BlockPos pos,
            com.simibubi.create.content.trains.signal.TrackEdgePoint device) {
        // Keep only the server-validated target for this container session.
        var point =
                sheet.map()
                        .rebind(
                                CreateSurveyRails.point(loc),
                                loc.graph
                                        .getConnection(loc.edge.map(loc.graph::locateNode))
                                        .getDirectionAt(loc.position));
        if (point == null) return;
        var field =
                new FieldTarget(
                        RailRef.of(loc),
                        point,
                        device == null ? null : pos,
                        device == null ? null : device.getType().getId().toString(),
                        sheet.mode());
        player.containerMenu.broadcastChanges();
        PaperMenu.openField(player, field);
    }
}
