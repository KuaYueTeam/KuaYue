package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import java.util.List;
import java.util.Set;

/** The train-only fixture already has assemblies. Wire its desk exactly as the editor does. */
public final class Td5Wiring {
    private Td5Wiring() {}

    public static void connect(InterlockingProject project, Td5Layout board) {
        StationWiring6502.connect(
                project,
                board,
                java.util.Map.of(),
                java.util.Map.of(),
                java.util.Map.of(),
                List.of(),
                Set.of(),
                java.util.Map.of(),
                java.util.Map.of(),
                java.util.Map.of(),
                List.of(),
                new StationClearance(project));
    }
}
