package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Source of the electrical state used by a contact query.
 *
 * <p>Mechanical contact is never coupled to this source: a mechanically contacting bow on a
 * de-energized or electrically unknown wire is reported as found/contacting, with the electrical
 * state carried alongside.</p>
 */
@FunctionalInterface
public interface EnergizedStateSource {
    /**
     * Default source: reuses the state reported by the {@link ContactWireSource} entry. The real
     * overhead-line data currently reports {@link ElectricalState#UNAVAILABLE}.
     */
    EnergizedStateSource WIRE_STATES = (wire, contactPoint) -> wire.electricalState();

    /**
     * Returns the electrical state at the contact point.
     *
     * @param wire         source entry that was found
     * @param contactPoint world-space contact point on the wire
     * @return electrical state; {@code null} is treated as {@link ElectricalState#UNAVAILABLE}
     */
    @Nullable
    ElectricalState stateAt(ContactWireSource.ContactWire wire, Vec3 contactPoint);
}
