package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

/** A rail index is only meaningful inside the server-validated revision of a drawing. */
record SurveyTarget(int rail, double metres) {
    Point resolve(SurveyRails map) {
        if (rail < 0 || rail >= map.rails.size() || !Double.isFinite(metres))
            throw new IllegalArgumentException("请在图上选择钢轨");
        var r = map.rails.get(rail);
        if (metres < r.lo() - EPS || metres > r.hi() + EPS)
            throw new IllegalArgumentException("选点在图幅外");
        return r.point(Math.clamp(metres, r.lo(), r.hi()));
    }

    static SurveyTarget of(SurveyRails map, Point point) {
        return new SurveyTarget(map.rails.indexOf(map.rail(point)), point.at());
    }
}
