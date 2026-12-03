package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Resolves named model anchors without loading chunks. */
public final class OverheadLineAnchors {
    public static final String MESSENGER_BONE = "overheadlinewirepoint";
    public static final String CONTACT_BONE = "contactwirepoint";
    public static final String ELECTRONIC_BONE = "electronicwire";

    private OverheadLineAnchors() {}

    public static OverheadLineEndpoint forInstallation(Level level, BlockPos pos, OverheadLineWireKind kind) {
        return switch (kind) {
            case OVERHEAD_LINE_WIRE -> new OverheadLineEndpoint(level.dimension(), pos, MESSENGER_BONE, CONTACT_BONE);
            case ELECTRONIC_WIRE -> new OverheadLineEndpoint(level.dimension(), pos, ELECTRONIC_BONE, null);
        };
    }

    public static @Nullable Resolved resolveLoaded(Level level, OverheadLineEndpoint endpoint, OverheadLineWireKind kind) {
        if (!level.dimension().equals(endpoint.dimension())) return null;
        BlockPos pos = endpoint.blockPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : resolve(level, chunk.getBlockState(pos), endpoint, kind);
    }

    public static @Nullable Resolved resolve(Level level, BlockState state, OverheadLineEndpoint endpoint,
                                             OverheadLineWireKind kind) {
        if (!(state.getBlock() instanceof NormalOverheadSupportBlock support)) return null;
        BlockPos pos = endpoint.blockPos();
        if (!endpoint.named()) {
            // Legacy indexed anchors are temporarily disabled.
            // Vec3 primary = support.resolveAnchor(pos, state, endpoint.pointIndex(), kind).orElse(null);
            // return primary == null ? null : new Resolved(primary, null, support.getConnectionMax());
            return null;
        }
        if (!(support instanceof ModelledOverheadSupportBlock model)) return null;
        Vec3 primary = model.resolveBoneAnchor(level, pos, state, endpoint.bone()).orElse(null);
        if (primary == null) return null;
        Vec3 contact = null;
        if (endpoint.contactBone() != null) {
            contact = model.resolveBoneAnchor(level, pos, state, endpoint.contactBone()).orElse(null);
            if (contact == null || contact.distanceToSqr(primary) < 1.0e-8) return null;
        }
        return new Resolved(primary, contact, support.getConnectionMax());
    }

    public record Resolved(Vec3 primary, @Nullable Vec3 contact, int connectionMax) {}
}