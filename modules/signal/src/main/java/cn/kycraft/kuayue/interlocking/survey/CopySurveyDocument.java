package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import cn.kycraft.lattice.core.saved.SavedSystem;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.level.Level;

import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

public final class CopySurveyDocument extends CustomRecipe {
    public static final RecipeSerializer<CopySurveyDocument> SERIALIZER =
            new SimpleCraftingRecipeSerializer<>(CopySurveyDocument::new);

    // A crafting grid can calculate its result repeatedly before anyone actually takes it.
    private final Map<ItemStack, UUID> previews =
            Collections.synchronizedMap(new WeakHashMap<>());

    public CopySurveyDocument(CraftingBookCategory category) {
        super(category);
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        if (input.ingredientCount() != 2) return false;
        if (input.items().stream().anyMatch(SurveyPaper::isSheet))
            return input.items().stream()
                            .anyMatch(
                                    stack ->
                                            SurveyPaper.isSheet(stack)
                                                    && StationSheet.of(stack).measured())
                    && input.items().stream()
                            .anyMatch(stack -> stack.is(net.minecraft.world.item.Items.PAPER));
        return input.items().stream().anyMatch(LineApproval::isIssued)
                && input.items().stream()
                        .anyMatch(stack -> stack.is(SignalModule.BLANK_LINE_CARD.getEntry()));
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        return input.items().stream()
                .filter(CopySurveyDocument::original)
                .findFirst()
                .map(this::preview)
                .orElse(ItemStack.EMPTY);
    }

    private ItemStack preview(ItemStack stack) {
        var output = stack.copyWithCount(1);
        if (SurveyPaper.isSheet(stack) && PaperArchive.onServer()) {
            var id = previews.computeIfAbsent(stack, ignored -> UUID.randomUUID());
            output.set(SavedSystem.ITEM_SAVE_ID.getEntry(), id);
        }
        return output;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        var remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        for (int i = 0; i < input.size(); i++) {
            var source = input.getItem(i);
            if (!original(source)) continue;
            remaining.set(i, source.copyWithCount(1));
            if (SurveyPaper.isSheet(source) && PaperArchive.onServer()) {
                var id = previews.remove(source);
                if (id != null) PaperArchive.createCopy(source, id);
            }
        }
        return remaining;
    }

    private static boolean original(ItemStack stack) {
        return LineApproval.isIssued(stack) || SurveyPaper.isSheet(stack);
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return SERIALIZER;
    }
}
