package cn.kycraft.kuayue.content.creative_tab.mixin.client;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Accessors for the panel geometry fields the KuaYue creative tab needs to resize itself. */
@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {

    @Accessor("leftPos")
    int kuayueos$getLeftPos();

    @Accessor("leftPos")
    void kuayueos$setLeftPos(int leftPos);

    @Accessor("topPos")
    int kuayueos$getTopPos();

    @Accessor("topPos")
    void kuayueos$setTopPos(int topPos);

    @Accessor("imageWidth")
    int kuayueos$getImageWidth();

    @Accessor("imageHeight")
    int kuayueos$getImageHeight();

    @Accessor("imageHeight")
    void kuayueos$setImageHeight(int imageHeight);
}
