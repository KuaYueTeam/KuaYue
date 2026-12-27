package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.storage.RailwayNbt;

import com.mojang.datafixers.DataFixer;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.core.saved.CustomSavedDataManager;
import cn.kycraft.lattice.core.saved.ExternalNbtView;
import cn.kycraft.lattice.core.saved.SavedSystem;
import cn.kycraft.lattice.core.saved.ScopedNbtSavedData;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.nio.file.Path;
import java.util.*;

public final class PaperArchive extends ScopedNbtSavedData<PaperArchive.Document> {
    static long edits;
    static final ExternalNbtView<Document> VIEW =
            new ExternalNbtView<>(ResourceLocation.parse("kuayue:survey"), Document::read);

    /**
     * Synchronous server import. The returned sheet data can be edited without changing the source.
     */
    public static Optional<SurveyDocument> read(ServerLevel level, UUID id) {
        if (!level.getServer().isSameThread())
            throw new IllegalStateException("Read on the server thread");
        return Optional.ofNullable(archive().get(id)).map(doc -> doc.sheet.copy());
    }

    /** References held by a railway atlas, in page and slot order. */
    public static Optional<List<ItemStack>> contents(ServerLevel level, UUID id) {
        if (!level.getServer().isSameThread())
            throw new IllegalStateException("Read on the server thread");
        return Optional.ofNullable(archive().get(id))
                .map(
                        doc ->
                                doc.pages.stream()
                                        .flatMap(ItemContainerContents::nonEmptyStream)
                                        .map(ItemStack::copy)
                                        .toList());
    }

    private PaperArchive(Path path, HolderLookup.Provider provider, DataFixer fixer) {
        super("kuayue/survey", Document.FACTORY, path, provider, fixer);
    }

    static PaperArchive archive() {
        return Lattice.getBean(CustomSavedDataManager.class)
                .get(PaperArchive.class, PaperArchive::new);
    }

    static boolean onServer() {
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }

    public static UUID id(ItemStack stack) {
        return stack.get(SavedSystem.ITEM_SAVE_ID.getEntry());
    }

    static Document get(ItemStack stack) {
        var id = id(stack);
        if (id == null) return null;
        return onServer() ? archive().get(id) : VIEW.get(id);
    }

    static Document edit(ItemStack stack) {
        if (!onServer())
            throw new IllegalStateException("Survey document writes require the server thread");
        var id = id(stack);
        if (id != null)
            return Objects.requireNonNull(archive().get(id), "Missing external survey " + id);
        id = UUID.randomUUID();
        stack.set(SavedSystem.ITEM_SAVE_ID.getEntry(), id);
        return archive().computeIfAbsent(id.toString());
    }

    static void store(ItemStack item, SurveyDocument sheet) {
        if (sheet.isEmpty() && id(item) == null) return;
        var doc = edit(item);
        if (doc.sheet.equals(sheet)) return;
        if (doc.sheet.sealed) throw new IllegalArgumentException("已封装，请在制图台创建修订稿");
        doc.sheet = sheet.copy();
        doc.changed();
    }

    static void send(ServerPlayer player, int menu, UUID id, Document document, FieldTarget field) {
        CompoundTag view =
                document == null ? null : document.save(new CompoundTag(), player.registryAccess());
        if (view != null && field != null) {
            var sheet = new StationSheet(document.sheet);
            sheet.selectVisitAt(field.point());
            view.put("Sheet", SurveyDocumentCodec.encode(sheet.snapshot()));
            view.put("Field", SurveyDocumentCodec.field(field));
        }
        VIEW.send(player, menu, id, view);
    }

    static byte[] encodeScan(List<SurveyDocument> sheets, SurveyDocument atlas) throws java.io.IOException {
        return SurveyDocumentCodec.encodeScan(sheets, atlas);
    }

    static SurveyScan.Scan decodeScan(byte[] bytes) throws java.io.IOException {
        return SurveyDocumentCodec.decodeScan(bytes);
    }

    static void createCopy(ItemStack source, UUID id) {
        var data = Objects.requireNonNull(get(source), "Missing source survey");
        if (!SurveyPaper.isSheet(source)) {
            copyAtlas(source, data, id, null);
            return;
        }
        var target = archive().computeIfAbsent(id.toString());
        target.sheet = data.sheet.copy();
        target.changed();
    }

    static ItemStack print(ItemStack source, java.util.BitSet chosen) {
        var data = get(source);
        if (data == null
                || chosen.isEmpty()
                || chosen.length() > AtlasPages.SIZE * AtlasPages.LIMIT)
            throw new IllegalArgumentException("请先选择图幅");
        return copyAtlas(source, data, UUID.randomUUID(), chosen);
    }

    /** Validate the complete job before allocating. Every physical sheet gets a new archive. */
    private static ItemStack copyAtlas(
            ItemStack source, Document data, UUID id, java.util.BitSet chosen) {
        var originals = new java.util.ArrayList<ItemStack>();
        for (int p = 0; p < data.pages.size(); p++) {
            var page = data.pages.get(p);
            for (int i = 0; i < page.getSlots(); i++) {
                var child = page.getStackInSlot(i);
                if (child.isEmpty() || chosen != null && !chosen.get(p * AtlasPages.SIZE + i))
                    continue;
                var doc = get(child);
                if (!SurveyPaper.isSheet(child) || doc == null || doc.sheet.map() == null)
                    throw new IllegalArgumentException(
                            "第 " + (p + 1) + " 页第 " + (i + 1) + " 格没有有效图幅");
                originals.add(child);
            }
        }
        if (chosen != null && originals.size() != chosen.cardinality())
            throw new IllegalArgumentException("图幅已变动，请重新选择");
        var pages = new java.util.ArrayList<ItemContainerContents>();
        for (int i = 0; i < originals.size(); i += AtlasPages.SIZE)
            pages.add(
                    ItemContainerContents.fromItems(
                            originals
                                    .subList(i, Math.min(i + AtlasPages.SIZE, originals.size()))
                                    .stream()
                                    .map(PaperArchive::copy)
                                    .toList()));
        var target = archive().computeIfAbsent(id.toString());
        target.sheet = data.sheet.copy();
        target.sheet.selection.page = 0;
        target.sheet.selection.pageCount = Math.max(1, pages.size());
        target.sheet.selection.filter = null;
        target.pages = List.copyOf(pages);
        target.changed();
        var output = source.copyWithCount(1);
        output.set(SavedSystem.ITEM_SAVE_ID.getEntry(), id);
        return output;
    }

    static ItemStack copy(ItemStack source) {
        var output = source.copyWithCount(1);
        if (id(source) == null) return output;
        var id = UUID.randomUUID();
        createCopy(source, id);
        output.set(SavedSystem.ITEM_SAVE_ID.getEntry(), id);
        return output;
    }

    static final class Document extends SavedData {
        static final Factory<Document> FACTORY = new Factory<>(Document::new, Document::read, null);
        SurveyDocument sheet = new SurveyDocument();
        FieldTarget field;
        List<ItemContainerContents> pages = List.of();
        long revision;

        void changed() {
            revision = ++edits;
            setDirty();
        }

        @Override
        public CompoundTag save(CompoundTag out, HolderLookup.Provider provider) {
            RailwayNbt.stamp(out);
            out.put("Sheet", SurveyDocumentCodec.encode(sheet));
            if (field != null) out.put("Field", SurveyDocumentCodec.field(field));
            if (!pages.isEmpty()) {
                var ops = provider.createSerializationContext(NbtOps.INSTANCE);
                out.put(
                        "Pages",
                        ItemContainerContents.CODEC.listOf().encodeStart(ops, pages).getOrThrow());
            }
            return out;
        }

        static Document read(CompoundTag tag, HolderLookup.Provider provider) {
            RailwayNbt.check(tag);
            var doc = new Document();
            if (!tag.contains("Sheet", Tag.TAG_COMPOUND))
                throw new IllegalArgumentException("Invalid external survey");
            doc.sheet = SurveyDocumentCodec.decode(tag.getCompound("Sheet"));
            if (tag.contains("Field"))
                doc.field = SurveyDocumentCodec.field(tag.getCompound("Field"));
            if (tag.contains("Pages")) {
                var ops = provider.createSerializationContext(NbtOps.INSTANCE);
                doc.pages =
                        ItemContainerContents.CODEC
                                .listOf(0, AtlasPages.LIMIT)
                                .parse(ops, tag.get("Pages"))
                                .getOrThrow();
            }
            return doc;
        }
    }
}
