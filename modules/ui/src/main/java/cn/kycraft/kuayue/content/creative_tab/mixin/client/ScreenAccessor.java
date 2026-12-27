package cn.kycraft.kuayue.content.creative_tab.mixin.client;

import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** Invokers and accessors used to attach and detach screen-side creative tab widgets. */
@Mixin(Screen.class)
public interface ScreenAccessor {

    @Invoker("addRenderableWidget")
    <T extends GuiEventListener & Renderable & NarratableEntry> T kuayueos$addRenderableWidget(T widget);

    @Invoker("addRenderableOnly")
    <T extends Renderable> T kuayueos$addRenderableOnly(T renderable);

    @Invoker("removeWidget")
    void kuayueos$removeWidget(GuiEventListener listener);

    @Accessor("renderables")
    List<Renderable> kuayueos$getRenderables();
}
