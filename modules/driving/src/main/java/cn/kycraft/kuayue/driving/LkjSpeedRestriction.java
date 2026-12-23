package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.data.LkjData;

/** The controlling point and its cause, shared by supervision and the history sample. */
record LkjSpeedRestriction(LkjCurve.Point point, boolean special) {
    static final LkjSpeedRestriction NONE = new LkjSpeedRestriction(null, false);

    /** Rounded samples on a braking slope are not successive constant limits. */
    static boolean platform(LkjCurve.Point point) {
        return point != null
                && point.allowedSpeedKph() > 0
                && (point.source() != LkjCurve.Source.TARGET || point.targetDistanceMeters() == 0);
    }

    /** Only the restriction setting the present cap can change the control margins. */
    static boolean special(LkjCurve.Point head, LkjRuntime runtime, LkjNotices notices) {
        if (!platform(head) || runtime == null) return false;
        if (head.source() == LkjCurve.Source.TARGET)
            return head.sourceId().startsWith("cab/side/") || head.sourceId().startsWith("notice/");
        if (head.source() != LkjCurve.Source.LINE) return false;
        double position = runtime.position(), tail = position - runtime.trainLength();
        if (notices.occupied(tail, position) == head.allowedSpeedKph()) return true;
        for (var piece : runtime.pieces()) {
            if (piece.end() < tail || piece.start() > position) continue;
            var route = runtime.data().route(piece.routeId()).orElseThrow();
            for (var limit : route.limits()) {
                if (limit.kmh() != head.allowedSpeedKph()) continue;
                double a = piece.axis(limit.from()), b = piece.axis(limit.to());
                if (Math.min(a, b) > Math.min(piece.end(), position)
                        || Math.max(a, b) < Math.max(piece.start(), tail)) continue;
                if (specificRestriction(runtime.data(), route, limit)) return true;
            }
        }
        return false;
    }

    // The installed speed table has no cause field. Require matching measured endpoints
    // on the same path; simply passing a curve or selecting a siding is insufficient.
    static boolean specificRestriction(
            LkjData.LoadedData data, LkjData.Route route, LkjData.SpeedLimit limit) {
        for (var curve : route.curves())
            if (curve.radius() > 0
                    && curve.radius() <= 400
                    && limit.from() == curve.from()
                    && limit.to() == curve.to()) return true;
        for (var principal : data.routes())
            for (var track : principal.tracks()) {
                if (track.mainLine()
                        || !route.id().equals(track.pathRouteId())
                        || track.entryTurnoutAt() == null
                        || track.exitTurnoutAt() == null) continue;
                if (limit.from() == Math.min(track.entryTurnoutAt(), track.exitTurnoutAt())
                        && limit.to() == Math.max(track.entryTurnoutAt(), track.exitTurnoutAt()))
                    return true;
            }
        return false;
    }
}
