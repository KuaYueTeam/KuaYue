package cn.kycraft.kuayue.storage;

import net.minecraft.core.BlockPos;

import java.util.Collection;

/** Common contract for block entities that can be connected using a signal wire. */
public interface DeviceLinkEndpoint {
    enum Role {
        COMPUTER("电脑"),
        PRINTER("图纸扫描打印机"),
        CARD_READER("IC 卡读写器"),
        INTERLOCKING_HOST("CBI 联锁机"),
        INTERFACE_CABINET("6502 接口柜"),
        GSM_R_TERMINAL("GSM-R 接入终端"),
        SERVER_RACK("通用服务器机柜");

        public final String title;

        Role(String title) {
            this.title = title;
        }
    }

    /** Both halves of tall devices share one physical wiring point. */
    default BlockPos wireOrigin(BlockPos hit) { return hit; }

    /** Upper corner of tall devices for adjacency discovery and wire locator bounds. */
    default BlockPos wireUpper(BlockPos origin) { return origin; }

    Role linkRole();

    String linkLabel();

    boolean canLinkTo(DeviceLinkEndpoint other);

    /**
     * Single-host peripherals (such as printers and IC card readers) bind to at most one host:
     * when not explicitly cabled, they auto-connect only if placed adjacent to a single compatible
     * host. Multi-endpoint devices auto-connect to any adjacent compatible peer.
     */
    default boolean singleHost() {
        return linkRole() == Role.PRINTER || linkRole() == Role.CARD_READER;
    }

    /**
     * Symmetrically toggle the link with {@code otherPos}/{@code other}.
     * Returns {@code true} if a new link was created, {@code false} if an existing link was removed.
     */
    boolean toggleLink(BlockPos otherPos, DeviceLinkEndpoint other);

    /** Remove a stored link reference to {@code otherPos} (e.g. when the peer block is removed). */
    void unlink(BlockPos otherPos);

    Collection<BlockPos> linkedPositions();
}
