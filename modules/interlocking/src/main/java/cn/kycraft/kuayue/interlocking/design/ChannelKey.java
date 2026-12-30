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
        RETURN,
        JG1,
        JG2,
        JG3,
        LQ1,
        LQ2,
        LQ3,
        ASP_H,
        ASP_HB,
        ASP_U,
        ASP_UU,
        ASP_UUS,
        ASP_LU,
        ASP_L,
        ASP_OPEN,
        DIR,
        LQ_REST,
        NEXT_OPEN,
        NEXT_ADVANCE,
        CLEAR2,
        CLEAR3,
        FAJ,
        FSJ,
        KXJ,
        RECEIVE,
        SEND,
        SUPERVISION,
        ALLOW_CHANGE,
        TOTAL_AUX,
        RECEIVE_AUX,
        SEND_AUX;

        /** Entry signal repeater members, identical for relay and computer stations. */
        public String indication() {
            return switch (this) {
                case ASP_OPEN -> "开放";
                case ASP_H, ASP_HB, ASP_U, ASP_UU, ASP_UUS, ASP_LU, ASP_L -> "显示 " + name().substring(4);
                default -> "";
            };
        }

        public boolean isLineSide() {
            return switch (this) {
                case JG1,
                        JG2,
                        JG3,
                        LQ1,
                        LQ2,
                        LQ3,
                        ASP_H,
                        ASP_HB,
                        ASP_U,
                        ASP_UU,
                        ASP_UUS,
                        ASP_LU,
                        ASP_L,
                        ASP_OPEN,
                        DIR, LQ_REST, NEXT_OPEN, NEXT_ADVANCE, CLEAR2, CLEAR3,
                        FAJ, FSJ, KXJ, RECEIVE, SEND, SUPERVISION, ALLOW_CHANGE,
                        TOTAL_AUX, RECEIVE_AUX, SEND_AUX -> true;
                default -> false;
            };
        }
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
