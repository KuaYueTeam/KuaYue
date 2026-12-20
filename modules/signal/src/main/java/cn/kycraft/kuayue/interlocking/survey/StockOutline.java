package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import com.simibubi.create.content.trains.graph.TrackGraphHelper;
import com.simibubi.create.content.trains.graph.TrackGraphLocation;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockOutline;

import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

final class StockOutline {
    record LineKey(UUID object, int index, boolean marker) {}

    record ColoredStroke(Object key, SurveyPreviewGeometry.Stroke stroke, int color, float width) {}

    record PathDrawing(StockPreview.Path source, SurveyPreviewGeometry.Path geometry) {}

    record MarkerDrawing(StockPreview.Marker source, Vec3 top) {}

    final StockPreview view;
    final List<PathDrawing> paths = new ArrayList<>();
    final List<MarkerDrawing> markers = new ArrayList<>();
    final List<ColoredStroke> strokes = new ArrayList<>();
    private final Map<Branch, List<SurveyPreviewGeometry.Stroke>> branches = new LinkedHashMap<>();
    private static StockPreview shown;
    private static java.util.concurrent.CompletableFuture<StockOutline> pending;

    private StockOutline(StockPreview view) {
        this.view = view;
        for (var path : view.paths()) {
            var geometry = new SurveyPreviewGeometry.Path(view.map(), path.legs());
            paths.add(new PathDrawing(path, geometry));
            var samples = geometry.samples();
            for (int i = 1; i < samples.size(); i++) {
                var a = samples.get(i - 1);
                var b = samples.get(i);
                if (!a.edge().equals(b.edge()) || a.position().distanceToSqr(b.position()) < 1e-10)
                    continue;
                boolean overlap =
                        view.paths().stream()
                                .anyMatch(
                                        other ->
                                                other.role() != path.role()
                                                        && other.legs().stream()
                                                                .anyMatch(
                                                                        leg ->
                                                                                leg.edge()
                                                                                                .equals(
                                                                                                        a
                                                                                                                .edge())
                                                                                        && (a.at()
                                                                                                                + b
                                                                                                                        .at())
                                                                                                        / 2
                                                                                                >= Math
                                                                                                        .min(
                                                                                                                leg
                                                                                                                        .from(),
                                                                                                                leg
                                                                                                                        .to())
                                                                                        && (a.at()
                                                                                                                + b
                                                                                                                        .at())
                                                                                                        / 2
                                                                                                <= Math
                                                                                                        .max(
                                                                                                                leg
                                                                                                                        .from(),
                                                                                                                leg
                                                                                                                        .to())));
                var canonical = view.map().tangent(new Point(a.edge(), a.at(), a.position()));
                var offset = SurveyPreviewGeometry.lineOffset(canonical, path.role(), overlap);
                strokes.add(
                        new ColoredStroke(
                                new LineKey(path.id(), i, false),
                                new SurveyPreviewGeometry.Stroke(
                                        a.position().add(offset), b.position().add(offset)),
                                path.role().color,
                                .065f));
            }
        }
        var signalsAtAnchor = new HashMap<Vec3, Integer>();
        for (var marker : view.markers()) {
            int layer =
                    marker.kind() == StockPreview.MarkerKind.SIGNAL
                            ? signalsAtAnchor.merge(marker.anchor().xyz(), 1, Integer::sum) - 1
                            : 0;
            var lines =
                    SurveyPreviewGeometry.marker(
                            marker.kind(), marker.anchor().xyz(), marker.tangent(), layer);
            var top =
                    lines.stream()
                            .flatMap(line -> java.util.stream.Stream.of(line.a(), line.b()))
                            .max(Comparator.comparingDouble(point -> point.y))
                            .orElse(marker.anchor().xyz());
            markers.add(new MarkerDrawing(marker, top));
            for (int i = 0; i < lines.size(); i++)
                strokes.add(
                        new ColoredStroke(
                                new LineKey(marker.id(), i, true),
                                lines.get(i),
                                marker.role().color,
                                .032f));
        }
        var base = view.base() != null ? view.base() : view.path();
        if (!base.isEmpty())
            for (var branch : view.map().branches(base, view.oneWay())) {
                if (view.turnout() != null && !branch.turnout().equals(view.turnout())) continue;
                var samples = new SurveyPreviewGeometry.Path(view.map(), branch.tail()).samples();
                var lines = new ArrayList<SurveyPreviewGeometry.Stroke>();
                for (int i = 1; i < samples.size(); i++)
                    if (samples.get(i - 1).edge().equals(samples.get(i).edge()))
                        lines.add(
                                new SurveyPreviewGeometry.Stroke(
                                        samples.get(i - 1).position().add(0, .22, 0),
                                        samples.get(i).position().add(0, .22, 0)));
                branches.put(branch, lines);
            }
    }

    Vec3 pathLabelBaseline(StockPreview.Path path, SurveyPreviewGeometry.Sample sample) {
        boolean overlap =
                view.paths().stream()
                        .anyMatch(
                                other ->
                                        other.role() != path.role()
                                                && other.legs().stream()
                                                        .anyMatch(
                                                                leg ->
                                                                        leg.contains(
                                                                                new Point(
                                                                                        sample
                                                                                                .edge(),
                                                                                        sample.at(),
                                                                                        sample
                                                                                                .position()))));
        var canonical =
                view.map().tangent(new Point(sample.edge(), sample.at(), sample.position()));
        return sample.position()
                .add(SurveyPreviewGeometry.lineOffset(canonical, path.role(), overlap))
                .add(0, .015, 0);
    }

    private static Point target(Minecraft mc) {
        TrackGraphLocation loc;
        var hit = TrackBlockOutline.result;
        if (hit != null) {
            loc =
                    TrackGraphHelper.getBezierGraphLocationAt(
                            mc.level,
                            hit.blockEntity().getBlockPos(),
                            Direction.AxisDirection.POSITIVE,
                            hit.loc());
        } else if (mc.hitResult instanceof BlockHitResult block) {
            var pos = block.getBlockPos();
            var state = mc.level.getBlockState(pos);
            if (!(state.getBlock() instanceof ITrackBlock track)) return null;
            var axis = track.getNearestTrackAxis(mc.level, pos, state, mc.player.getLookAngle());
            loc =
                    TrackGraphHelper.getGraphLocationAt(
                            mc.level, pos, axis.getSecond(), axis.getFirst());
        } else return null;
        return loc == null ? null : CreateSurveyRails.point(loc);
    }

    static StockOutline current() {
        return activeView() == shown && pending != null ? pending.getNow(null) : null;
    }

    private static StockPreview activeView() {
        var mc = Minecraft.getInstance();
        var item = mc.player == null ? null : mc.player.getMainHandItem();
        var view =
                item != null
                                && (mc.screen == null || mc.screen instanceof SurveyToolbarScreen)
                                && SurveyPaper.isSheet(item)
                        ? StockPreviewTransport.VIEW.get(PaperArchive.id(item))
                        : null;
        if (view != null
                && (mc.level == null
                        || !mc.level.dimension().location().toString().equals(view.dimension())))
            return null;
        return view;
    }

    static void tick() {
        var view = activeView();
        if (view != shown) {
            shown = view;
            pending =
                    view == null
                            ? null
                            : java.util.concurrent.CompletableFuture.supplyAsync(
                                    () -> new StockOutline(view),
                                    net.minecraft.Util.backgroundExecutor());
        }
        var outline = current();
        if (outline == null) return;
        var mc = Minecraft.getInstance();
        var eye = mc.player.getEyePosition();
        for (var line : outline.strokes)
            if (eye.distanceToSqr(line.stroke.a()) < 96 * 96)
                Outliner.getInstance()
                        .showLine(line.key, line.stroke.a(), line.stroke.b())
                        .colored(line.color)
                        .lineWidth(line.width);
        var point = target(mc);
        if (point != null) point = outline.view.map().rebind(point, Vec3.ZERO);
        if (point != null
                && SurveyClient.current()
                && SurveyClient.state.tool() == SurveyToolState.Tool.STOCK
                && !SurveyClient.state.editing()) {
            var target = point;
            var stocks =
                    outline.view.paths().stream()
                            .filter(
                                    path ->
                                            path.role() == StockPreview.Role.STOCK
                                                    && !offsets(path.legs(), target).isEmpty())
                            .toList();
            var legs =
                    stocks.size() == 1
                            ? stocks.getFirst().legs()
                            : stocks.isEmpty() ? outline.view.map().track(target) : List.<Leg>of();
            if (!legs.isEmpty()) {
                var hover = new SurveyPreviewGeometry.Path(outline.view.map(), legs).samples();
                for (int i = 1; i < hover.size(); i++)
                    if (hover.get(i - 1).edge().equals(hover.get(i).edge()))
                        Outliner.getInstance()
                                .showLine(
                                        List.of("survey-stock-hover", i),
                                        hover.get(i - 1).position().add(0, .27, 0),
                                        hover.get(i).position().add(0, .27, 0))
                                .colored(StockPreview.Role.STOCK.color)
                                .lineWidth(.11f);
            }
        }
        var selected =
                point == null
                        ? null
                        : pickBranch(List.copyOf(outline.branches.keySet()), point).orElse(null);
        outline.branches.forEach(
                (branch, lines) -> {
                    double remaining = branch.equals(selected) ? Double.POSITIVE_INFINITY : 4;
                    for (int i = 0; i < lines.size() && remaining > 0; i++) {
                        var line = lines.get(i);
                        double length = line.a().distanceTo(line.b());
                        var end =
                                length > remaining
                                        ? line.a().lerp(line.b(), remaining / length)
                                        : line.b();
                        if (eye.distanceToSqr(line.a()) < 96 * 96)
                            Outliner.getInstance()
                                    .showLine(List.of(branch, i), line.a(), end)
                                    .colored(outline.view.activeRole().color)
                                    .lineWidth(branch.equals(selected) ? .11f : .035f);
                        remaining -= length;
                    }
                });
    }
}
