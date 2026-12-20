package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;

/** One vanilla item container per page. Trailing empty pages need only their page count. */
public final class AtlasPages {
    public static final int LIMIT = 255;
    static final int SIZE = 27;

    static List<ItemContainerContents> read(ItemStack atlas) {
        var doc = PaperArchive.get(atlas);
        return doc == null ? List.of() : doc.pages;
    }

    public static List<ItemStack> sheets(ItemStack atlas) {
        return read(atlas).stream().flatMap(ItemContainerContents::nonEmptyStream).toList();
    }

    static int count(StationSheet sheet, List<ItemContainerContents> pages) {
        return Math.clamp(Math.max(sheet.document.selection.pageCount, pages.size()), 1, LIMIT);
    }

    static void store(ItemStack atlas, int index, List<ItemStack> slots) {
        var pages = new ArrayList<>(read(atlas));
        while (pages.size() <= index) pages.add(ItemContainerContents.EMPTY);
        pages.set(index, ItemContainerContents.fromItems(slots));
        while (!pages.isEmpty() && pages.getLast().getSlots() == 0) pages.removeLast();
        var doc = PaperArchive.edit(atlas);
        doc.pages = List.copyOf(pages);
        doc.changed();
    }
}
