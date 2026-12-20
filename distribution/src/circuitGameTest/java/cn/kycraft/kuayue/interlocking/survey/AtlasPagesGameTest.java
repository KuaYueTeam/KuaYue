package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.mojang.authlib.GameProfile;

import io.netty.buffer.Unpooled;

import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

public final class AtlasPagesGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void fullAtlas(GameTestHelper test) {
        var player =
                new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "atlas-binder"));
        var atlas = new ItemStack(SignalModule.RAILWAY_ATLAS.getEntry());
        player.setItemInHand(InteractionHand.MAIN_HAND, atlas);
        var menu = new PaperMenu(player, PaperMenu.Kind.ATLAS);
        menu.action(player, "prev", "");
        menu.action(player, "next", "");
        test.assertTrue(
                StationSheet.of(atlas).document.selection.page == 0,
                "First page has no neighbours until a page is added");
        var sheet = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        for (int page = 0; page < AtlasPages.LIMIT; page++) {
            if (page > 0) menu.action(player, "addPage", "");
            test.assertTrue(
                    StationSheet.of(atlas).document.selection.page == page,
                    "Cannot reach page " + (page + 1));
            for (int i = 0; i < AtlasPages.SIZE; i++) menu.slot(i).set(sheet.copy());
        }
        var last = sheet.copy();
        last.set(DataComponents.CUSTOM_NAME, Component.literal("末页第27格"));
        menu.slot(26).set(last);
        menu.action(player, "addPage", "");
        test.assertTrue(
                StationSheet.of(atlas).document.selection.pageCount == 255
                        && StationSheet.of(atlas).document.selection.page == 254,
                "Page 256 must be unreachable");
        var registries = test.getLevel().registryAccess();
        var loaded = ItemStack.parse(registries, atlas.save(registries)).orElseThrow();
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        try {
            ItemStack.STREAM_CODEC.encode(buffer, loaded);
            loaded = ItemStack.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
        test.assertTrue(
                AtlasPages.sheets(loaded).size() == 6885,
                "All 255 × 27 slots survive save and network codecs");
        player.setItemInHand(InteractionHand.MAIN_HAND, loaded);
        menu = new PaperMenu(player, PaperMenu.Kind.ATLAS);
        test.assertTrue(
                ItemStack.matches(menu.slot(26).getItem(), last),
                "Reopening restores the last slot on page 255");
        menu.slot(26).remove(1);
        menu.action(player, "prev", "");
        menu.action(player, "next", "");
        test.assertTrue(
                menu.slot(26).getItem().isEmpty() && AtlasPages.sheets(loaded).size() == 6884,
                "Removed sheet must stay removed");
        test.succeed();
    }
}
