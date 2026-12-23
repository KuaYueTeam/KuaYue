package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.signal.turnout.TurnoutRails.*;
import static cn.kycraft.kuayue.interlocking.signal.turnout.TurnoutTrackModel.*;

import cn.kycraft.kuayue.interlocking.signal.turnout.BladeJoints.Head;

import com.mojang.blaze3d.vertex.*;
import com.simibubi.create.content.trains.track.*;
import com.simibubi.create.foundation.model.BakedQuadHelper;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import org.joml.Vector3f;

import java.util.*;

/** A pair of switch rails. Coordinates stay relative to the toe even far from the world origin. */
final class BladeModel {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private final TrackBlockEntity host;
    private final TurnoutItem.Selection selection;
    private final Vec3 axis, side;
    final List<Curve> curves = new ArrayList<>();
    final List<Tile> tiles = new ArrayList<>();
    final List<Span> spans = new ArrayList<>();
    private final Run[] rails = new Run[2];
    private final List<Run> routes = new ArrayList<>();
    final Profile profile;
    private double length;
    private BladeJoints movement;
    private final Map<Double, Rod> attachments = new HashMap<>();

    private BladeModel(TrackBlockEntity track, TurnoutItem.Selection s, Profile p) {
        host = track;
        selection = s;
        profile = p;
        axis = s.axis();
        side = new Vec3(-axis.z, 0, axis.x);
    }

    static BladeModel build(TrackBlockEntity track, TurnoutItem.Selection s) {
        if (!(track.getBlockState().getBlock() instanceof ITrackBlock block)) return null;
        var profile = Profile.of(block.getMaterial());
        if (profile == null) return null;
        var model = new BladeModel(track, s, profile);
        if (!model.build()) return null;
        return model;
    }

    boolean matches(TrackBlockEntity track, TurnoutItem.Selection s) {
        if (host != track
                || s.slot() != selection.slot()
                || s.normal() != selection.normal()
                || !s.axis().equals(selection.axis())
                || !s.site().equals(selection.site())
                || !Arrays.equals(s.tips(), selection.tips())
                || !(track.getBlockState().getBlock() instanceof ITrackBlock b)
                || profile != Profile.of(b.getMaterial())) return false;
        for (var tile : tiles) {
            var level = track.getLevel();
            if (level == null
                    || !level.hasChunkAt(tile.pos())
                    || !(level.getBlockState(tile.pos()).getBlock() instanceof ITrackBlock current)
                    || current.getMaterial() != b.getMaterial()) return false;
        }
        for (var rail : routes)
            if (rail.local != null
                    && (host.getConnections().get(rail.local.getKey()) != rail.local
                            || primary(rail.local) != rail.curve
                            || rail.material != rail.local.getMaterial())) return false;
        return true;
    }

    private BezierConnection primary(BezierConnection connection) {
        if (connection.isPrimary()) return connection;
        var level = host.getLevel();
        var other = connection.getKey();
        if (level == null
                || !level.hasChunkAt(other)
                || !(level.getBlockEntity(other) instanceof TrackBlockEntity remote)) return null;
        return remote.getConnections().get(host.getBlockPos());
    }

    private record Section(Vec3 top, Vec3 across, Vec3 up) {
        Section mix(Section other, double t) {
            return new Section(
                    top.lerp(other.top, t),
                    across.lerp(other.across, t).normalize(),
                    up.lerp(other.up, t).normalize());
        }
    }

    /** Rail on one exit, with each native model boundary in order away from the switch. */
    private final class Run {
        final int sign;
        final BezierConnection local, curve;
        final TrackMaterial material;
        final boolean forward, first;
        final Part part;
        final List<Section> samples = new ArrayList<>();
        final List<BlockPos> straight = new ArrayList<>();
        Run outside;
        double tip, finish, slope;
        double heel = Double.POSITIVE_INFINITY;
        final List<Crossing> crossings = new ArrayList<>();

        Head nativeHead(double u) {
            if (u <= 0) return new Head(profile.half(), profile.width());
            var s = at(u);
            return new Head(sign * s.top.dot(side), projected(this, s));
        }

        // From the fixed outside rail inwards. Use the actual neighbouring head,
        // including its own taper when it is another switch blade.
        Head closed(double u) {
            if (outside == null || u >= heel) return nativeHead(u);
            double t = Math.clamp(u / heel, 0, 1);
            double w = nativeHead(u).width() * BladeJoints.bladeWidth(t);
            return outside.closed(u).seat(BladeJoints.seatedCentre(t, tip, finish, slope), w);
        }

        // Both running edges need to be clear before the stock profile can resume.
        void divergeFrom(Run adjacent) {
            outside = adjacent;
            double limit = Math.min(end(), adjacent.end());
            double clear =
                    firstContact(
                            limit,
                            u -> {
                                var a = nativeHead(u);
                                var b = adjacent.nativeHead(u);
                                return BladeJoints.clearance((a.width() + b.width()) * .5)
                                        - (b.centre() - a.centre());
                            });
            // On a short curve the usable boundary is the last measured joint.
            // If even a full head will not fit there, leave the original rails.
            if (Double.isFinite(clear)) heel = clear;
            else {
                double last = limit - 2 * BladeJoints.joint(profile.width());
                var a = nativeHead(last);
                var b = adjacent.nativeHead(last);
                heel = a.centre() + a.width() * .5 <= b.inside() ? last : 0;
            }
        }

        void align() {
            tip = outside.closed(0).inside() - .5 * profile.width() * BladeJoints.bladeWidth(0);
            finish = nativeHead(heel).centre();
            double sample = Math.min(heel, .16);
            slope = (finish - nativeHead(heel - sample).centre()) * heel / sample;
        }

        Run(
                int sign,
                BezierConnection connection,
                BezierConnection primary,
                TrackMaterial material) {
            this.sign = sign;
            local = connection;
            curve = primary;
            this.material = material;
            forward = local == null || local.isPrimary();
            first = forward == (sign < 0);
            var p = Profile.of(material);
            part = first ? p.left() : p.right();
        }

        double u(int index) {
            return samples.get(index).top.dot(axis);
        }

        double end() {
            return u(samples.size() - 1);
        }

        Section at(double along) {
            if (along <= u(0)) return samples.getFirst();
            for (int i = 1; i < samples.size(); i++) {
                double to = u(i), from = u(i - 1);
                if (to >= along)
                    return samples.get(i - 1).mix(samples.get(i), (along - from) / (to - from));
            }
            return samples.getLast();
        }

        void curveSamples() {
            var baked = curve.clone().getBakedSegments();
            Vec3 ref =
                    Vec3.atLowerCornerOf(curve.bePositions.getFirst())
                            .subtract(selection.site().getLocation());
            for (int j = 0; j < baked.length - 1; j++) {
                int n = forward ? j + 1 : baked.length - 1 - j;
                var matrix = baked.railTransforms[n].get(first).pose();
                var x = matrix.transformDirection(new Vector3f(1, 0, 0)).normalize();
                var y = matrix.transformDirection(new Vector3f(0, 1, 0)).normalize();
                Vec3 across = new Vec3(x.x, x.y, x.z).scale(forward ? -1 : 1),
                        up = new Vec3(y.x, y.y, y.z);
                for (int k = 0; k < 2; k++) {
                    double z = part.start() + ((k == 0) == forward ? 0 : part.length());
                    var point =
                            matrix.transformPosition(
                                    new Vector3f(
                                            (float) part.center(), (float) part.top(), (float) z));
                    var sample = new Section(ref.add(point.x, point.y, point.z), across, up);
                    double u = sample.top.dot(axis);
                    if (k == 0) {
                        if (!samples.isEmpty() && u <= end() + .00001) return;
                        samples.add(sample);
                    } else if (j == baked.length - 2 && u > end()) samples.add(sample);
                }
            }
        }

        void straightSamples(double until) {
            double step = 1 / Math.max(Math.abs(axis.x), Math.abs(axis.z));
            Vec3 offset = side.scale(sign * profile.half()).add(0, profile.top(), 0);
            samples.add(new Section(offset, side, UP));
            var level = host.getLevel();
            for (int j = 0; j * step < until; j++) {
                var pos =
                        BlockPos.containing(
                                selection.site().getLocation().add(axis.scale((j + .5) * step)));
                if (!level.hasChunkAt(pos)) {
                    samples.clear();
                    return;
                }
                var state = level.getBlockState(pos);
                if (!(state.getBlock() instanceof ITrackBlock block)
                        || block.getMaterial() != material
                        || block.getTrackAxes(level, pos, state).stream()
                                .noneMatch(d -> Math.abs(d.normalize().dot(axis)) > .999)) break;
                straight.add(pos);
                samples.add(new Section(offset.add(axis.scale((j + 1) * step)), side, UP));
            }
        }

        int mask(double to) {
            int n = 1;
            while (n + 1 < samples.size() && u(n) < to) n++;
            if (curve != null) curves.add(new Curve(curve, forward, first, n));
            else
                for (var pos : straight.subList(0, n))
                    tiles.add(new Tile(pos, new Cut(side.scale(sign), profile)));
            return n;
        }
    }

    private Run exit(int index, int sign) {
        var toe = selection.site().getLocation();
        var tip = selection.tips()[index];
        BezierConnection match = null;
        double best = Double.POSITIVE_INFINITY;
        for (var bc : host.getConnections().values()) {
            if (!bc.starts.getFirst().closerThan(toe, .3) || bc.axes.getFirst().dot(axis) < .95)
                continue;
            var sample = bc.getPosition(Math.min(.86, 5 / bc.getLength()));
            double error = sample.multiply(1, 0, 1).distanceToSqr(tip.multiply(1, 0, 1));
            if (error < best) {
                match = bc;
                best = error;
            }
        }
        if (match != null && best < 1e-5) {
            var source = primary(match);
            if (source == null || Profile.of(match.getMaterial()) == null) return null;
            var r = new Run(sign, match, source, match.getMaterial());
            r.curveSamples();
            return r.samples.size() > 1 ? r : null;
        }
        if (Math.abs(tip.subtract(toe).dot(side)) > .01) return null;
        return new Run(
                sign, null, null, ((ITrackBlock) host.getBlockState().getBlock()).getMaterial());
    }

    private record Crossing(Run other, BladeJoints.Frog frog) {}

    // Project both heads onto the same transverse cut. In particular a diagonal
    // rail occupies more of that cut than a straight rail of the same model.
    private double projected(Run r, Section a) {
        return BladeJoints.Frog.projectedWidth(r.part.width(), a.across.dot(side));
    }

    private double separation(Run left, Run right, double u, double target) {
        var a = left.at(u);
        var b = right.at(u);
        double head = (projected(left, a) + projected(right, b)) * .5;
        return a.top.subtract(b.top).dot(side) - target * head / profile.width();
    }

    private static double firstContact(double limit, java.util.function.DoubleUnaryOperator gap) {
        for (double u = 0; u < limit; ) {
            double next = Math.min(limit, u + .25);
            if (gap.applyAsDouble(next) <= 0) {
                double lo = u, hi = next;
                for (int i = 0; i < 18; i++) {
                    double mid = (lo + hi) * .5;
                    if (gap.applyAsDouble(mid) > 0) lo = mid;
                    else hi = mid;
                }
                return (lo + hi) * .5;
            }
            u = next;
        }
        return Double.NaN;
    }

    private Run path(int index, int sign) {
        var r = exit(index, sign);
        if (r != null) routes.add(r);
        return r;
    }

    private record WheelPath(Run left, Run right) {}

    private void crossing(Run a, Run b) {
        double limit = Math.min(a.end(), b.end());
        var frog =
                BladeJoints.Frog.fit(
                        profile.width(),
                        limit,
                        spacing -> firstContact(limit, u -> separation(a, b, u, spacing)));
        if (frog == null) return;
        a.crossings.add(new Crossing(b, frog));
        b.crossings.add(new Crossing(a, frog));
        // A wheel reaches the fixed crossing after leaving the moving portion.
        double before = frog.throat() - 2 * BladeJoints.joint(profile.width());
        a.heel = Math.min(a.heel, before);
        b.heel = Math.min(b.heel, before);
    }

    private boolean build() {
        // Follow both wheels along every possible path. For two consecutive
        // paths the facing rails move together. The outermost rails stay fixed.
        var paths = new ArrayList<WheelPath>();
        double lengthNeeded = 0;
        for (int index = 0; index < selection.tips().length; index++) {
            var left = path(index, -1);
            var right = path(index, 1);
            if (left == null || right == null) return false;
            if (left.local != null)
                lengthNeeded = Math.max(lengthNeeded, Math.max(left.end(), right.end()));
            paths.add(new WheelPath(left, right));
        }
        for (var rail : routes) {
            if (rail.local == null) rail.straightSamples(lengthNeeded);
            if (rail.samples.size() < 2 || rail.end() < 1) return false;
        }
        for (int i = 1; i < paths.size(); i++) {
            var a = paths.get(i - 1);
            var b = paths.get(i);
            if (a.right.local == b.left.local) return false;
            b.left.divergeFrom(a.left);
            a.right.divergeFrom(b.right);
        }
        // Same-side paths separate. Only opposite wheel paths can form a frog.
        // Test non-neighbours too; there is no frog unless the rails intersect.
        for (int i = 0; i < paths.size(); i++)
            for (int j = i + 1; j < paths.size(); j++)
                crossing(paths.get(i).right, paths.get(j).left);
        double heel = Double.POSITIVE_INFINITY;
        for (int i = 1; i < paths.size(); i++) {
            var left = paths.get(i).left;
            var right = paths.get(paths.size() - 1 - i).right;
            if (left.heel <= 0 || right.heel <= 0) return false;
            left.align();
            right.align();
            heel = Math.min(heel, Math.min(left.heel, right.heel));
        }
        double room =
                Math.min(
                        paths.getLast().left.closed(0).inside(),
                        paths.getFirst().right.closed(0).inside());
        movement = BladeJoints.fit(profile.half(), profile.width(), room, heel);
        if (movement == null) return false;
        rails[0] = paths.get(selection.slot()).right;
        rails[1] = paths.get(selection.slot() + 1).left;
        return mesh();
    }

    private boolean mesh() {
        var pair = movement;
        for (var r : rails) {
            double heel = r.heel, end = heel + pair.joint() * 3;
            for (var c : r.crossings) end = Math.max(end, c.frog.fork() + profile.width() * 2);
            if (heel <= pair.joint()) return false;
            int n = r.mask(Math.min(end, r.end()));
            length = Math.max(length, r.u(n));
            var marks = new TreeSet<Double>();
            var forks = new HashMap<Double, Cross>();
            marks.add(pair.toe());
            marks.add(0d);
            if (pair.heel() < heel - pair.joint()) marks.add(pair.heel());
            marks.add(heel - pair.joint());
            marks.add(heel);
            marks.add(heel + pair.joint());
            marks.add(r.u(n));
            for (var c : r.crossings) {
                // Use one ordered strip for the entire rail, including the wings.
                // Adjacent crossings in a three-way can share the same section.
                double start = c.frog.throat(), stop = c.frog.fork();
                int steps = Math.clamp((int) Math.ceil((stop - start) / .11), 6, 24);
                for (int j = 0; j < steps; j++)
                    marks.add(Mth.lerp((double) j / steps, start, stop));
                marks.add(c.frog.nose());
                marks.add(stop);
                forks.put(stop, addNose(r, c));
            }
            for (int j = 1; j < n; j++) if (r.u(j) > 0) marks.add(r.u(j));
            for (double t = pair.toe() + .28; t < heel; t += .28) marks.add(t);
            // Keep the native tile boundaries. A subdivision at a heel or
            // crossing must not restart the texture halfway along the rail.
            Cross previous = null;
            double from = 0;
            int segment = 0;
            for (double to : marks) {
                var next = cross(r, to);
                if (previous != null) {
                    while (segment + 1 < n && r.u(segment + 1) <= from) segment++;
                    double start = from < 0 ? pair.toe() : Math.max(0, r.u(segment));
                    double stop = from < 0 ? 0 : r.u(segment + 1);
                    spans.add(
                            new Span(
                                    r,
                                    previous,
                                    next,
                                    (from - start) / (stop - start),
                                    (to - start) / (stop - start)));
                }
                // A wing ends here. The next span shares the exact section of
                // the blunt nose, including the orientation and projected width.
                previous = forks.getOrDefault(to, next);
                from = to;
            }
        }
        return !spans.isEmpty();
    }

    private record Cross(Section frame, Vec3 travel, double width, double trim) {
        Cross(Section frame, Vec3 travel, double width) {
            this(frame, travel, width, 0);
        }
    }

    private Cross cross(Run rail, double u) {
        var cross = section(rail, u);
        double depth = movement.groove(u, rail.heel);
        if (depth == 0) return cross;
        var frame = cross.frame;
        return new Cross(
                new Section(frame.top.subtract(frame.up.scale(depth)), frame.across, frame.up),
                cross.travel,
                cross.width);
    }

    private Cross section(Run rail, double u) {
        double heel = rail.heel;
        Section frame = rail.at(u);
        double width = 1;
        var travel = Vec3.ZERO;
        if (u < heel) {
            double t = Mth.clamp(u / heel, 0, 1);
            double ease = t * t * (3 - 2 * t);
            var seated = rail.closed(u);
            var base = u <= 0 ? axis.scale(u).add(0, profile.top(), 0) : frame.top;
            var p = base.add(side.scale(rail.sign * seated.centre() - base.dot(side)));
            var across = side.lerp(frame.across, ease).normalize();
            width = seated.width() * Math.abs(across.dot(side)) / rail.part.width();
            frame = new Section(p, across, UP.lerp(frame.up, ease).normalize());
            travel = side.scale(-rail.sign * movement.opening(u));
        } else {
            return fixed(rail, frame, u);
        }
        return new Cross(frame, travel, width);
    }

    private Cross fixed(Run rail, Section frame, double u) {
        // One rail can pass several crossings. At the fork the approaching strip
        // ends at the wing, while the next strip continues from the frog itself.
        Crossing wing = null;
        double previous = Double.NEGATIVE_INFINITY;
        for (var c : rail.crossings) {
            var f = c.frog;
            if (u > f.throat() && u <= f.fork() && (wing == null || f.fork() < wing.frog.fork()))
                wing = c;
            if (u > f.fork()) previous = Math.max(previous, f.fork());
        }
        if (wing != null) {
            var b = wing.other.at(u);
            double other = projected(wing.other, b);
            double head = (projected(rail, frame) + other) * .5;
            double spacing = rail.sign * frame.top.subtract(b.top).dot(side) / head;
            var bend = wing.frog.approach(u, previous, spacing, other / head);
            var orientation = frame.mix(b, bend.blend());
            frame =
                    new Section(
                            frame.top.add(side.scale(rail.sign * bend.shift() * head)),
                            orientation.across,
                            orientation.up);
        }
        double nearest = u - previous;
        if (nearest >= rail.part.width() * 2) return new Cross(frame, Vec3.ZERO, 1);
        var across = side.lerp(frame.across, nearest / (rail.part.width() * 2)).normalize();
        double scale = BladeJoints.Frog.projectedWidth(1, frame.across.dot(across));
        return new Cross(new Section(frame.top, across, frame.up), Vec3.ZERO, scale);
    }

    private Cross addNose(Run rail, Crossing c) {
        var f = c.frog;
        var previous = nose(rail, c, f.nose());
        int tiles = Math.clamp((int) Math.round((f.fork() - f.nose()) / rail.part.length()), 1, 6);
        for (int i = 0; i < tiles * 3; i++) {
            var next =
                    nose(
                            rail,
                            c,
                            i + 1 == tiles * 3
                                    ? f.fork()
                                    : Mth.lerp((i + 1.) / (tiles * 3), f.nose(), f.fork()));
            spans.add(new Span(rail, previous, next, (i % 3) / 3., (i % 3 + 1) / 3.));
            previous = next;
        }
        return previous;
    }

    private Cross nose(Run rail, Crossing c, double u) {
        var a = rail.at(u);
        var b = c.other.at(u);
        double width = projected(rail, a);
        double head = (width + projected(c.other, b)) * .5;
        double spacing = rail.sign * a.top.subtract(b.top).dot(side) / head;
        // The two halves share one full-width flat end. Trim only their common
        // interior, keeping the wheel-facing edges on the native rail paths.
        double share = u == c.frog.fork() ? 1 : BladeJoints.Frog.share(spacing);
        var top = a.top.add(side.scale(-rail.sign * width * .5 * (1 - share)));
        return new Cross(
                new Section(top, side, a.up),
                Vec3.ZERO,
                share * width / rail.part.width(),
                1 - share);
    }

    // Precompute deformed model vertices once. Per-frame work only interpolates the throw.
    private record Vertex(Vec3 pos, Vec3 motion, float u, float v) {}

    private static final class Span {
        final Vertex[] vertices;
        final Vec3[] normals, thrown;
        final int sign;

        Span(Run rail, Cross a, Cross b, double from, double to) {
            sign = rail.sign;
            var part = rail.part;
            boolean forward = rail.forward;
            normals = new Vec3[part.quads().size()];
            thrown = new Vec3[normals.length];
            vertices = new Vertex[normals.length * 4];
            int index = 0;
            for (var q : part.quads()) {
                var data = q.getVertices();
                for (int i = 0; i < 4; i++) {
                    var xyz = BakedQuadHelper.getXYZ(data, i);
                    double t = (xyz.z - part.start()) / part.length();
                    if (!forward) t = 1 - t;
                    double across = (xyz.x - part.center()) * (forward ? -1 : 1);
                    double y = xyz.y - part.top();
                    var frame = a.frame.mix(b.frame, t);
                    var pos =
                            frame.top
                                    .add(frame.across.scale(across * Mth.lerp(t, a.width, b.width)))
                                    .add(frame.up.scale(y));
                    // Crop along the original longitudinal edges. On the shared
                    // face of a nose trim the UVs too, just as we trim the steel.
                    int along = (i + 1) % 4, acrossIndex = (i + 3) % 4;
                    if (BakedQuadHelper.getXYZ(data, along).z == xyz.z) {
                        int swap = along;
                        along = acrossIndex;
                        acrossIndex = swap;
                    }
                    float lengthCrop =
                            BakedQuadHelper.getXYZ(data, along).z == xyz.z
                                    ? 0
                                    : (float) (t < .5 ? from : 1 - to);
                    float sideCrop =
                            q.getDirection() == Direction.UP && sign * across > 0
                                    ? (float) Mth.lerp(t, a.trim, b.trim)
                                    : 0;
                    float u = BakedQuadHelper.getU(data, i);
                    float v = BakedQuadHelper.getV(data, i);
                    vertices[index++] =
                            new Vertex(
                                    pos,
                                    a.travel.lerp(b.travel, t),
                                    Mth.lerp(lengthCrop, u, BakedQuadHelper.getU(data, along))
                                            + sideCrop
                                                    * (BakedQuadHelper.getU(data, acrossIndex) - u),
                                    Mth.lerp(lengthCrop, v, BakedQuadHelper.getV(data, along))
                                            + sideCrop
                                                    * (BakedQuadHelper.getV(data, acrossIndex)
                                                            - v));
                }
                int face = index / 4 - 1;
                normals[face] = normal(index - 4, 0);
                thrown[face] = normal(index - 4, 1);
            }
        }

        private Vec3 normal(int i, double open) {
            var a = at(i, open);
            return at(i + 1, open).subtract(a).cross(at(i + 2, open).subtract(a)).normalize();
        }

        private Vec3 at(int i, double open) {
            var v = vertices[i];
            return v.pos.add(v.motion.scale(open));
        }

        void draw(
                PoseStack.Pose pose,
                VertexConsumer buffer,
                int light,
                double open,
                boolean preview) {
            for (int i = 0; i < vertices.length; i += 4) {
                var n = normals[i / 4];
                var t = thrown[i / 4];
                float nx = (float) Mth.lerp(open, n.x, t.x),
                        ny = (float) Mth.lerp(open, n.y, t.y),
                        nz = (float) Mth.lerp(open, n.z, t.z);
                int color = preview ? (sign > 0 ? 0xffffbc45 : 0xff6efae5) : 0xffffffff;
                for (int j = 0; j < 4; j++) {
                    var vert = vertices[i + j];
                    var p = vert.pos;
                    var delta = vert.motion;
                    buffer.addVertex(
                                    pose.pose(),
                                    (float) (p.x + open * delta.x),
                                    (float) (p.y + open * delta.y),
                                    (float) (p.z + open * delta.z))
                            .setColor(color)
                            .setUv(vert.u, vert.v)
                            .setLight(light)
                            .setNormal(pose, nx, ny, nz);
                }
            }
        }
    }

    void draw(PoseStack pose, VertexConsumer buffer, int light, double stroke, boolean preview) {
        double left = selection.slot() < selection.normal() ? stroke : 1 - stroke;
        for (var span : spans)
            span.draw(pose.last(), buffer, light, span.sign > 0 ? 1 - left : left, preview);
    }

    // Locate the two attachment shoes on the moving rails at the drive rod,
    // even if the machine is mounted beyond the end of the switch blades.
    record Rod(double along, double left, double right) {}

    Rod rod(double along, double stroke) {
        double u = Math.clamp(along, movement.toe() * .94, movement.heel() * .8);
        var base =
                attachments.computeIfAbsent(
                        u,
                        at ->
                                new Rod(
                                        at,
                                        -rails[1].closed(at).centre(),
                                        rails[0].closed(at).centre()));
        double left = selection.slot() < selection.normal() ? stroke : 1 - stroke;
        double travel = movement.opening(u);
        return new Rod(u, base.left() + travel * left, base.right() - travel * (1 - left));
    }

    double length() {
        return length;
    }
}
