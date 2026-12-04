package cn.kycraft.kuayue.signage.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

/**
 * Non-fullscreen floating window base for signage editors:
 * <ul>
 *   <li>No fullscreen dim/blur backdrop so the live world remains visible behind the window</li>
 *   <li>Drag the title bar to reposition the window freely</li>
 *   <li>Drag the right edge, bottom edge, or bottom-right corner handle to resize width and height independently</li>
 * </ul>
 */
public abstract class ResizableSignageScreen<T extends AbstractContainerMenu> extends AbstractContainerScreen<T> {

    protected static final int TITLE_BAR_HEIGHT = 20;
    private static final int RESIZE_GRAB = 8;

    private final int minWidth;
    private final int minHeight;

    private boolean positionInitialized;
    private boolean draggingWindow;
    private boolean resizingRight;
    private boolean resizingBottom;

    private double dragStartMouseX;
    private double dragStartMouseY;
    private int dragStartLeft;
    private int dragStartTop;
    private int dragStartWidth;
    private int dragStartHeight;

    protected ResizableSignageScreen(
            T menu,
            Inventory playerInventory,
            Component title,
            int initialWidth,
            int initialHeight,
            int minWidth,
            int minHeight
    ) {
        super(menu, playerInventory, title);
        this.imageWidth = initialWidth;
        this.imageHeight = initialHeight;
        this.minWidth = minWidth;
        this.minHeight = minHeight;
    }

    @Override
    protected void init() {
        this.imageWidth = Mth.clamp(this.imageWidth, minWidth, Math.max(minWidth, this.width - 16));
        this.imageHeight = Mth.clamp(this.imageHeight, minHeight, Math.max(minHeight, this.height - 16));
        if (!positionInitialized) {
            this.leftPos = (this.width - this.imageWidth) / 2;
            this.topPos = (this.height - this.imageHeight) / 2;
            positionInitialized = true;
        } else {
            this.leftPos = Mth.clamp(this.leftPos, 4, Math.max(4, this.width - this.imageWidth - 4));
            this.topPos = Mth.clamp(this.topPos, 4, Math.max(4, this.height - this.imageHeight - 4));
        }
        initWidgets();
        layoutWidgets();
    }

    /** Create widgets once per {@link #init()}; positions/sizes are assigned in {@link #layoutWidgets()}. */
    protected abstract void initWidgets();

    /** Recompute widget bounds whenever the window is moved or resized. */
    protected abstract void layoutWidgets();

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // Intentionally skip fullscreen dim/blur; only render the floating window frame.
        this.renderBg(guiGraphics, partialTick, mouseX, mouseY);
    }

    protected void renderWindowFrame(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;
        int right = left + this.imageWidth;
        int bottom = top + this.imageHeight;

        // Window body + title bar
        guiGraphics.fill(left, top, right, bottom, 0xE622252A);
        guiGraphics.fill(left, top, right, top + TITLE_BAR_HEIGHT, 0xF02D323B);
        guiGraphics.renderOutline(left, top, this.imageWidth, this.imageHeight, 0xFF6B7485);
        guiGraphics.hLine(left + 1, right - 2, top + TITLE_BAR_HEIGHT, 0xFF4B5260);

        // Bottom-right resize grip
        boolean overCorner = isOverRightEdge(mouseX, mouseY) || isOverBottomEdge(mouseX, mouseY);
        int gripColor = (overCorner || resizingRight || resizingBottom) ? 0xFFFFFFFF : 0xAA9AA5B8;
        for (int i = 0; i < 3; i++) {
            int offset = 3 + i * 3;
            guiGraphics.fill(right - offset - 1, bottom - 2, right - offset, bottom - 1, gripColor);
            guiGraphics.fill(right - 2, bottom - offset - 1, right - 1, bottom - offset, gripColor);
            if (i < 2) {
                guiGraphics.fill(right - offset + 1, bottom - offset + 1, right - offset + 2, bottom - offset + 2, gripColor);
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            boolean overRight = isOverRightEdge(mouseX, mouseY);
            boolean overBottom = isOverBottomEdge(mouseX, mouseY);
            if (overRight || overBottom) {
                resizingRight = overRight;
                resizingBottom = overBottom;
                dragStartMouseX = mouseX;
                dragStartMouseY = mouseY;
                dragStartWidth = this.imageWidth;
                dragStartHeight = this.imageHeight;
                return true;
            }
            if (isOverTitleBar(mouseX, mouseY)) {
                draggingWindow = true;
                dragStartMouseX = mouseX;
                dragStartMouseY = mouseY;
                dragStartLeft = this.leftPos;
                dragStartTop = this.topPos;
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0) {
            if (resizingRight || resizingBottom) {
                if (resizingRight) {
                    int maxW = Math.max(minWidth, this.width - this.leftPos - 4);
                    this.imageWidth = Mth.clamp(dragStartWidth + (int) Math.round(mouseX - dragStartMouseX), minWidth, maxW);
                }
                if (resizingBottom) {
                    int maxH = Math.max(minHeight, this.height - this.topPos - 4);
                    this.imageHeight = Mth.clamp(dragStartHeight + (int) Math.round(mouseY - dragStartMouseY), minHeight, maxH);
                }
                layoutWidgets();
                return true;
            }
            if (draggingWindow) {
                int maxLeft = Math.max(4, this.width - this.imageWidth - 4);
                int maxTop = Math.max(4, this.height - this.imageHeight - 4);
                this.leftPos = Mth.clamp(dragStartLeft + (int) Math.round(mouseX - dragStartMouseX), 4, maxLeft);
                this.topPos = Mth.clamp(dragStartTop + (int) Math.round(mouseY - dragStartMouseY), 4, maxTop);
                layoutWidgets();
                return true;
            }
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && (draggingWindow || resizingRight || resizingBottom)) {
            draggingWindow = false;
            resizingRight = false;
            resizingBottom = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private boolean isOverTitleBar(double mouseX, double mouseY) {
        return mouseX >= this.leftPos && mouseX <= this.leftPos + this.imageWidth
                && mouseY >= this.topPos && mouseY <= this.topPos + TITLE_BAR_HEIGHT;
    }

    private boolean isOverRightEdge(double mouseX, double mouseY) {
        int right = this.leftPos + this.imageWidth;
        return mouseX >= right - RESIZE_GRAB && mouseX <= right + 3
                && mouseY >= this.topPos + TITLE_BAR_HEIGHT && mouseY <= this.topPos + this.imageHeight + 3;
    }

    private boolean isOverBottomEdge(double mouseX, double mouseY) {
        int bottom = this.topPos + this.imageHeight;
        return mouseY >= bottom - RESIZE_GRAB && mouseY <= bottom + 3
                && mouseX >= this.leftPos && mouseX <= this.leftPos + this.imageWidth + 3;
    }
}
