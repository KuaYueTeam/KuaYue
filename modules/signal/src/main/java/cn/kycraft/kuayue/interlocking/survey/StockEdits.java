package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;
import java.util.stream.Stream;

/** A stock edit includes invalidation of every affected adopted route or draft. */
final class StockEdits {
    private StockEdits() {}

    static void replacePath(StationSheet sheet, Stock stock, List<Point> pins, List<Leg> path) {
        boolean changed = !stock.path.equals(path) || stock.pending != path.isEmpty();
        stock.pins = List.copyOf(pins);
        stock.path = List.copyOf(path);
        stock.pending = path.isEmpty();
        if (changed) invalidateRoutes(sheet, stock.id);
    }

    static void remove(StationSheet sheet, Stock stock) {
        invalidateRoutes(sheet, stock.id);
        sheet.document.stocks.remove(stock);
    }

    static void rename(StationSheet sheet, Stock stock, String name) {
        stock.name = name;
        for (var route : sheet.document.routes)
            pins(route).filter(p -> stock.id.equals(p.stock)).forEach(p -> p.name = name);
    }

    static void invalidateRoutes(StationSheet sheet, UUID stock) {
        for (var route : sheet.document.routes) {
            if (route.via().stream().anyMatch(p -> stock.equals(p.stock)))
                RouteEdits.invalidate(route);
            else if (route.draft != null
                    && route.draft.via.stream().anyMatch(p -> stock.equals(p.stock)))
                RouteEdits.cancelPreview(route);
        }
    }

    private static Stream<Waypoint> pins(Route r) {
        return Stream.concat(
                r.via().stream(), r.draft == null ? Stream.empty() : r.draft.via.stream());
    }
}
