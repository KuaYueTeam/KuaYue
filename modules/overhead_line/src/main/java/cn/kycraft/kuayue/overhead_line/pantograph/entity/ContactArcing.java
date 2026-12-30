package cn.kycraft.kuayue.overhead_line.pantograph.entity;

import cn.kycraft.kuayue.overhead_line.pantograph.contact.ContactQuery;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.ContactQueryResult;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.ElectricalState;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.TransientEvent;
import net.minecraft.world.phys.Vec3;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;

/** Visual contact interruptions for one moving bow. Never supplies power to the vehicle. */
final class ContactArcing {
    private Vec3 previousOrigin;
    private long lastContact = Long.MIN_VALUE;
    private long nextFlash;
    private boolean nearRunner;
    private Vec3 travelDirection = Vec3.ZERO;

    Vec3 travelDirection() {
        return travelDirection;
    }

    boolean tick(long tick, Vec3 origin, boolean raised, boolean touching, ContactQueryResult result,
                 BooleanSupplier nearInsulator, BooleanSupplier snow, DoubleSupplier random) {
        Vec3 delta = previousOrigin == null ? Vec3.ZERO : origin.subtract(previousOrigin);
        double travel = delta.length();
        previousOrigin = origin;
        // Until electrification is available, only the effect treats a conducting contact as live.
        if (!raised || result.isUnavailable() || result.electricalState() == ElectricalState.DEENERGIZED
                || travel > ContactQuery.DEFAULT_TELEPORT_THRESHOLD) {
            nearRunner = false;
            lastContact = Long.MIN_VALUE;
            return false;
        }
        if (!touching || !result.currentCollecting()) return false;
        boolean recovered = lastContact >= tick - 3 && (lastContact < tick - 1
                || result.transientEvents().stream().anyMatch(e -> e.kind() == TransientEvent.Kind.GAP_CROSSED));
        lastContact = tick;
        boolean near = nearInsulator.getAsBoolean();
        // One chance on each conducting approach, also handling a whole runner crossed in one tick.
        boolean edge = near && !nearRunner || result.transientEvents().stream()
                .anyMatch(e -> e.kind() == TransientEvent.Kind.INSULATOR_PASSED);
        nearRunner = near;
        if (travel < .001 || tick < nextFlash) return false;
        // Model brief losses on a frosted wire per metre travelled, independent of tick rate.
        double chance = snow.getAsBoolean() ? -Math.expm1(-travel / 5) : 0;
        if (edge) chance = 1 - (1 - chance) * .25;
        if (!recovered && (chance == 0 || random.getAsDouble() >= chance)) return false;
        travelDirection = delta.normalize();
        nextFlash = tick + 5;
        return true;
    }
}
