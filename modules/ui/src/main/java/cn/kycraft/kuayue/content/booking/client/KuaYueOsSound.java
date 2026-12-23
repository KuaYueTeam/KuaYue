package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

enum KuaYueOsSound {
    STARTUP("startup"),
    DOUBLE_CLICK("start"),
    LOGOUT("logout"),
    CHORD("chord"),
    DING("ding"),
    RECYCLE("recycle"),
    CHIMES("chimes"),
    NOTIFY("notify");

    private final SoundEvent event;

    KuaYueOsSound(String filename) {
        event = SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("kuayue", "os." + filename));
    }

    void play() {
        if (!KuaYueOsSettings.current().enabled(KuaYueOsSettings.Feature.SOUNDS)) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, 1f, 0.7f));
    }
}
