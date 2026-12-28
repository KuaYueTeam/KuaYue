package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.support.HangerAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustments;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Resolves named model anchors without loading chunks. */
public final class OverheadLineAnchors {
    public static final String MESSENGER_BONE = "overheadlinewirepoint";
    public static final String CONTACT_BONE = "contactwirepoint";
    public static final String ELECTRONIC_BONE = "electronicwire";
    public static final String ELECTRONIC_SECOND_BONE = "electronicwire2";

    private OverheadLineAnchors() {}

    public static OverheadLineEndpoint forInstallation(Level level, BlockPos pos, OverheadLineWireKind kind) {
        return switch (kind) {
            case OVERHEAD_LINE_WIRE -> new OverheadLineEndpoint(level.dimension(), pos, MESSENGER_BONE, null);
            case STEEL_STRING -> new OverheadLineEndpoint(level.dimension(), pos, CONTACT_BONE, null);
            case ELECTRONIC_WIRE -> new OverheadLineEndpoint(level.dimension(), pos, ELECTRONIC_BONE, null);
        };
    }

    /** Ordered, physical slots only. Aliases are never enumerated as additional attachment points. */
    public static List<OverheadLineEndpoint> installationCandidates(Level level, BlockPos pos,
                                                                   OverheadLineWireKind kind) {
        return installationCandidates(level, pos, kind, null);
    }

    /**
     * Composite C/C2 supports expose one anchor per hanger; candidates are ordered nearest the
     * player's eye first so the first clicked hanger matches the 1.0 flavour.
     */
    public static List<OverheadLineEndpoint> installationCandidates(Level level, BlockPos pos,
                                                                   OverheadLineWireKind kind,
                                                                   @Nullable Vec3 eye) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return List.of();
        var state = chunk.getBlockState(pos);
        if (!WireCompatibility.accepts(state, kind)) return List.of();
        return candidates(level, state, pos, kind, eye);
    }

    /**
     * Same candidate selection as {@link #installationCandidates}, but keeps anchors even when
     * the held wire kind is incompatible so the client can show a red placement target.
     */
    public static List<OverheadLineEndpoint> previewCandidates(Level level, BlockPos pos,
                                                              OverheadLineWireKind kind, @Nullable Vec3 eye) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return List.of();
        var state = chunk.getBlockState(pos);
        if (!(state.getBlock() instanceof NormalOverheadSupportBlock)) return List.of();
        return candidates(level, state, pos, kind, eye);
    }

    private static List<OverheadLineEndpoint> candidates(Level level, BlockState state, BlockPos pos,
                                                         OverheadLineWireKind kind, @Nullable Vec3 eye) {
        var type = OverheadSupportType.find(state);
        if (type != null && type.isComposite()) return compositeCandidates(level, state, pos, kind, eye);
        var candidates = new ArrayList<OverheadLineEndpoint>(2);
        var first = forInstallation(level, pos, kind);
        if (kind == OverheadLineWireKind.STEEL_STRING) {
            var points = new ArrayList<Vec3>(4);
            boolean dual = exclusiveElectronicSlots(state);
            // Prefer the electric slot name on dual-slot models and the contact name on supports.
            var bones = dual ? List.of(ELECTRONIC_BONE, ELECTRONIC_SECOND_BONE, CONTACT_BONE, MESSENGER_BONE)
                    : List.of(CONTACT_BONE, MESSENGER_BONE, ELECTRONIC_BONE);
            for (var bone : bones) {
                var endpoint = new OverheadLineEndpoint(level.dimension(), pos, bone, null);
                var resolved = resolve(level, state, endpoint, kind);
                if (resolved == null) continue;
                if (points.stream().anyMatch(point -> point.distanceToSqr(resolved.primary()) < 1.0e-8)) continue;
                candidates.add(endpoint);
                points.add(resolved.primary());
            }
            return orderByEye(candidates, points, eye);
        }
        if (kind == OverheadLineWireKind.ELECTRONIC_WIRE && !exclusiveElectronicSlots(state)) {
            var contact = new OverheadLineEndpoint(level.dimension(), pos, CONTACT_BONE, null);
            if (resolve(level, state, contact, kind) != null) return List.of(contact);
        }
        var firstAnchor = resolve(level, state, first, kind);
        if (firstAnchor != null) candidates.add(first);
        if (kind == OverheadLineWireKind.ELECTRONIC_WIRE && exclusiveElectronicSlots(state)) {
            var second = new OverheadLineEndpoint(level.dimension(), pos, ELECTRONIC_SECOND_BONE, null);
            var secondAnchor = resolve(level, state, second, kind);
            if (secondAnchor != null && (firstAnchor == null
                    || firstAnchor.primary().distanceToSqr(secondAnchor.primary()) >= 1.0e-8)) {
                candidates.add(second);
            }
        }
        return List.copyOf(candidates);
    }

    /** The ordered C/C2 hanger endpoints for the held wire kind before visual ordering. */
    static List<OverheadLineEndpoint> armCandidates(BlockPos pos, ResourceKey<Level> dimension,
                                                    OverheadLineWireKind kind, int armCount) {
        String base = kind == OverheadLineWireKind.OVERHEAD_LINE_WIRE ? MESSENGER_BONE
                : kind == OverheadLineWireKind.STEEL_STRING ? MESSENGER_BONE : CONTACT_BONE;
        return armCandidates(pos, dimension, armCount, base);
    }

    private static List<OverheadLineEndpoint> armCandidates(BlockPos pos, ResourceKey<Level> dimension,
                                                             int armCount, String base) {
        var candidates = new ArrayList<OverheadLineEndpoint>(armCount);
        for (int arm = 0; arm < armCount; arm++) {
            candidates.add(new OverheadLineEndpoint(dimension, pos, OverheadSupportType.armBone(base, arm), null));
        }
        return List.copyOf(candidates);
    }

    private static List<OverheadLineEndpoint> compositeCandidates(Level level, BlockState state, BlockPos pos,
                                                                  OverheadLineWireKind kind, @Nullable Vec3 eye) {
        var type = OverheadSupportType.find(state);
        if (type == null || !type.isComposite()) return List.of();
        var candidates = new ArrayList<OverheadLineEndpoint>(type.armCount());
        var points = new ArrayList<Vec3>(type.armCount());
        var bases = kind == OverheadLineWireKind.STEEL_STRING
                ? List.of(CONTACT_BONE, MESSENGER_BONE)
                : List.of(kind == OverheadLineWireKind.OVERHEAD_LINE_WIRE ? MESSENGER_BONE : CONTACT_BONE);
        for (var base : bases) {
            for (var endpoint : armCandidates(pos, level.dimension(), type.armCount(), base)) {
                var resolved = resolve(level, state, endpoint, kind);
                if (resolved == null) continue;
                candidates.add(endpoint);
                points.add(resolved.primary());
            }
        }
        return orderByEye(candidates, points, eye);
    }

    /** Stable nearest-first ordering; ties and a missing eye preserve the declared arm order. */
    static List<OverheadLineEndpoint> orderByEye(List<OverheadLineEndpoint> candidates,
                                                  List<Vec3> anchorPoints, @Nullable Vec3 eye) {
        if (candidates.size() != anchorPoints.size())
            throw new IllegalArgumentException("Candidate and anchor point counts must match");
        if (eye == null || candidates.size() < 2) return List.copyOf(candidates);
        var order = new ArrayList<Integer>(candidates.size());
        for (int i = 0; i < candidates.size(); i++) order.add(i);
        order.sort((a, b) -> {
            int compared = Double.compare(anchorPoints.get(a).distanceToSqr(eye),
                    anchorPoints.get(b).distanceToSqr(eye));
            return compared != 0 ? compared : Integer.compare(a, b);
        });
        return order.stream().map(candidates::get).toList();
    }

    /**
     * Keeps a first-click selected hanger on the second click while it is still a valid free
     * candidate; otherwise falls back to the first free candidate in the supplied order.
     */
    public static OverheadLineEndpoint retainOrAvailable(@Nullable OverheadLineEndpoint selected,
                                                          List<OverheadLineEndpoint> candidates,
                                                          OverheadLineWireKind kind,
                                                          OverheadLineSavedData data,
                                                          boolean exclusive) {
        if (candidates.isEmpty()) throw new IllegalArgumentException("No installation candidates");
        OverheadLineEndpoint chosen = selected != null && candidates.contains(selected) ? selected : null;
        if (chosen != null && (!exclusive || !data.isAnchorOccupied(chosen, kind))) return chosen;
        var available = firstAvailable(candidates, kind, data, exclusive);
        if (available != null) return available;
        return chosen != null ? chosen : candidates.getFirst();
    }

    /** Client-safe preview counterpart using a cached support index instead of server storage. */
    public static OverheadLineEndpoint retainOrAvailable(@Nullable OverheadLineEndpoint selected,
                                                          List<OverheadLineEndpoint> candidates,
                                                          OverheadLineWireKind kind,
                                                          WireConnectionRules.Index existing,
                                                          boolean exclusive) {
        if (candidates.isEmpty()) throw new IllegalArgumentException("No installation candidates");
        OverheadLineEndpoint chosen = selected != null && candidates.contains(selected) ? selected : null;
        if (chosen != null && (!exclusive || !WireConnectionRules.isAnchorOccupied(existing, chosen, kind))) return chosen;
        var available = firstAvailable(candidates, kind, existing, exclusive);
        if (available != null) return available;
        return chosen != null ? chosen : candidates.getFirst();
    }

    /** Client-safe preview counterpart using the synced connection set instead of server storage. */
    public static OverheadLineEndpoint retainOrAvailable(@Nullable OverheadLineEndpoint selected,
                                                          List<OverheadLineEndpoint> candidates,
                                                          OverheadLineWireKind kind,
                                                          Collection<OverheadLineConnection> existing,
                                                          boolean exclusive) {
        return retainOrAvailable(selected, candidates, kind, new WireConnectionRules.Index(existing), exclusive);
    }

    /** The declared policy survives a missing/broken marker instead of silently allowing overlaps. */
    public static boolean exclusiveElectronicSlots(Level level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && exclusiveElectronicSlots(chunk.getBlockState(pos));
    }

    private static boolean exclusiveElectronicSlots(BlockState state) {
        return state.getBlock() instanceof ModelledOverheadSupportBlock model && model.electronicWireSlots() > 1;
    }

    /** Re-evaluated on the second click; the first click does not reserve a slot for that player. */
    public static @Nullable OverheadLineEndpoint firstAvailable(List<OverheadLineEndpoint> candidates,
                                                               OverheadLineWireKind kind,
                                                               OverheadLineSavedData data, boolean exclusive) {
        if (!data.isReadable()) return null;
        for (var candidate : candidates) {
            if (!exclusive || !data.isAnchorOccupied(candidate, kind)) return candidate;
        }
        return null;
    }

    public static @Nullable OverheadLineEndpoint firstAvailable(List<OverheadLineEndpoint> candidates,
                                                               OverheadLineWireKind kind,
                                                               WireConnectionRules.Index existing,
                                                               boolean exclusive) {
        for (var candidate : candidates) {
            if (!exclusive || !WireConnectionRules.isAnchorOccupied(existing, candidate, kind)) return candidate;
        }
        return null;
    }

    public static @Nullable OverheadLineEndpoint firstAvailable(List<OverheadLineEndpoint> candidates,
                                                               OverheadLineWireKind kind,
                                                               Collection<OverheadLineConnection> existing,
                                                               boolean exclusive) {
        return firstAvailable(candidates, kind, new WireConnectionRules.Index(existing), exclusive);
    }

    /** Old slot-one aliases must occupy the same physical point as the canonical saved name. */
    public static @Nullable String canonicalBone(@Nullable String bone) {
        return "electronicwire1".equals(bone) ? ELECTRONIC_BONE : bone;
    }

    public static @Nullable Resolved resolveLoaded(Level level, OverheadLineEndpoint endpoint, OverheadLineWireKind kind) {
        if (!level.dimension().equals(endpoint.dimension())) return null;
        BlockPos pos = endpoint.blockPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : resolve(level, chunk.getBlockState(pos), endpoint, kind);
    }

    public static @Nullable Resolved resolve(BlockGetter level, BlockState state, OverheadLineEndpoint endpoint,
                                             OverheadLineWireKind kind) {
        return resolve(level, state, endpoint);
    }

    private static @Nullable Resolved resolve(BlockGetter level, BlockState state, OverheadLineEndpoint endpoint) {
        if (!(state.getBlock() instanceof NormalOverheadSupportBlock support)) return null;
        BlockPos pos = endpoint.blockPos();
        if (!endpoint.named()) {
            // Legacy indexed anchors are temporarily disabled.
            return null;
        }
        if (!(support instanceof ModelledOverheadSupportBlock model)) return null;
        if (contactOnly(state, endpoint)) {
            return model.resolveBoneAnchor(level, pos, state, endpoint.contactBone())
                    .map(point -> Resolved.contactOnly(point, support.getConnectionMax())).orElse(null);
        }
        Vec3 primary = model.resolveBoneAnchor(level, pos, state, endpoint.bone()).orElse(null);
        if (primary == null) return null;
        Vec3 contact = null;
        if (endpoint.contactBone() != null) {
            contact = model.resolveBoneAnchor(level, pos, state, endpoint.contactBone()).orElse(null);
            if (contact == null || contact.distanceToSqr(primary) < 1.0e-8) return null;
        }
        return new Resolved(primary, contact, support.getConnectionMax());
    }

    /** Resolves this support's post-edit anchors for a support adjustment before it is committed. */
    public static @Nullable Resolved resolveEdited(ModelledOverheadSupportBlock support, BlockPos pos,
                                                   BlockState state, OverheadLineEndpoint endpoint,
                                                   OverheadSupportAdjustment adjustment) {
        return resolveEdited(support, pos, state, endpoint,
                new OverheadSupportAdjustments(adjustment, OverheadSupportAdjustment.ZERO));
    }

    /** Resolves one edited hanger by its named arm; other hangers use the other adjustment. */
    public static @Nullable Resolved resolveEdited(ModelledOverheadSupportBlock support, BlockPos pos,
                                                   BlockState state, OverheadLineEndpoint endpoint,
                                                   OverheadSupportAdjustments adjustment) {
        if (!endpoint.named()) return null;
        if (contactOnly(state, endpoint)) {
            return support.resolveEditedAnchor(pos, state, endpoint.contactBone(), adjustment)
                    .map(point -> Resolved.contactOnly(point, support.getConnectionMax())).orElse(null);
        }
        var main = support.resolveEditedAnchor(pos, state, endpoint.bone(), adjustment);
        if (main.isEmpty()) return null;
        Vec3 contact = null;
        if (endpoint.contactBone() != null) {
            var resolved = support.resolveEditedAnchor(pos, state, endpoint.contactBone(), adjustment);
            if (resolved.isEmpty() || resolved.get().distanceToSqr(main.get()) < 1.0e-8) return null;
            contact = resolved.get();
        }
        return new Resolved(main.get(), contact, support.getConnectionMax());
    }

    /** Resolves this support's post-edit anchors for a legacy hanger edit before it is committed. */
    public static @Nullable Resolved resolveEdited(ModelledOverheadSupportBlock support, BlockPos pos,
                                                   BlockState state, OverheadLineEndpoint endpoint,
                                                   OverheadModelPose.Adjustment root, HangerAdjustment edit) {
        if (!endpoint.named()) return null;
        if (contactOnly(state, endpoint)) {
            return support.resolveEditedAnchor(pos, state, endpoint.contactBone(), root, edit)
                    .map(point -> Resolved.contactOnly(point, support.getConnectionMax())).orElse(null);
        }
        var main = support.resolveEditedAnchor(pos, state, endpoint.bone(), root, edit);
        if (main.isEmpty()) return null;
        Vec3 contact = null;
        if (endpoint.contactBone() != null) {
            var resolved = support.resolveEditedAnchor(pos, state, endpoint.contactBone(), root, edit);
            if (resolved.isEmpty() || resolved.get().distanceToSqr(main.get()) < 1.0e-8) return null;
            contact = resolved.get();
        }
        return new Resolved(main.get(), contact, support.getConnectionMax());
    }

    /**
     * Resolves an endpoint of the other support for a server-side wire edit. Loading its chunk
     * synchronously keeps the stored length authoritative instead of silently keeping a stale one
     * when the neighbour chunk is unloaded. A failed or unavailable load resolves to null so the
     * caller can reject the edit without changing the world.
     */
    public static @Nullable Resolved resolveServer(ServerLevel level, OverheadLineEndpoint endpoint) {
        if (!level.dimension().equals(endpoint.dimension())) return null;
        BlockPos pos = endpoint.blockPos();
        try {
            level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        } catch (RuntimeException unavailable) {
            return null;
        }
        return resolve(level, level.getBlockState(pos), endpoint);
    }

    private static boolean contactOnly(BlockState state, OverheadLineEndpoint endpoint) {
        var type = OverheadSupportType.find(state);
        return endpoint.contactBone() != null && type != null && !type.supportsMessenger();
    }

    public record Resolved(Vec3 primary, @Nullable Vec3 contact, int connectionMax, boolean contactOnly) {
        public Resolved(Vec3 primary, @Nullable Vec3 contact, int connectionMax) {
            this(primary, contact, connectionMax, false);
        }

        static Resolved contactOnly(Vec3 point, int max) {
            return new Resolved(point, point, max, true);
        }
    }

    /** Preserve endpoint IDs for saves and refunds. A lone contact wire uses the single cable solver. */
    public record Span(WireSpanSimulation.Endpoints pins, boolean contactOnly) {
        public static Span between(Resolved from, Resolved to) {
            if (from.contactOnly || to.contactOnly) {
                if (from.contact == null || to.contact == null) throw new IllegalArgumentException("Missing contact pin");
                return new Span(new WireSpanSimulation.Endpoints(from.contact, to.contact, null, null), true);
            }
            return new Span(new WireSpanSimulation.Endpoints(from.primary, to.primary, from.contact, to.contact), false);
        }

        public OverheadLineMaterial material(OverheadLineMaterial original) {
            return contactOnly && original != OverheadLineMaterial.STEEL_WIRE
                    ? OverheadLineMaterial.CONTACT : original;
        }

        public WireSpanSimulation.Installation install(OverheadLineMaterial original) {
            return WireSpanSimulation.install(pins, material(original));
        }

        public WireSpanSimulation.Installation restore(WireSpanSimulation.Installation saved) {
            if (contactOnly && saved.contactLength() > 0) {
                return new WireSpanSimulation.Installation(saved.contactLength(), 0, List.of());
            }
            if (pins.railway() && saved.contactLength() == 0) {
                return WireSpanSimulation.install(pins, OverheadLineMaterial.MESSENGER);
            }
            return saved;
        }
    }
}
