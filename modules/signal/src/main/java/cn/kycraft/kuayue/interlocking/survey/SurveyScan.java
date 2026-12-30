package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.kuayue.storage.Workstation;
import static cn.kycraft.kuayue.interlocking.survey.PaperArchive.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemContainerContents;

import java.io.*;
import java.util.*;

/** A scan contains actual drawings, never pointers to the original sheets. */
public final class SurveyScan implements Workstation.Drawings {
    public boolean isDrawing(ItemStack stack) {
        return stack.getItem() instanceof SurveyPaper && PaperArchive.id(stack) != null;
    }

    public boolean isBlank(ItemStack stack) {
        return stack.is(Items.PAPER) || stack.getItem() instanceof SurveyPaper && PaperArchive.id(stack) == null;
    }

    public byte[] scan(ItemStack source) throws IOException {
        var original = PaperArchive.get(source);
        if (!isDrawing(source) || original == null) throw new IllegalArgumentException("请放入已测绘的原稿");
        boolean atlas = !SurveyPaper.isSheet(source);
        var sheets = new ArrayList<SurveyDocument>();
        if (atlas) {
            for (var page : original.pages) for (var child : page.nonEmptyItems()) {
                var doc = PaperArchive.get(child);
                if (!SurveyPaper.isSheet(child) || doc == null || doc.sheet.map() == null)
                    throw new IllegalArgumentException("图册内有未测绘的图幅");
                sheets.add(snapshot(doc));
            }
        } else if (original.sheet.map() != null) sheets.add(snapshot(original));
        if (sheets.isEmpty()) throw new IllegalArgumentException("原稿没有测绘数据");
        return encodeScan(sheets, atlas ? original.sheet : null);
    }

    private static SurveyDocument snapshot(PaperArchive.Document doc) {
        SurveyCapture.refresh(doc);
        return doc.sheet.freeze();
    }

    record Scan(List<SurveyDocument> sheets, SurveyDocument atlas) {}

    public static List<SurveyDocument> read(byte[] data) throws IOException {
        return decodeScan(data).sheets;
    }

    public ItemStack print(byte[] data, ItemStack paper) throws IOException {
        var scan = decodeScan(data);
        if (scan.atlas == null) {
            if (!(paper.is(Items.PAPER) || SurveyPaper.isSheet(paper) && isBlank(paper)))
                throw new IllegalArgumentException("请放入纸张");
            return sheet(scan.sheets.getFirst());
        }
        if (!paper.is(SignalModule.RAILWAY_ATLAS.getEntry()) || !isBlank(paper))
            throw new IllegalArgumentException("请放入空白铁路路网图");
        var pages = new ArrayList<ItemContainerContents>();
        for (int i = 0; i < scan.sheets.size(); i += AtlasPages.SIZE) {
            var batch = scan.sheets.subList(i, Math.min(scan.sheets.size(), i + AtlasPages.SIZE));
            pages.add(ItemContainerContents.fromItems(batch.stream().map(SurveyScan::sheet).toList()));
        }
        var output = new ItemStack(SignalModule.RAILWAY_ATLAS.getEntry());
        var doc = PaperArchive.edit(output);
        doc.sheet = scan.atlas;
        doc.sheet.selection.page = 0;
        doc.sheet.selection.pageCount = pages.size();
        doc.sheet.selection.filter = null;
        doc.pages = List.copyOf(pages);
        doc.changed();
        return output;
    }

    private static ItemStack sheet(SurveyDocument doc) {
        var output = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        PaperArchive.store(output, doc);
        return output;
    }
}
