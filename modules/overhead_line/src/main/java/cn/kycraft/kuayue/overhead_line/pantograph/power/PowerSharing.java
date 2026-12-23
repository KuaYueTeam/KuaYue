package cn.kycraft.kuayue.overhead_line.pantograph.power;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure multi-pantograph current-sharing arithmetic. One {@link PowerCapacity} is shared among
 * participants in proportion to their demands: when the summed request fits the budget every
 * participant receives its full request, otherwise each receives {@code demand * budget / sum}.
 * Draw and return budgets are shared independently, and non-collecting participants receive zero.
 * The result is deterministic and in input order, so it is safe to persist or send.
 */
public final class PowerSharing {
    private PowerSharing() {
    }

    /**
     * @param identity   pantograph identity
     * @param demand     requested power of that pantograph
     * @param collecting whether that pantograph can collect current right now
     */
    public record Participant(PantographIdentity identity, PowerDemand demand, boolean collecting) {
        public Participant {
            if (identity == null || demand == null) {
                throw new IllegalArgumentException("identity and demand are required");
            }
        }
    }

    /** Accepted power of one participant. */
    public record Share(PantographIdentity identity, double acceptedDrawKilowatts, double acceptedReturnKilowatts) {
    }

    /**
     * Shares {@code capacity} across {@code participants}. A {@code null} capacity yields zero for
     * everyone.
     */
    public static List<Share> share(PowerCapacity capacity, List<Participant> participants) {
        List<Share> shares = new ArrayList<>(participants.size());
        if (capacity == null) {
            for (Participant p : participants) {
                shares.add(new Share(p.identity(), 0.0, 0.0));
            }
            return List.copyOf(shares);
        }
        double totalDraw = 0.0;
        double totalReturn = 0.0;
        for (Participant p : participants) {
            if (!p.collecting()) {
                continue;
            }
            totalDraw += p.demand().requestedDrawKilowatts();
            totalReturn += p.demand().requestedReturnKilowatts();
        }
        double supplyBudget = capacity.maxSupplyKilowatts();
        double returnBudget = capacity.maxReturnKilowatts();
        for (Participant p : participants) {
            if (!p.collecting()) {
                shares.add(new Share(p.identity(), 0.0, 0.0));
                continue;
            }
            double draw = shareOf(p.demand().requestedDrawKilowatts(), totalDraw, supplyBudget);
            double ret = shareOf(p.demand().requestedReturnKilowatts(), totalReturn, returnBudget);
            shares.add(new Share(p.identity(), draw, ret));
        }
        return List.copyOf(shares);
    }

    private static double shareOf(double demand, double totalDemand, double budget) {
        if (demand <= 0.0) {
            return 0.0;
        }
        if (totalDemand <= budget) {
            return demand;
        }
        if (totalDemand <= 0.0) {
            return 0.0;
        }
        return demand * budget / totalDemand;
    }
}
