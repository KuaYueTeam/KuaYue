package cn.kycraft.kuayue.driving.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Shared 16-pixel tools. Tile indices refer to the resource pack, independent of enum order. */
public enum OfficeIcon {
    OPEN(0),
    SAVE(1),
    CUT(2),
    COPY(3),
    PASTE(4),
    BRANCH(5),
    ACTIVE_BRANCH(6),
    APPLICATION(7),
    DOCUMENT(8),
    MINIMIZE(9),
    RESTORE(10),
    CLOSE(11),
    MAXIMIZE(12),
    APP(15),
    NOTICE(16),
    TRANSFER_READER(17),
    TRANSFER_CARD(18),
    RETURN(19),
    CARD_CHECK(20),
    DUTY(21),
    SCREEN_WRITE(22),
    EXIT(23),
    WRITE(24),
    SAVE_CARD(25),
    ERASE(26),
    HELP(27),
    READ_NOTICE(28),
    SAVE_NOTICE(29),
    WRITE_NOTICE(30),
    PRINT(31),
    NAV_FIRST(32),
    NAV_PREVIOUS(33),
    NAV_NEXT(34),
    NAV_LAST(35),
    NAV_ADD(36),
    NAV_DELETE(37),
    NAV_EDIT(38),
    NAV_COMMIT(39),
    NAV_CANCEL(40),
    NAV_REFRESH(41),
    CHECKBOX(42),
    READBACK(43),
    PROFILE(44);

    private static final ResourceLocation ATLAS =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/office/tools.png");
    private final int u, v;

    OfficeIcon(int tile) {
        u = tile % 8 * 16;
        v = tile / 8 * 16;
    }

    public void draw(GuiGraphics graphics, int x, int y) {
        graphics.blit(ATLAS, x, y, 16, 16, u, v, 16, 16, 128, 96);
    }
}
