package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Name/context entry only; closing returns to the existing world draft. */
final class SurveyDialog extends Screen {
    private final SurveyToolState snapshot;
    private EditBox name;
    private int line;
    private RouteService.Direction direction = RouteService.Direction.DOWN;
    private boolean sent;
    SurveyDialog(SurveyToolState state) {
        super(Component.literal(switch(state.dialog()) { case "context" -> "选择线路和行别"; case "signal" -> "信号机编号"; default -> "股道名称"; }));
        snapshot = state;
        if (state.dialog().equals("context")) {
            var parts=state.value().split("/",-1);
            if(parts.length==2) {
                for(int i=0;i<state.lines().size();i++) if(state.lines().get(i).id().toString().equals(parts[0])) line=i;
                var parsed = RouteService.Direction.parse(parts[1]);
                if (parsed != null) direction = parsed;
            }
        }
    }
    boolean owns(java.util.UUID document) { return snapshot.document().equals(document); }

    @Override protected void init() {
        int x=width/2-120, y=height/2-38;
        if (snapshot.dialog().equals("context")) {
            var choose = Button.builder(Component.literal(snapshot.lines().isEmpty() ? "请先在图纸中放入正式线路卡" : snapshot.lines().get(line).name()), b -> {
                line=(line+1)%snapshot.lines().size(); b.setMessage(Component.literal(snapshot.lines().get(line).name()));
            }).bounds(x,y,240,20).build(); choose.active=!snapshot.lines().isEmpty(); addRenderableWidget(choose);
            var dirs = RouteService.Direction.values();
            var dirButtons = new Button[dirs.length];
            int gap = 4, bw = (240 - gap * (dirs.length - 1)) / dirs.length;
            for (int i = 0; i < dirs.length; i++) {
                var d = dirs[i];
                int bx = x + i * (bw + gap);
                int w = i == dirs.length - 1 ? 240 - i * (bw + gap) : bw;
                dirButtons[i] =
                        addRenderableWidget(
                                Button.builder(
                                                Component.literal(d.label),
                                                b -> {
                                                    direction = d;
                                                    for (int j = 0; j < dirs.length; j++)
                                                        dirButtons[j].active = dirs[j] != direction;
                                                })
                                        .bounds(bx, y + 24, w, 20)
                                        .build());
                dirButtons[i].active = d != direction;
            }
        } else {
            name = new EditBox(font,x,y+12,240,20,Component.literal(snapshot.dialog().equals("signal")?"编号":"名称"));
            name.setMaxLength(snapshot.dialog().equals("signal")?32:60); name.setValue(snapshot.value()); addRenderableWidget(name); setInitialFocus(name);
        }
        var save=Button.builder(Component.literal("保存"), b -> answer()).bounds(x,y+52,116,20).build();
        save.active=!snapshot.dialog().equals("context") || !snapshot.lines().isEmpty(); addRenderableWidget(save);
        addRenderableWidget(Button.builder(Component.literal("取消"),b -> onClose()).bounds(x+124,y+52,116,20).build());
    }
    private void answer() {
        String value = name!=null ? name.getValue() : snapshot.lines().get(line).id()+"/"+direction.token;
        send(SurveyInput.Op.ANSWER,value); minecraft.setScreen(null);
    }
    private void send(SurveyInput.Op op,String value) {
        sent=true;
        PacketDistributor.sendToServer(new SurveyInput(op,snapshot.document(),null,null,0,value,snapshot.dialogId()));
    }
    @Override public void onClose() { if(!sent) send(SurveyInput.Op.DISMISS,""); super.onClose(); }
    @Override public void removed() { if(!sent) send(SurveyInput.Op.DISMISS,""); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g,int mouseX,int mouseY,float partialTick) {
        super.renderBackground(g,mouseX,mouseY,partialTick);
        panel(g);
    }
    void preview(GuiGraphics g,String text,boolean save,float partial){
        if(name != null) { name.setFocused(false); name.setValue(text); }
        panel(g);
        for(var entry:renderables) entry.render(g,save ? width/2-62:-1,height/2+20,partial);
    }
    private void panel(GuiGraphics g){
        g.fill(width/2-132,height/2-68,width/2+132,height/2+50,0xf020252b);
        g.drawCenteredString(font,title,width/2,height/2-56,0xffffff);
    }
    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float partialTick) {
        super.render(g,mouseX,mouseY,partialTick);
        String status=SurveyClient.current()?SurveyClient.state.message():snapshot.message();
        if(!status.isBlank()) g.drawCenteredString(font,SurveyClient.fit(status,width-20),width/2,height/2+58,0xffffcc66);
    }
}
