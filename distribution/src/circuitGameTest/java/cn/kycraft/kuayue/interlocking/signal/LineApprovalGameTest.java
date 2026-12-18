package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.survey.LineApproval;

import com.mojang.authlib.GameProfile;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@PrefixGameTestTemplate(false)
public final class LineApprovalGameTest {
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void sealAndCopy(GameTestHelper test) {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "approval-test"));
        var pos = new BlockPos(1, 1, 1);
        test.setBlock(pos, Blocks.ANVIL);
        var menu =
                new AnvilMenu(
                        1,
                        player.getInventory(),
                        ContainerLevelAccess.create(level, test.absolutePos(pos)));
        player.containerMenu = menu;
        player.giveExperienceLevels(10);
        var draft = new ItemStack(SignalModule.LINE_APPROVAL.getEntry());
        var seal = new ItemStack(SignalModule.SEAL.getEntry());
        var content = draft.get(DataComponents.WRITABLE_BOOK_CONTENT);
        test.assertTrue(
                content != null
                        && !content.pages().isEmpty()
                        && !content.pages().getFirst().raw().isBlank(),
                "prefilled draft");
        draft.set(
                DataComponents.WRITABLE_BOOK_CONTENT,
                new WritableBookContent(List.of(Filterable.passThrough("校核后的批复正文"))));
        var left = menu.getSlot(0);
        var right = menu.getSlot(1);
        var output = menu.getSlot(2);
        var blank = new ItemStack(SignalModule.BLANK_LINE_CARD.getEntry());
        left.set(blank.copy());
        right.set(seal.copy());
        menu.setItemName("京沪线");
        test.assertTrue(!output.hasItem(), "a blank card cannot be stamped");
        right.set(draft.copy());
        menu.setItemName(" ");
        test.assertTrue(!output.hasItem(), "a name is required");
        menu.setItemName("京沪线");
        test.assertTrue(
                output.getItem().is(SignalModule.PENDING_LINE_CARD.getEntry()),
                "first preview is pending");
        menu.removed(player);
        test.assertTrue(
                player.getInventory().countItem(blank.getItem()) == 1
                        && player.getInventory().countItem(draft.getItem()) == 1,
                "cancelled form returns inputs");
        player.getInventory().clearContent();
        menu =
                new AnvilMenu(
                        2,
                        player.getInventory(),
                        ContainerLevelAccess.create(level, test.absolutePos(pos)));
        player.containerMenu = menu;
        left = menu.getSlot(0);
        right = menu.getSlot(1);
        output = menu.getSlot(2);
        UUID original = null;
        ItemStack first = ItemStack.EMPTY;
        for (int i = 0; i < 2; i++) {
            left.set(blank.copy());
            right.set(draft.copy());
            menu.setItemName("京沪线");
            menu.clicked(2, 0, ClickType.PICKUP, player);
            var pending = menu.getCarried();
            menu.setCarried(ItemStack.EMPTY);
            test.assertTrue(
                    pending.is(SignalModule.PENDING_LINE_CARD.getEntry())
                            && !LineApproval.isIssued(pending)
                            && !right.hasItem(),
                    "first take consumes form");
            left.set(pending);
            right.set(seal.copy());
            menu.setItemName("他线");
            test.assertTrue(!output.hasItem(), "cannot rename on stamping");
            menu.setItemName("");
            menu.clicked(2, 0, i == 0 ? ClickType.PICKUP : ClickType.QUICK_MOVE, player);
            var issued =
                    i == 0
                            ? menu.getCarried()
                            : player.getInventory().items.stream()
                                    .filter(LineApproval::isIssued)
                                    .findFirst()
                                    .orElseThrow();
            test.assertTrue(
                    LineApproval.isIssued(issued)
                            && right.getItem().is(seal.getItem())
                            && !left.hasItem(),
                    "take stamps exactly once");
            test.assertTrue(
                    issued.get(DataComponents.WRITTEN_BOOK_CONTENT)
                            .pages()
                            .getFirst()
                            .raw()
                            .getString()
                            .equals("校核后的批复正文"),
                    "text carried by issued card");
            var id = LineApproval.data(issued).id();
            if (i == 0) {
                first = issued;
                original = id;
                menu.setCarried(ItemStack.EMPTY);
            } else test.assertTrue(!id.equals(original), "same names independent identities");
        }
        left.set(first);
        menu.setItemName("新线名");
        test.assertTrue(!output.hasItem(), "issued card immutable");
        var input = CraftingInput.of(2, 1, List.of(first, blank));
        var recipe =
                level.getRecipeManager()
                        .getRecipeFor(RecipeType.CRAFTING, input, level)
                        .orElseThrow()
                        .value();
        test.assertTrue(
                ItemStack.matches(first, recipe.assemble(input, level.registryAccess()))
                        && ItemStack.matches(first, recipe.getRemainingItems(input).getFirst()),
                "copy and retained original have identical line identity and pages");
        test.succeed();
    }
}
