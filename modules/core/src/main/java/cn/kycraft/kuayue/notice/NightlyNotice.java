package cn.kycraft.kuayue.notice;

import cn.kycraft.kuayue.KuaYue;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import net.neoforged.fml.ModList;

/** Builds the nightly-build warnings and detects nightly mod versions. */
public final class NightlyNotice {
    public static final String CLIENT_MESSAGE_KEY = "kuayue.notice.nightly.message";
    public static final String SERVER_MESSAGE_KEY = "kuayue.notice.nightly.server_message";
    public static final String LINK_KEY = "kuayue.notice.nightly.link";
    public static final String BUG_REPORT_URL =
            "https://github.com/KuaYueTeam/KuaYue/issues/new/choose";

    private NightlyNotice() {
    }

    public static boolean isNightlyVersion(String version) {
        return version != null && version.contains("-nightly-");
    }

    public static boolean isNightlyBuild() {
        return ModList.get()
                .getModContainerById(KuaYue.MODID)
                .map(container -> container.getModInfo().getVersion().toString())
                .map(NightlyNotice::isNightlyVersion)
                .orElse(false);
    }

    public static MutableComponent clientWarning() {
        return warning(CLIENT_MESSAGE_KEY);
    }

    public static MutableComponent serverWarning() {
        return warning(SERVER_MESSAGE_KEY);
    }

    private static MutableComponent warning(String messageKey) {
        Component link = Component.translatable(LINK_KEY)
                .withStyle(style -> style
                        .withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, BUG_REPORT_URL))
                        .withHoverEvent(new HoverEvent(
                                HoverEvent.Action.SHOW_TEXT,
                                Component.literal(BUG_REPORT_URL))));
        return Component.translatable(messageKey, link);
    }
}
