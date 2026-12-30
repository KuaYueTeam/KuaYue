package cn.kycraft.kuayue.driving.workspace;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport.ImportOption;
import cn.kycraft.kuayue.driving.survey.NoticeSurvey;

import net.minecraft.nbt.*;
import net.minecraft.network.chat.ComponentSerialization;

import java.util.*;

/** Values carried by LDLib's menu synchronization. */
public final class LkjWorkspaceCodec {
    public static CompoundTag writeRequest(LkjWorkspace.Request request) {
        var tag = new CompoundTag();
        tag.putLong("request", request.requestId());
        tag.putLong("revision", request.revision());
        if (request.record() != null) {
            var change = new CompoundTag();
            change.putString("kind", request.record().kind().name());
            change.putString("identity", request.record().identity());
            var fields = new CompoundTag();
            request.record().fields().forEach(fields::putString);
            change.put("fields", fields);
            tag.put("record", change);
        }
        if (request.branch() != null) {
            var branch = request.branch();
            var value = new CompoundTag();
            value.putString("action", branch.action().name());
            var tracks = new ListTag();
            branch.tracks().forEach(id -> tracks.add(StringTag.valueOf(id.toString())));
            value.put("tracks", tracks);
            if (branch.choice() != null) value.putUUID("choice", branch.choice());
            if (branch.draft() != null) {
                value.putString("number", branch.draft().number());
                value.putString("journey", branch.draft().journey());
                value.putString("direction", branch.draft().direction());
                if (branch.draft().signalId() != null)
                    value.putUUID("signal", branch.draft().signalId());
            }
            tag.put("branch", value);
        }
        tag.putString("operation", request.operation().name());
        if (request.route() != null) tag.putUUID("route", request.route());
        var values = new ListTag();
        request.values().forEach(value -> values.add(StringTag.valueOf(value)));
        tag.put("values", values);
        return tag;
    }

    public static LkjWorkspace.Request readRequest(CompoundTag tag) {
        var values = tag.getList("values", Tag.TAG_STRING);
        if (values.size() > 1024)
            throw new IllegalArgumentException("Too many workspace arguments");
        return new LkjWorkspace.Request(
                tag.getLong("request"),
                tag.getLong("revision"),
                LkjWorkspace.Operation.valueOf(tag.getString("operation")),
                tag.hasUUID("route") ? tag.getUUID("route") : null,
                values.stream().map(Tag::getAsString).toList(),
                readRecord(tag),
                readBranch(tag));
    }

    private static LkjWorkspace.BranchChange readBranch(CompoundTag tag) {
        if (!tag.contains("branch")) return null;
        var value = tag.getCompound("branch");
        var action = LkjWorkspace.BranchAction.valueOf(value.getString("action"));
        var tracks = value.getList("tracks", Tag.TAG_STRING);
        if (tracks.size() > 1024) throw new IllegalArgumentException("Too many branch tracks");
        return new LkjWorkspace.BranchChange(
                action,
                tracks.stream().map(v -> UUID.fromString(v.getAsString())).toList(),
                value.hasUUID("choice") ? value.getUUID("choice") : null,
                action == LkjWorkspace.BranchAction.DELETE
                        ? null
                        : new LkjBranchEdits.Draft(
                                value.getString("number"),
                                value.getString("journey"),
                                value.getString("direction"),
                                value.hasUUID("signal") ? value.getUUID("signal") : null));
    }

    private static LkjWorkspace.RecordChange readRecord(CompoundTag tag) {
        if (!tag.contains("record")) return null;
        var record = tag.getCompound("record");
        var fields = new LinkedHashMap<String, String>();
        var values = record.getCompound("fields");
        if (values.size() > 64) throw new IllegalArgumentException("Too many record fields");
        for (String key : values.getAllKeys()) {
            String value = values.getString(key);
            if (key.length() > 64 || value.length() > LkjWorkspace.MAX_TEXT_LENGTH)
                throw new IllegalArgumentException("Record field too long");
            fields.put(key, value);
        }
        return new LkjWorkspace.RecordChange(
                LkjProjectEdits.Kind.valueOf(record.getString("kind")),
                record.getString("identity"),
                fields);
    }

    public static CompoundTag writeSnapshot(LkjWorkspace.Snapshot view) {
        var tag = new CompoundTag();
        tag.putLong("sequence", view.sequence());
        tag.putLong("revision", view.revision());
        tag.putBoolean("conflict", view.conflict());
        if (view.operation() != null) tag.putString("operation", view.operation().name());
        tag.putBoolean("failed", view.failed());
        tag.put("project", LkjDataCodec.writeTableView(view.project()));
        tag.putString("projectPath", view.projectPath());
        tag.putString("directory", view.directory());
        tag.put("disk", writeFiles(view.disk()));
        tag.put("files", writeFiles(view.files()));
        tag.put(
                "status",
                ComponentSerialization.CODEC
                        .encodeStart(NbtOps.INSTANCE, view.status())
                        .getOrThrow());
        tag.putInt("completed", view.completed());
        tag.putInt("total", view.total());
        tag.putString("current", view.current());
        tag.putBoolean("busy", view.busy());
        tag.putLong("cardBytes", view.cardContainerBytes());
        var options = new ListTag();
        for (var option : view.importOptions()) {
            var item = new CompoundTag();
            item.putUUID("id", option.id());
            item.putUUID("line", option.lineId());
            item.putString("lineName", option.lineName());
            item.putString("direction", option.direction().name());
            item.putUUID("start", option.startStationId());
            item.putString("startName", option.startStationName());
            item.putUUID("end", option.endStationId());
            item.putString("endName", option.endStationName());
            item.putString("path", option.pathName());
            item.putDouble("length", option.length());
            options.add(item);
        }
        tag.put("options", options);
        var sheets = new ListTag();
        for (var row : view.surveyRows()) {
            var sheet = new CompoundTag();
            sheet.putUUID("id", row.id());
            sheet.putString("name", row.name());
            sheet.putBoolean("station", row.station());
            sheet.putString("change", row.change().name());
            sheets.add(sheet);
        }
        tag.put("surveyRows", sheets);
        JourneyPlanCodec.write(tag, view.plan());
        var rows = new ListTag();
        view.dutyRows().forEach(s -> rows.add(StringTag.valueOf(s)));
        tag.put("duty", rows);
        if (view.chart() != null) tag.put("surveyChart", writeChart(view.chart()));
        return tag;
    }

    public static CompoundTag writeChart(NoticeSurvey.Chart chart) {
        var tag = new CompoundTag();
        // Keep the survey polylines compact. Never send the complete atlas or drawing NBT.
        var path = new long[chart.path().size() * 3];
        int i = 0;
        for (var p : chart.path()) {
            path[i++] = Double.doubleToLongBits(p.metres());
            path[i++] = Double.doubleToLongBits(p.x());
            path[i++] = Double.doubleToLongBits(p.z());
        }
        tag.putLongArray("chartPath", path);
        var rails = new long[chart.rails().size() * 4];
        i = 0;
        for (var r : chart.rails()) {
            rails[i++] = Double.doubleToLongBits(r.x());
            rails[i++] = Double.doubleToLongBits(r.z());
            rails[i++] = Double.doubleToLongBits(r.endX());
            rails[i++] = Double.doubleToLongBits(r.endZ());
        }
        tag.putLongArray("chartRails", rails);
        tag.put("chartRoute", LkjDataCodec.writeRoute(chart.route()));
        var stations = new ListTag();
        chart.stations().forEach(s -> stations.add(LkjDataCodec.writeStation(s)));
        tag.put("chartStations", stations);
        return tag;
    }

    public static LkjWorkspace.Snapshot readSnapshot(CompoundTag tag) {
        var options = new ArrayList<ImportOption>();
        for (var value : tag.getList("options", Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) value;
            options.add(
                    new ImportOption(
                            item.getUUID("id"),
                            item.getUUID("line"),
                            item.getString("lineName"),
                            LkjData.LineDirection.valueOf(item.getString("direction")),
                            item.getUUID("start"),
                            item.getString("startName"),
                            item.getUUID("end"),
                            item.getString("endName"),
                            item.getString("path"),
                            item.getDouble("length")));
        }
        var sheets = new ArrayList<LkjSurveyUpdate.Row>();
        for (var value : tag.getList("surveyRows", Tag.TAG_COMPOUND)) {
            var sheet = (CompoundTag) value;
            sheets.add(new LkjSurveyUpdate.Row(sheet.getUUID("id"), sheet.getString("name"),
                    sheet.getBoolean("station"), LkjSurveyUpdate.Change.valueOf(sheet.getString("change"))));
        }
        return new LkjWorkspace.Snapshot(
                tag.getLong("sequence"),
                tag.getLong("revision"),
                tag.getBoolean("conflict"),
                tag.contains("operation")
                        ? LkjWorkspace.Operation.valueOf(tag.getString("operation"))
                        : null,
                tag.getBoolean("failed"),
                LkjDataCodec.readProject(tag.getCompound("project")),
                tag.getString("projectPath"),
                tag.getString("directory"),
                readFiles(tag.getList("disk", Tag.TAG_COMPOUND)),
                readFiles(tag.getList("files", Tag.TAG_COMPOUND)),
                ComponentSerialization.CODEC.parse(NbtOps.INSTANCE, tag.get("status")).getOrThrow(),
                tag.getInt("completed"),
                tag.getInt("total"),
                tag.getString("current"),
                tag.getBoolean("busy"),
                tag.getLong("cardBytes"),
                List.copyOf(options),
                List.copyOf(sheets),
                JourneyPlanCodec.read(tag),
                tag.getList("duty", Tag.TAG_STRING).stream().map(Tag::getAsString).toList(),
                tag.contains("surveyChart") ? readChart(tag.getCompound("surveyChart")) : null);
    }

    public static NoticeSurvey.Chart readChart(CompoundTag tag) {
        var points = new ArrayList<NoticeSurvey.Point>();
        var path = tag.getLongArray("chartPath");
        for (int i = 0; i < path.length; i += 3)
            points.add(
                    new NoticeSurvey.Point(
                            Double.longBitsToDouble(path[i]),
                            Double.longBitsToDouble(path[i + 1]),
                            Double.longBitsToDouble(path[i + 2])));
        var rails = new ArrayList<NoticeSurvey.Stroke>();
        var data = tag.getLongArray("chartRails");
        for (int i = 0; i < data.length; i += 4)
            rails.add(
                    new NoticeSurvey.Stroke(
                            Double.longBitsToDouble(data[i]),
                            Double.longBitsToDouble(data[i + 1]),
                            Double.longBitsToDouble(data[i + 2]),
                            Double.longBitsToDouble(data[i + 3])));
        return new NoticeSurvey.Chart(
                LkjDataCodec.readRoute(tag.getCompound("chartRoute")),
                tag.getList("chartStations", Tag.TAG_COMPOUND).stream()
                        .map(t -> LkjDataCodec.readStation((CompoundTag) t))
                        .toList(),
                points,
                rails);
    }

    private static ListTag writeFiles(List<LkjWorkspace.FileInfo> files) {
        var tags = new ListTag();
        for (var file : files) {
            var item = new CompoundTag();
            item.putString("name", file.name());
            item.putInt("size", file.size());
            item.putLong("modified", file.modified());
            tags.add(item);
        }
        return tags;
    }

    private static List<LkjWorkspace.FileInfo> readFiles(ListTag tags) {
        return tags.stream()
                .map(
                        value -> {
                            var tag = (CompoundTag) value;
                            return new LkjWorkspace.FileInfo(
                                    tag.getString("name"),
                                    tag.getInt("size"),
                                    tag.getLong("modified"));
                        })
                .toList();
    }

    private LkjWorkspaceCodec() {}
}
