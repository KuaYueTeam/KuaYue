package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Temporary cursor access while the bound tool key is held; releasing never executes an edit. */
final class SurveyToolbarScreen extends Screen {
    SurveyToolbarScreen() { super(Component.literal("测绘工具")); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partialTick) {
        SurveyClient.drawToolbar(graphics,true);
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical) {
        if(vertical!=0) PacketDistributor.sendToServer(new SurveyInput(SurveyInput.Op.CYCLE,
                SurveyClient.current()?SurveyClient.state.document():null,null,null,vertical>0?1:-1,"",0));
        return true;
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        int index=SurveyClient.toolbarHit(x,y);
        if(index<0 || button!=GLFW.GLFW_MOUSE_BUTTON_LEFT && button!=GLFW.GLFW_MOUSE_BUTTON_RIGHT) return true;
        boolean execute=button==GLFW.GLFW_MOUSE_BUTTON_RIGHT;
        boolean editing=SurveyClient.current() && SurveyClient.state.editing();
        SurveyInput.Op op=editing
                ? execute ? SurveyInput.Op.EXECUTE_ACTION : SurveyInput.Op.SELECT_ACTION
                : execute && index==SurveyToolState.Tool.MAINLINE.ordinal() ? SurveyInput.Op.CONTEXT : SurveyInput.Op.SELECT_TOOL;
        PacketDistributor.sendToServer(new SurveyInput(op,SurveyClient.current()?SurveyClient.state.document():null,
                null,null,index,"",0));
        if(execute) minecraft.setScreen(null);
        return true;
    }
    @Override public boolean keyPressed(int key,int scanCode,int modifiers) {
        if(key==GLFW.GLFW_KEY_ESCAPE) {
            minecraft.setScreen(null); minecraft.pauseGame(false); return true;
        }
        return super.keyPressed(key,scanCode,modifiers);
    }
}
