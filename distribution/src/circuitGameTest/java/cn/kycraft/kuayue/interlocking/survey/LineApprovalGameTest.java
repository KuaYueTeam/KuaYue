package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;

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
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
        test.assertTrue(!output.hasItem(), "an unsealed draft cannot issue a line card");
        left.set(draft.copy());
        right.set(seal.copy());
        menu.setItemName(" ");
        test.assertTrue(!output.hasItem(), "a group name is required");
        menu.setItemName("京沪");
        menu.setItemName("京沪干线");
        test.assertTrue(output.getItem().is(SignalModule.SEALED_LINE_APPROVAL.getEntry())
                        && ItemStack.matches(left.getItem(), draft),
                "preview leaves the original editable and unnumbered");
        menu.removed(player);
        test.assertTrue(
                player.getInventory().countItem(seal.getItem()) == 1
                        && player.getInventory().countItem(draft.getItem()) == 1,
                "cancelling returns the draft and seal");
        player.getInventory().clearContent();

        menu = new AnvilMenu(2, player.getInventory(), ContainerLevelAccess.create(level, test.absolutePos(pos)));
        player.containerMenu = menu;
        left = menu.getSlot(0);
        right = menu.getSlot(1);
        output = menu.getSlot(2);
        left.set(draft);
        right.set(seal);
        menu.setItemName("京沪干线");
        var approval = take(menu, player, true);
        var group = LineApproval.data(approval);
        test.assertTrue(approval.is(SignalModule.SEALED_LINE_APPROVAL.getEntry())
                        && group.approvalId() != null && group.id() == null
                        && group.approvalName().equals("京沪干线")
                        && !approval.has(DataComponents.WRITABLE_BOOK_CONTENT)
                        && ItemStack.matches(right.getItem(), seal),
                "sealed approval has a group identity, read-only pages and a reusable seal");
        left.set(approval);
        menu.setItemName("其他方向");
        test.assertTrue(!output.hasItem(), "a sealed approval cannot be renamed or resealed");
        approval = left.remove(1);
        seal = right.remove(1);

        var original = approval.copy();
        var cards = new ArrayList<ItemStack>();
        for (String line : List.of("京沪客线", "京沪货线", "京沪客线")) {
            boolean quick = cards.size() == 1;
            left.set(blank.copy());
            right.set(approval);
            menu.setItemName(" ");
            test.assertTrue(!output.hasItem(), "a line name is required");
            menu.setItemName(line);
            var pending = take(menu, player, quick);
            test.assertTrue(pending.is(SignalModule.PENDING_LINE_CARD.getEntry())
                            && !LineApproval.isIssued(pending)
                            && LineApproval.data(pending).id() == null
                            && ItemStack.matches(original, right.getItem()) && !left.hasItem(),
                    "taking the pending card retains the exact approval");
            approval = right.remove(1);
            left.set(pending);
            right.set(seal);
            menu.setItemName("他线");
            test.assertTrue(!output.hasItem(), "cannot rename on stamping");
            menu.setItemName("");
            var issued = take(menu, player, quick);
            var data = LineApproval.data(issued);
            test.assertTrue(LineApproval.isIssued(issued) && data.name().equals(line)
                            && group.approvalId().equals(data.approvalId())
                            && group.approvalName().equals(data.approvalName())
                            && ItemStack.matches(right.getItem(), seal) && !left.hasItem(),
                    "each line inherits the same approval and returns the seal");
            test.assertTrue(issued.get(DataComponents.WRITTEN_BOOK_CONTENT)
                            .pages().getFirst().raw().getString().equals("校核后的批复正文"),
                    "issued card carries the approved text");
            seal = right.remove(1);
            cards.add(issued);
        }
        test.assertTrue(cards.stream().map(card -> LineApproval.data(card).id()).distinct().count() == 3,
                "even repeated line names get independent identities");
        var first = cards.getFirst();
        left.set(first);
        menu.setItemName("新线名");
        test.assertTrue(!output.hasItem(), "issued card immutable");
        var input = CraftingInput.of(2, 1, List.of(first, blank));
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level)
                .orElseThrow().value();
        var copy = recipe.assemble(input, level.registryAccess());
        test.assertTrue(ItemStack.matches(first, copy)
                        && ItemStack.matches(first, recipe.getRemainingItems(input).getFirst()),
                "copy and retained original have identical line identity and pages");
        verifyDirectionGroup(test, cards.getFirst(), cards.get(1), copy, group);
        test.succeed();
    }

    private static ItemStack take(AnvilMenu menu, FakePlayer player, boolean quick) {
        var preview = menu.getSlot(2).getItem().copy();
        menu.clicked(2, 0, quick ? ClickType.QUICK_MOVE : ClickType.PICKUP, player);
        if (quick) {
            var inventory = player.getInventory();
            int slot = inventory.findSlotMatchingItem(preview);
            if (slot < 0) throw new AssertionError("Shift-click did not deliver " + preview);
            return inventory.removeItemNoUpdate(slot);
        }
        var result = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        return result;
    }

    private static void verifyDirectionGroup(GameTestHelper test, ItemStack passenger, ItemStack freight,
            ItemStack copy, LineApproval.Card approval) {
        var sheet = new StationSheet();
        sheet.id();
        test.assertTrue(sheet.register(passenger) && sheet.register(freight) && sheet.register(copy)
                        && sheet.document.lines.size() == 2,
                "the copied card registers the same line, not another route");
        var rails = new ArrayList<Rail>();
        var gates = new ArrayList<Gate>();
        for (int i = 0; i < 2; i++) {
            String edge = "rail" + i;
            var rail = new Rail(edge, "a" + i, "b" + i, 0, 100,
                    List.of(new Vec3(0, 64, 8 * i), new Vec3(100, 64, 8 * i)));
            rails.add(rail);
            var start = rail.point(0);
            var end = rail.point(100);
            gates.add(new Gate(start, true, SignalKind.ENTRY, UUID.randomUUID(), "X" + i));
            gates.add(new Gate(end, false, SignalKind.ENTRY, UUID.randomUUID(), "S" + i));
            var route = new Route(new RouteService(sheet.document.lines.get(i).id(), false, 0));
            route.adopted = new RoutePlan();
            route.adopted.start = new Waypoint(start);
            route.adopted.end = new Waypoint(end);
            route.adopted.path = List.of(new Leg(edge, 0, 100));
            for (int metres : List.of(0, 100)) {
                var mark = new MileageMark();
                mark.point = rail.point(metres);
                mark.millimetres = metres * 1_000L;
                route.mileage.add(mark);
            }
            sheet.document.routes.add(route);
        }
        sheet.document.map = new SurveyRails(rails, gates, Set.of());
        sheet.station("试验站", "SY");
        var restored = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(sheet.snapshot()));
        var project = new InterlockingProject(List.of(restored), new InterlockingProject.Edits());
        var groups = project.station.directionGroups();
        test.assertTrue(groups.size() == 1 && groups.getFirst().key().equals(approval.approvalId())
                        && groups.getFirst().name().equals(approval.approvalName())
                        && groups.getFirst().ends().size() == 4
                        && groups.getFirst().ends().stream().map(e -> e.lineId()).distinct().count() == 2,
                "6502 groups both signed lines under one approval and keeps all four outlets");
    }
}
