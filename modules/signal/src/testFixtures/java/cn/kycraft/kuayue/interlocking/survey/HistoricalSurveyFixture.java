package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;

import net.minecraft.nbt.*;

import java.util.UUID;

/**
 * Reads historical scenario data solely for regression tests. No production format compatibility.
 */
public final class HistoricalSurveyFixture {
    private HistoricalSurveyFixture() {}

    public static SurveyDocument read(CompoundTag t) {
        var d = new SurveyDocument();
        d.id = t.hasUUID("SheetId") ? t.getUUID("SheetId") : null;
        d.station = t.hasUUID("StationId") ? t.getUUID("StationId") : null;
        d.name = t.getString("Name");
        d.stationCode = t.getString("StationCode");
        d.dimension = t.getString("Dimension");
        d.map = t.contains("Map") ? SurveyDocumentCodec.rails(t.getCompound("Map")) : null;
        d.seed = t.contains("Seed") ? SurveyDocumentCodec.point(t.getCompound("Seed")) : null;
        var s = d.selection;
        s.line = t.hasUUID("ActiveLine") ? t.getUUID("ActiveLine") : null;
        s.route = t.hasUUID("ActiveVisit") ? t.getUUID("ActiveVisit") : null;
        s.filter = t.hasUUID("Filter") ? t.getUUID("Filter") : null;
        s.mode =
                t.contains("Mode")
                        ? StationSheet.Mode.valueOf(t.getString("Mode"))
                        : StationSheet.Mode.SURVEY;
        s.direction =
                t.getBoolean("Up") ? RouteService.Direction.UP : RouteService.Direction.DOWN;
        s.pass = t.getInt("Pass");
        s.page = t.getInt("Page");
        s.pageCount = t.getInt("PageCount");
        d.lines.addAll(
                t.getList("Lines", Tag.TAG_COMPOUND).stream()
                        .map(CompoundTag.class::cast)
                        .map(x -> new Line(x.getUUID("Id"), x.getString("Name")))
                        .toList());
        d.stocks.addAll(
                t.getList("Tracks", Tag.TAG_COMPOUND).stream()
                        .map(CompoundTag.class::cast)
                        .map(HistoricalSurveyFixture::stock)
                        .toList());
        d.routes.addAll(
                t.getList("Visits", Tag.TAG_COMPOUND).stream()
                        .map(CompoundTag.class::cast)
                        .map(SurveyDocumentCodec::route)
                        .toList());
        d.base = t.contains("BasePick") ? source(t.getCompound("BasePick")) : null;
        return d;
    }

    /** Install local terminals on the entry signals of a standalone station test. */
    public static void wireEntries(SurveyDocument doc) {
        var map = doc.map;
        var gates = map.gates.stream().map(g -> {
            if (!g.entry() || g.terminal() != null) return g;
            var terminal = new SurveyRails.Terminal(UUID.randomUUID(), g.id(), null, false);
            return new SurveyRails.Gate(g.point(), g.forward(), g.kind(), g.id(),
                    g.number(), g.configuration(), terminal);
        }).toList();
        doc.map = new SurveyRails(map.rails, gates, map.insulators, map.turns, map.forks,
                map.divisions, map.axleCounters);
    }

    private static <T extends Located> T located(CompoundTag tag, T value) {
        value.id = tag.hasUUID("Id") ? tag.getUUID("Id") : null;
        value.name = tag.getString("Name");
        value.point = tag.contains("Edge") ? SurveyDocumentCodec.point(tag) : null;
        if (tag.contains("Tangent")) {
            var vector = tag.getList("Tangent", Tag.TAG_DOUBLE);
            value.tangent =
                    new net.minecraft.world.phys.Vec3(
                            vector.getDouble(0), vector.getDouble(1), vector.getDouble(2));
        }
        value.pending = tag.getBoolean("Pending");
        return value;
    }

    private static Stock stock(CompoundTag tag) {
        var value = located(tag, new Stock());
        value.pins =
                tag.getList("Pins", Tag.TAG_COMPOUND).stream()
                        .map(CompoundTag.class::cast)
                        .map(SurveyDocumentCodec::point)
                        .toList();
        value.path =
                tag.getList("Path", Tag.TAG_COMPOUND).stream()
                        .map(CompoundTag.class::cast)
                        .map(SurveyDocumentCodec::leg)
                        .toList();
        value.alongTangent = tag.getBoolean("AlongTangent");
        return value;
    }

    private static MileageSource source(CompoundTag tag) {
        var value = located(tag, new MileageSource());
        value.visit = tag.hasUUID("Visit") ? tag.getUUID("Visit") : null;
        return value;
    }
}
