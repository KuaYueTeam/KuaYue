package cn.kycraft.kuayue.radio;

import static cn.kycraft.kuayue.radio.GsmPanel.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** On-site channel management at the exchange and discovery at the station access terminal. */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class GsmPanelScreen extends Screen {
    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        GsmPanel.receive.bind(
                v -> {
                    var mc = Minecraft.getInstance();
                    if (mc.screen instanceof GsmPanelScreen old
                            && old.view.token().equals(v.token())) {
                        old.view = v;
                        old.confirm = 0;
                        old.rebuildWidgets();
                    } else if (mc.screen == null) mc.setScreen(new GsmPanelScreen(v));
                });
    }

    private GsmPanel.View view;
    private int page, confirm;
    private EditBox name;
    private static final int ROWS = 5;

    private GsmPanelScreen(GsmPanel.View v) {
        super(Component.literal(v.manager() ? "GSM-R 交换机   /   频道管理" : "GSM-R 接入终端   /   选线"));
        view = v;
        for (int i = 0; i < v.channels().size(); i++)
            if (v.channels().get(i).id() == v.selected()) page = i / ROWS;
    }

    private void send(Action action, int id, String text) {
        PacketDistributor.sendToServer(new Edit(view.token(), action, id, text));
    }

    private Button button(String label, int x, int y, int width, Runnable action) {
        return addRenderableWidget(
                Button.builder(Component.literal(label), b -> action.run())
                        .bounds(x, y, width, 18)
                        .build());
    }

    private void flip(int delta) {
        page += delta;
        confirm = 0;
        rebuildWidgets();
    }

    @Override
    protected void init() {
        int x = width / 2 - 139, y = height / 2 - 109;
        page = Math.clamp(page, 0, Math.max(0, (view.channels().size() - 1) / ROWS));
        for (int i = 0; i < ROWS && page * ROWS + i < view.channels().size(); i++) {
            var ch = view.channels().get(page * ROWS + i);
            int id = ch.id();
            if (view.manager()) {
                if (id != GsmNetwork.DEFAULT)
                    button(
                            confirm == id ? "确认删除" : "删除",
                            x + 209,
                            y + 47 + i * 21,
                            64,
                            () -> {
                                if (confirm == id) send(Action.DELETE, id, "");
                                else {
                                    confirm = id;
                                    rebuildWidgets();
                                }
                            });
            } else
                button(
                                        id == view.selected() ? "当前" : "选择",
                                        x + 209,
                                        y + 47 + i * 21,
                                        64,
                                        () -> send(Action.TUNE, id, ""))
                                .active =
                        id != view.selected();
        }
        if (view.manager()) {
            String previous = name == null ? "" : name.getValue();
            name = new EditBox(font, x + 7, y + 155, 198, 18, Component.literal("频道名称"));
            name.setMaxLength(GsmNetwork.NAME_LIMIT);
            name.setHint(Component.literal("输入新频道名称"));
            name.setValue(previous);
            addRenderableWidget(name);
            button("创建", x + 209, y + 155, 64, () -> send(Action.CREATE, 0, name.getValue()));
        }
        button("上页", x + 5, y + 195, 54, () -> flip(-1)).active = page > 0;
        button("下页", x + 64, y + 195, 54, () -> flip(1)).active =
                (page + 1) * ROWS < view.channels().size();
        button("刷新", x + 153, y + 195, 57, () -> send(Action.REFRESH, 0, ""));
        button("关闭", x + 215, y + 195, 58, this::onClose);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        int x = width / 2 - 139, y = height / 2 - 109;
        g.fill(x - 3, y - 3, x + 281, y + 220, 0xff132133);
        g.fill(x - 3, y - 3, x + 281, y + 20, 0xff215077);
        g.drawString(font, title, x + 7, y + 5, 0xffffff);
        g.drawString(
                font,
                (page + 1) + " / " + Math.max(1, (view.channels().size() + ROWS - 1) / ROWS),
                x + 228,
                y + 5,
                0x93dcff);
        g.drawString(font, view.status(), x + 7, y + 29, 0x88e9d7);
        if (view.channels().isEmpty())
            g.drawCenteredString(font, "未发现可用频道", x + 139, y + 90, 0xffcc72);
        for (int i = 0; i < ROWS && page * ROWS + i < view.channels().size(); i++) {
            var c = view.channels().get(page * ROWS + i);
            int top = y + 46 + i * 21;
            g.fill(
                    x + 5,
                    top,
                    x + 273,
                    top + 20,
                    c.id() == view.selected() ? 0xff225451 : 0xff24374b);
            g.drawString(font, "#" + c.id(), x + 10, top + 6, 0x9ebad8);
            g.drawString(font, font.plainSubstrByWidth(c.name(), 158), x + 44, top + 6, 0xffffff);
        }
        if (!view.manager()) g.drawString(font, "同一终端所接电脑共用频道和 G 网号码", x + 8, y + 160, 0xb1cee4);
        g.drawString(font, confirm != 0 ? "删除后已接入设备需重新选线" : view.hint(), x + 7, y + 180, 0xffcc72);
    }
}
