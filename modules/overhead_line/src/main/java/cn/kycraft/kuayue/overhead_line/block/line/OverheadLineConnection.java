package cn.kycraft.kuayue.overhead_line.block.line;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Dropper;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import cn.kycraft.kuayue.overhead_line.wire.WireDiameter;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Objects;

public record OverheadLineConnection(OverheadLineEndpoint from, OverheadLineEndpoint to, OverheadLineWireKind kind,
                                     OverheadLineMaterial material, boolean straight, double wireDia,
                                     @Nullable Installation installation) implements CustomPacketPayload {
    public static final Type<OverheadLineConnection> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "overhead_line_add"));

    public OverheadLineConnection {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(material, "material");
        WireDiameter.requireValid(wireDia);
        if (!from.dimension().equals(to.dimension())) throw new IllegalArgumentException("Wire endpoints must share a dimension");
        boolean railway = kind == OverheadLineWireKind.OVERHEAD_LINE_WIRE;
        boolean installed = installation != null;
        if (from.named() != installed || to.named() != installed) {
            throw new IllegalArgumentException("Named endpoints require an installation");
        }
        if (straight && (railway || !installed)) throw new IllegalArgumentException("Invalid straight wire mode");
        if (!installed && material != kind.primaryMaterial()) {
            throw new IllegalArgumentException("Invalid legacy wire material");
        }
        if (!installed && wireDia != WireDiameter.DEFAULT) {
            throw new IllegalArgumentException("Invalid legacy wire diameter");
        }
        // Railway spans retain both endpoint names for save identity. With no messenger,
        // primaryLength stores the lone contact cable and contactLength is zero.
        boolean combined = from.contactBone() != null;
        if (installed && (combined != (to.contactBone() != null)
                || (combined && !railway) || (!combined && installation.contactLength() > 0))) {
            throw new IllegalArgumentException("Railway connections require both contact wire anchors and a contact length");
        }

        int order = Long.compare(from.blockPos().asLong(), to.blockPos().asLong());
        if (order == 0 && !installed) order = Integer.compare(from.pointIndex(), to.pointIndex());
        if (order > 0) {
            var swap = from;
            from = to;
            to = swap;
            if (installed && !installation.droppers().isEmpty()) {
                var reversed = new ArrayList<Dropper>(installation.droppers().size());
                for (var dropper : installation.droppers().reversed()) {
                    reversed.add(new Dropper(1.0 - dropper.station(), dropper.length()));
                }
                installation = new Installation(installation.primaryLength(), installation.contactLength(), reversed);
            }
        }
    }

    public OverheadLineConnection(OverheadLineEndpoint from, OverheadLineEndpoint to, OverheadLineWireKind kind,
                                  OverheadLineMaterial material, boolean straight, @Nullable Installation installation) {
        this(from, to, kind, material, straight, WireDiameter.DEFAULT, installation);
    }

    /** Stored pre-simulation connections retain their original index anchors and geometry. */
    public OverheadLineConnection(OverheadLineEndpoint from, OverheadLineEndpoint to, OverheadLineWireKind kind) {
        this(from, to, kind, kind.primaryMaterial(), false, null);
    }

    public OverheadLineConnection inDimension(ResourceKey<Level> dimension) {
        return new OverheadLineConnection(from.inDimension(dimension), to.inDimension(dimension), kind,
                material, straight, wireDia, installation);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, OverheadLineConnection> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public OverheadLineConnection decode(RegistryFriendlyByteBuf buf) {
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, buf.readResourceLocation());
            var kind = buf.readEnum(OverheadLineWireKind.class);
            if (!buf.readBoolean()) {
                var from = new OverheadLineEndpoint(dimension, buf.readBlockPos(), buf.readVarInt());
                var to = new OverheadLineEndpoint(dimension, buf.readBlockPos(), buf.readVarInt());
                return new OverheadLineConnection(from, to, kind);
            }

            var from = readNamedEndpoint(buf, dimension);
            var to = readNamedEndpoint(buf, dimension);
            var material = OverheadLineMaterial.byId(buf.readUtf(32));
            boolean straight = buf.readBoolean();
            double wireDia = WireDiameter.requireValid(buf.readDouble());
            double primaryLength = buf.readDouble();
            double contactLength = buf.readDouble();
            int count = buf.readVarInt();
            if (count < 0 || count > WireSpanSimulation.MAX_DROPPERS) {
                throw new IllegalArgumentException("Invalid overhead line dropper count");
            }
            var droppers = new ArrayList<Dropper>(count);
            for (int i = 0; i < count; i++) droppers.add(new Dropper(buf.readDouble(), buf.readDouble()));
            return new OverheadLineConnection(from, to, kind, material, straight, wireDia,
                    new Installation(primaryLength, contactLength, droppers));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, OverheadLineConnection link) {
            buf.writeResourceLocation(link.from.dimension().location());
            buf.writeEnum(link.kind);
            buf.writeBoolean(link.installation != null);
            if (link.installation == null) {
                buf.writeBlockPos(link.from.blockPos());
                buf.writeVarInt(link.from.pointIndex());
                buf.writeBlockPos(link.to.blockPos());
                buf.writeVarInt(link.to.pointIndex());
                return;
            }

            writeNamedEndpoint(buf, link.from);
            writeNamedEndpoint(buf, link.to);
            buf.writeUtf(link.material.id(), 32);
            buf.writeBoolean(link.straight);
            buf.writeDouble(link.wireDia);
            buf.writeDouble(link.installation.primaryLength());
            buf.writeDouble(link.installation.contactLength());
            buf.writeVarInt(link.installation.droppers().size());
            for (var dropper : link.installation.droppers()) {
                buf.writeDouble(dropper.station());
                buf.writeDouble(dropper.length());
            }
        }
    };

    private static OverheadLineEndpoint readNamedEndpoint(RegistryFriendlyByteBuf buf, ResourceKey<Level> dimension) {
        var pos = buf.readBlockPos();
        String bone = buf.readUtf(OverheadLineEndpoint.MAX_BONE_NAME);
        String contactBone = buf.readBoolean() ? buf.readUtf(OverheadLineEndpoint.MAX_BONE_NAME) : null;
        return new OverheadLineEndpoint(dimension, pos, bone, contactBone);
    }

    private static void writeNamedEndpoint(RegistryFriendlyByteBuf buf, OverheadLineEndpoint endpoint) {
        buf.writeBlockPos(endpoint.blockPos());
        buf.writeUtf(Objects.requireNonNull(endpoint.bone()), OverheadLineEndpoint.MAX_BONE_NAME);
        buf.writeBoolean(endpoint.contactBone() != null);
        if (endpoint.contactBone() != null) buf.writeUtf(endpoint.contactBone(), OverheadLineEndpoint.MAX_BONE_NAME);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
