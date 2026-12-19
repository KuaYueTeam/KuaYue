package cn.kycraft.kuayue.interlocking.plan;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import net.minecraft.world.phys.Vec3;
import java.util.Map;

/** Read-only station coordinates shared with interlocking generation. */
public final class StationCoordinates {
    private final Td5Planner planner;

    public StationCoordinates(SurveyDocument document, InterlockingPlan plan,
            Map<String, String> names, Map<String, String> paired) {
        planner = new Td5Planner(document, plan, names, paired);
    }

    public double u(Vec3 point) { return planner.u(point); }
    public double v(Vec3 point) { return planner.v(point); }
    public double center() { return planner.center; }
}
