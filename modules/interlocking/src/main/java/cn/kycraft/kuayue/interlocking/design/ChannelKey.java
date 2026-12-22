package cn.kycraft.kuayue.interlocking.design;

import java.util.Objects;
import java.util.UUID;

/** Disjoint local station ports and ordinary shared field contacts. */
public record ChannelKey(String dimension, String boundary, String slot, LocalPort local) {
    public enum Port {
        POS,
        NEG,
        DEPART,
        RESTORE,
        READY,
        AXLE,
        BUSY,
        RETURN
    }

    public enum Direction {
        TX,
        RX
    }

    public record LocalPort(UUID terminalId, Port port, Direction direction) {
        public LocalPort {
            Objects.requireNonNull(terminalId);
            Objects.requireNonNull(port);
            Objects.requireNonNull(direction);
        }
    }

    public ChannelKey {
        if (dimension == null || dimension.isBlank()) throw new IllegalArgumentException("缺少维度");
        if (local == null) {
            if (boundary == null
                    || boundary.isBlank()
                    || slot == null
                    || slot.isBlank()
                    || boundary.contains("->")
                    || boundary.contains(":unlinked"))
                throw new IllegalArgumentException("现场接点地址无效");
        } else if (boundary != null || slot != null) throw new IllegalArgumentException("端子地址重复");
    }

    public ChannelKey(String dimension, String boundary, String slot) {
        this(dimension, boundary, slot, null);
    }

    public static ChannelKey device(String dimension, String address, String port) {
        if (port == null || port.isBlank()) throw new IllegalArgumentException("缺少接点");
        return new ChannelKey(dimension, address, "field:" + port);
    }

    public static ChannelKey approach(String dimension, String boundary) {
        if (boundary == null || boundary.isBlank()) throw new IllegalArgumentException("接近区段缺少分界");
        var id = UUID.nameUUIDFromBytes(boundary.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return device(dimension, id.toString(), "接近占用");
    }

    public static ChannelKey terminal(String dim, UUID id, Port port, Direction direction) {
        return new ChannelKey(dim, null, null, new LocalPort(id, port, direction));
    }

    public ChannelKey opposite(UUID target) {
        return terminal(
                dimension,
                target,
                local.port,
                local.direction == Direction.TX ? Direction.RX : Direction.TX);
    }
}
