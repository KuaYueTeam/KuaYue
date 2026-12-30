package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.spi.ModuleService;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.AnvilUpdateEvent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class LineApproval extends Item {
    @FunctionalInterface
    public interface ClientOpener {
        void open(Player player, ItemStack book, InteractionHand hand);
    }

    private static final ModuleService<ClientOpener> clientOpener =
            new ModuleService<>("线路卡核准");

    public static void setClientOpener(ClientOpener opener) {
        clientOpener.bind(opener);
    }

    public LineApproval(Properties properties) {
        super(properties.stacksTo(1));
    }

    public static LineApproval draft(Properties properties) {
        try (var form =
                Objects.requireNonNull(
                        LineApproval.class.getResourceAsStream(
                                "/kuayue/forms/line_approval.txt"))) {
            var page = new String(form.readAllBytes(), StandardCharsets.UTF_8).stripTrailing();
            return new LineApproval(
                    properties.component(
                            DataComponents.WRITABLE_BOOK_CONTENT,
                            new WritableBookContent(List.of(Filterable.passThrough(page)))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public record Card(UUID id, String name, UUID approvalId, String approvalName) {
        public Card {
            name = name == null ? "" : name;
            approvalName = approvalName == null ? "" : approvalName;
        }
    }

    public static Card data(ItemStack stack) {
        return LineCardCodec.read(stack);
    }

    public static boolean isIssued(ItemStack stack) {
        if (!stack.is(SignalModule.LINE_CARD.getEntry())) return false;
        var data = data(stack);
        return data.id() != null && !data.name().isBlank();
    }

    @Override
    public InteractionResultHolder<ItemStack> use(
            Level level, Player player, InteractionHand hand) {
        var book = player.getItemInHand(hand);
        if (level.isClientSide) clientOpener.require().open(player, book, hand);
        return InteractionResultHolder.sidedSuccess(book, level.isClientSide);
    }

    @Override
    public void appendHoverText(
            ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        var card = data(stack);
        if (isIssued(stack)) {
            tooltip.add(
                    Component.literal(card.name() + " · " + card.id().toString().substring(0, 8))
                            .withStyle(ChatFormatting.GRAY));
        } else if (stack.is(SignalModule.PENDING_LINE_CARD.getEntry())) {
            tooltip.add(Component.literal(card.name()).withStyle(ChatFormatting.GRAY));
        }
        if (!card.approvalName().isBlank() && !stack.is(SignalModule.LINE_APPROVAL.getEntry())) {
            tooltip.add(Component.translatable("kuayue.line_approval.group", card.approvalName())
                    .withStyle(ChatFormatting.GRAY));
        }
        if (stack.is(SignalModule.LINE_APPROVAL.getEntry())) {
            tooltip.add(Component.translatable("kuayue.line_approval.seal_hint").withStyle(ChatFormatting.GRAY));
        } else if (stack.is(SignalModule.SEALED_LINE_APPROVAL.getEntry())
                || stack.is(SignalModule.BLANK_LINE_CARD.getEntry())) {
            tooltip.add(Component.translatable("kuayue.line_approval.issue_hint").withStyle(ChatFormatting.GRAY));
        } else if (stack.is(SignalModule.PENDING_LINE_CARD.getEntry())) {
            tooltip.add(Component.translatable("kuayue.line_approval.stamp_hint").withStyle(ChatFormatting.GRAY));
        }
    }

    /** Anvil previews never change either input. Only the server supplies identities on the result. */
    public static void updateAnvil(AnvilUpdateEvent event) {
        var left = event.getLeft();
        if (!(left.getItem() instanceof LineApproval)) return;
        var right = event.getRight();
        String name = event.getName() == null ? "" : event.getName();
        boolean server = !event.getPlayer().level().isClientSide;
        if (left.is(SignalModule.LINE_APPROVAL.getEntry())
                && right.is(SignalModule.SEAL.getEntry())
                && !name.isBlank()) {
            var pages =
                    left.getOrDefault(DataComponents.WRITABLE_BOOK_CONTENT, WritableBookContent.EMPTY)
                            .pages().stream()
                            .map(page -> page.<Component>map(Component::literal))
                            .toList();
            var result = new ItemStack(SignalModule.SEALED_LINE_APPROVAL.getEntry());
            result.set(
                    DataComponents.WRITTEN_BOOK_CONTENT,
                    new WrittenBookContent(Filterable.passThrough(""), "", 0, pages, true));
            LineCardCodec.approval(result, server ? UUID.randomUUID() : null, name.strip());
            event.setOutput(result);
        } else if (left.is(SignalModule.BLANK_LINE_CARD.getEntry())
                && right.is(SignalModule.SEALED_LINE_APPROVAL.getEntry())
                && !name.isBlank()) {
            var approval = data(right);
            var pages = right.get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (approval.approvalId() == null || approval.approvalName().isBlank() || pages == null) {
                event.setCanceled(true);
                return;
            }
            var result = new ItemStack(SignalModule.PENDING_LINE_CARD.getEntry());
            result.set(DataComponents.WRITTEN_BOOK_CONTENT, pages);
            LineCardCodec.approval(result, approval.approvalId(), approval.approvalName());
            LineCardCodec.name(result, name.strip());
            event.setOutput(result);
        } else if (left.is(SignalModule.PENDING_LINE_CARD.getEntry())
                && right.is(SignalModule.SEAL.getEntry())
                && !data(left).name().isBlank()
                // AnvilScreen sends an empty name when the default label was not edited.
                && name.isEmpty()) {
            var result = left.transmuteCopy(SignalModule.LINE_CARD.getEntry());
            if (server) LineCardCodec.issue(result, UUID.randomUUID());
            event.setOutput(result);
        } else {
            event.setCanceled(true);
            return;
        }
        event.setCost(1);
    }
}
