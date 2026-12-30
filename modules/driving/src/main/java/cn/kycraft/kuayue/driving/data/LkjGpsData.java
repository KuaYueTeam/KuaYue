package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.EPS;

import cn.kycraft.kuayue.driving.survey.LkjLineMap;
import cn.kycraft.kuayue.driving.survey.LkjLineMap.Vertex;

import java.util.*;

/** Optional positioning file loaded alongside one batch of LKJ line data. */
public record LkjGpsData(UUID batchId, Map<UUID, Path> paths) {
    public LkjGpsData {
        paths = Map.copyOf(paths);
    }

    /** The rail centreline in one dimension, indexed by distance from the route origin in metres. */
    public record Path(String dimension, List<Vertex> points) {
        public Path {
            points = List.copyOf(points);
            if (points.size() < 2 || points.getFirst().at() != 0)
                throw new IllegalArgumentException("定位径路缺少起终点");
            double previous = -1;
            for (var v : points) {
                var p = v.point();
                if (!Double.isFinite(p.x) || !Double.isFinite(p.y) || !Double.isFinite(p.z)
                        || !Double.isFinite(v.at()) || v.at() <= previous)
                    throw new IllegalArgumentException("定位点坐标或累计距离无效");
                previous = v.at();
            }
        }

        void checkLength(LkjData.Route route) {
            if (Math.abs(points.getLast().at() - route.length()) > EPS)
                throw new IllegalArgumentException("定位径路长度不符：" + route.name());
        }
    }

    static Path compile(LkjSurveyData.Path path) {
        String dimension = path.sections().getFirst().drawing().dimension();
        for (var section : path.sections())
            if (!dimension.equals(section.drawing().dimension()))
                throw new IllegalArgumentException("定位径路跨越不同维度");
        return new Path(dimension, LkjLineMap.vertices(path));
    }
}
