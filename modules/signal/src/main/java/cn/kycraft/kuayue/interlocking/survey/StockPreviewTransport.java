package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocumentCodec.*;

import cn.kycraft.kuayue.interlocking.survey.SurveyEditorView.Row;
import cn.kycraft.lattice.core.saved.ExternalNbtView;

import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/** NBT transport adapter; survey editing and rendering only see StockPreview. */
final class StockPreviewTransport {
    static final ExternalNbtView<StockPreview> VIEW =
            new ExternalNbtView<>(
                    ResourceLocation.parse("kuayue:stock_survey"),
                    (tag, registry) -> SurveyDocumentCodec.preview(tag));

    static void send(ServerPlayer player, int menu, UUID id, StockPreview view) {
        VIEW.send(player, menu, id, view == null ? null : SurveyDocumentCodec.preview(view));
    }

    static final ExternalNbtView<SurveyEditorView> EDITOR =
            new ExternalNbtView<>(
                    ResourceLocation.parse("kuayue:survey_editor"), (tag, registry) -> read(tag));

    static void send(ServerPlayer player, StockSurvey session, PaperArchive.Document data) {
        var root = new CompoundTag();
        root.put("Sheet", encode(session.previewSheet(data.sheet)));
        if (session.hasAddition()) {
            var preview = new ListTag();
            for (var rail : session.addedRails().rails)
                preview.add(leg(new SurveyRails.Leg(rail.edge(), rail.lo(), rail.hi())));
            root.put("Addition", preview);
            if (session.replaceArea) root.put("PreviousArea", SurveyDocumentCodec.rails(data.sheet.map));
        }
        root.putLong("Revision", data.revision);
        root.putLong("Session", session.dialogToken());
        var rows = new ListTag();
        if (session.draft != null) {
            root.putUUID("Active", session.draft.identity());
            for (var draft : session.drafts()) {
                var row = new CompoundTag();
                row.putUUID("Id", draft.identity());
                row.putUUID("Track", draft.stock.id);
                if (draft.mainline) {
                    row.putUUID("Line", draft.route.service.line());
                    row.putString("Dir", draft.route.service.direction().token);
                    row.putInt("Pass", draft.route.service.pass());
                }
                row.putString("Start", draft.end(true));
                row.putString("End", draft.end(false));
                row.putBoolean("Directed", draft.directed());
                row.putBoolean("Complete", draft.complete());
                var path = new ListTag();
                for (var leg : draft.path()) path.add(leg(leg));
                row.put("Path", path);
                rows.add(row);
            }
        }
        root.put("Rows", rows);
        if (session.target != null) root.put("Pick", point(session.target));
        root.putString("Notice", session.message());
        root.putString("Warning", session.warning);
        EDITOR.send(player, player.inventoryMenu.containerId, session.document, root);
    }

    static SurveyEditorView read(CompoundTag root) {
        var rows = new ArrayList<Row>();
        for (var value : root.getList("Rows", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            var service =
                    tag.hasUUID("Line")
                            ? new RouteService(
                                    tag.getUUID("Line"),
                                    RouteService.Direction.parse(tag.getString("Dir")),
                                    tag.getInt("Pass"))
                            : null;
            var path =
                    tag.getList("Path", Tag.TAG_COMPOUND).stream()
                            .map(t -> leg((CompoundTag) t))
                            .toList();
            rows.add(
                    new Row(
                            tag.getUUID("Id"),
                            tag.getUUID("Track"),
                            service,
                            path,
                            tag.getString("Start"),
                            tag.getString("End"),
                            tag.getBoolean("Complete"),
                            tag.getBoolean("Directed")));
        }
        return new SurveyEditorView(
                root.getLong("Session"),
                root.getLong("Revision"),
                decode(root.getCompound("Sheet")),
                List.copyOf(rows),
                root.contains("Pick") ? point(root.getCompound("Pick")) : null,
                root.hasUUID("Active") ? root.getUUID("Active") : null,
                root.getString("Notice"),
                root.getString("Warning"),
                root.getList("Addition", Tag.TAG_COMPOUND).stream()
                        .map(t -> leg((CompoundTag) t))
                        .toList(),
                root.contains("PreviousArea") ? SurveyDocumentCodec.rails(root.getCompound("PreviousArea")) : null);
    }
}
