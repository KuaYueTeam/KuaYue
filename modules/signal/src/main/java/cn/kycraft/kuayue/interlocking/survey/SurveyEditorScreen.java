package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.client.ui.WorkspaceViewport;

import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Hosts the held drawing in the game window. The inventory menu owns its transport session. */
final class SurveyEditorScreen extends ModularUIScreen {
    private final SurveyWorkspaceLayout workspace;
    private final PaperUI paperUI;
    private float scale;

    /** LDLib dispatches to the previous render's hover. Target the actual press even between frames. */
    private static final class PaperUI extends ModularUI {
        private UIElement pointerTarget;

        PaperUI(SurveyWorkspaceLayout workspace) {
            super(UI.of(new EditorWindow(() -> workspace), StylesheetManager.GDP));
            shouldCloseOnKeyInventory(false);
        }

        // Use the public hit test available since 2.2.19. LDLib still owns focus, dragging and bubbling.
        boolean at(double x, double y, BooleanSupplier dispatch) {
            var root = ui.rootElement;
            var mouse = root.getLocalMouse((float) x, (float) y);
            var hit = root.hitTest(mouse.x, mouse.y);
            pointerTarget = hit == null ? root : hit.getA();
            try {
                return dispatch.getAsBoolean();
            } finally {
                pointerTarget = null;
            }
        }

        @Override
        public UIElement getLastHoveredElement() {
            return pointerTarget != null ? pointerTarget : super.getLastHoveredElement();
        }
    }

    SurveyEditorScreen(UUID paper, long session) {
        this(new SurveyWorkspaceLayout(paper, session));
    }

    private SurveyEditorScreen(SurveyWorkspaceLayout workspace) {
        this(workspace, new PaperUI(workspace));
    }

    private SurveyEditorScreen(SurveyWorkspaceLayout workspace, PaperUI ui) {
        super(ui, Component.literal("站点平面图"));
        this.paperUI = ui;
        this.workspace = workspace;
        // A held paper closes when its owner changes hands or leaves. Do not detach its session.
        workspace.buttonContainer.getChildren().stream()
                .filter(b -> "editor_host_toggle".equals(b.getId()))
                .findFirst().ifPresent(UIElement::removeSelf);
    }

    boolean owns(UUID id) {
        return workspace.owns(id);
    }

    @Override
    public void init() {
        // Size the whole LDLib surface, including its popup layer and dock targets, in drawing units.
        var viewport = WorkspaceViewport.fit(width, height, minecraft.getWindow().getGuiScale());
        scale = viewport.scale();
        workspace.sizeDrawing(viewport.extent(height));
        modularUI.setScreen(this);
        modularUI.init(viewport.extent(width), viewport.extent(height));
        setFocused(addRenderableWidget(modularUI.getWidget()));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.pose().pushPose();
        try {
            graphics.pose().scale(scale, scale, 1);
            super.render(graphics, mouseX, mouseY, partialTick);
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return paperUI.at(x, y, () -> super.mouseClicked(x, y, button));
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        return paperUI.at(x, y, () -> super.mouseReleased(x, y, button));
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        return paperUI.at(x, y, () -> super.mouseScrolled(x, y, horizontal, vertical));
    }

    @Override
    public void removed() {
        workspace.leave();
        super.removed();
    }
}
