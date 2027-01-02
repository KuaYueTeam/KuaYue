package cn.kycraft.kuayue.overhead_line.pantograph.power;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/**
 * Extension point for selecting which pantographs of a multi-pantograph vehicle participate in
 * current collection. Defaults select every candidate that is energized and collecting.
 */
@FunctionalInterface
public interface PowerSelectionPolicy {
    /**
     * @param candidates candidate pantographs in deterministic order
     * @param energized  whether one candidate may collect current right now
     * @return selected pantographs, in candidate order
     */
    List<PantographIdentity> select(Collection<PantographIdentity> candidates,
                                    Predicate<PantographIdentity> energized);

    /** Select every candidate that is currently collecting. */
    static PowerSelectionPolicy allCollecting() {
        return (candidates, energized) -> {
            List<PantographIdentity> selected = new ArrayList<>();
            for (PantographIdentity candidate : candidates) {
                if (energized.test(candidate)) {
                    selected.add(candidate);
                }
            }
            return List.copyOf(selected);
        };
    }
}
