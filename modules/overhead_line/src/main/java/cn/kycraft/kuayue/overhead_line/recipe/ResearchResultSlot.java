package cn.kycraft.kuayue.overhead_line.recipe;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

/** Check each take, including repeated quick moves, against the actual selected recipe. */
final class ResearchResultSlot extends Slot {
    private final ServerPlayer owner;
    private final Slot original;
    private final ResultContainer result;

    static void install(ServerPlayer player, AbstractContainerMenu menu) {
        if (!(menu instanceof CraftingMenu || menu instanceof InventoryMenu || menu instanceof StonecutterMenu)) return;
        int index = menu instanceof StonecutterMenu ? 1 : 0;
        Slot slot = menu.getSlot(index);
        if (!(slot instanceof ResearchResultSlot) && slot.container instanceof ResultContainer container)
            menu.slots.set(index, new ResearchResultSlot(player, slot, container));
    }

    private ResearchResultSlot(ServerPlayer owner, Slot original, ResultContainer result) {
        super(result, original.getContainerSlot(), original.x, original.y);
        this.index = original.index;
        this.owner = owner;
        this.original = original;
        this.result = result;
    }

    private boolean allowed() {
        var recipe = result.getRecipeUsed();
        return recipe == null || OverheadResearch.allowed(owner, recipe.id());
    }

    @Override public boolean mayPlace(ItemStack stack) { return false; }
    @Override public boolean mayPickup(Player player) { return allowed() && original.mayPickup(player); }
    @Override public ItemStack getItem() { return allowed() ? original.getItem() : ItemStack.EMPTY; }
    @Override public ItemStack remove(int amount) { return allowed() ? original.remove(amount) : ItemStack.EMPTY; }
    @Override public void onQuickCraft(ItemStack stack, ItemStack originalStack) { original.onQuickCraft(stack, originalStack); }
    @Override public void onTake(Player player, ItemStack stack) { original.onTake(player, stack); }
}
