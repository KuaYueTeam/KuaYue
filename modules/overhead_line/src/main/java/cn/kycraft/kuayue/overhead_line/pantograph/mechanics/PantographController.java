package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Pure-Java mechanical controller for a single-arm pantograph.
 *
 * <p>The controller is intentionally independent of Minecraft so that it can be
 * unit-tested and reused by the server, train and client layers. It tracks the
 * actual bow-head height (block-local absolute Y) as its primary state. The
 * raise/lower command, mechanical contact and electrical energization are three
 * independent flags; an emergency power cut therefore keeps mechanical contact
 * while clearing {@code energized}.</p>
 *
 * <p>Motion uses a braking-distance profile and a per-tick acceleration limit.
 * The absolute speed limit is {@code motion.maxVerticalSpeed}; active raise and
 * lower use their own speeds, normal wire following uses
 * {@code contactFollowSpeed}, and re-acquiring a lost wire is allowed to use the
 * maximum speed. When the wire moves faster than the limit the bow head
 * temporarily leaves contact, enters {@link PantographMechanicalState#FREE} and
 * re-establishes contact as soon as it catches up.</p>
 */
public final class PantographController {
    private static final double EPSILON = 1.0e-9;

    private final PantographMotion motion;
    private final double minHeight;
    private final double maxHeight;
    private final double contactTolerance;
    private final double detachTolerance;
    private final int unavailableHoldTicks;

    private double previousHeight;
    private double currentHeight;
    private double targetHeight;
    private double verticalVelocity;
    private double contactHeight;
    private boolean raisedCommand;
    private PantographMechanicalState mechanicalState;
    private boolean inContact;
    private boolean energized;

    private int unavailableTicks;
    private boolean offlineChasing;
    private long tickCounter;

    private final CopyOnWriteArrayList<Consumer<PantographEvent>> listeners = new CopyOnWriteArrayList<>();

    /**
     * @param motion              motion limits, block/tick and block/tick^2
     * @param minHeight           lowest allowed contact reference height (block-local Y)
     * @param maxHeight           highest allowed contact reference height (block-local Y)
     * @param contactTolerance    |wire - bow| at or below which contact is established
     * @param detachTolerance     |wire - bow| above which contact is lost; >= contactTolerance
     * @param unavailableHoldTicks number of UNAVAILABLE ticks to hold the last height; 0 means climb immediately
     */
    public PantographController(
            PantographMotion motion,
            double minHeight,
            double maxHeight,
            double contactTolerance,
            double detachTolerance,
            int unavailableHoldTicks) {
        this.motion = Objects.requireNonNull(motion, "motion");
        if (!Double.isFinite(minHeight) || !Double.isFinite(maxHeight) || minHeight >= maxHeight) {
            throw new IllegalArgumentException("minHeight and maxHeight must be finite with minHeight < maxHeight");
        }
        if (!Double.isFinite(contactTolerance) || contactTolerance < 0.0) {
            throw new IllegalArgumentException("contactTolerance must be finite and >= 0");
        }
        if (!Double.isFinite(detachTolerance) || detachTolerance < contactTolerance) {
            throw new IllegalArgumentException("detachTolerance must be finite and >= contactTolerance");
        }
        if (unavailableHoldTicks < 0) {
            throw new IllegalArgumentException("unavailableHoldTicks must be >= 0");
        }
        this.minHeight = minHeight;
        this.maxHeight = maxHeight;
        this.contactTolerance = contactTolerance;
        this.detachTolerance = detachTolerance;
        this.unavailableHoldTicks = unavailableHoldTicks;

        this.previousHeight = minHeight;
        this.currentHeight = minHeight;
        this.targetHeight = minHeight;
        this.verticalVelocity = 0.0;
        this.contactHeight = Double.NaN;
        this.raisedCommand = false;
        this.mechanicalState = PantographMechanicalState.LOWERED;
        this.inContact = false;
        this.energized = false;
    }

    /**
     * Exports every mutable field that affects later ticks, for persistence in
     * NBT. Listeners are live runtime state and are not included.
     *
     * @return an immutable snapshot of the current mechanical state
     */
    public PantographControllerSnapshot snapshot() {
        return new PantographControllerSnapshot(
                previousHeight, currentHeight, targetHeight, verticalVelocity, contactHeight,
                raisedCommand, mechanicalState, inContact, energized, unavailableTicks,
                offlineChasing, tickCounter);
    }

    /**
     * Recreates a controller from a persisted snapshot.
     *
     * <p>Finite bow-head heights ({@code previousHeight}, {@code currentHeight},
     * {@code targetHeight}) and the vertical velocity are clamped into their
     * legal ranges, and negative counters are clamped to zero. The known
     * contact-wire height is not clamped: a wire may legitimately sit outside
     * the mechanical travel range while the bow head stays within it. A
     * {@code null} snapshot, any non-finite bow-head height or velocity, an
     * infinite contact height, or a {@code null} mechanical state is treated
     * as corrupt input: the result is a fresh controller in the safe {@link
     * PantographMechanicalState#LOWERED} state instead of throwing. A
     * {@code NaN} contact height is valid and means that no wire is known.</p>
     *
     * @param motion               motion limits for the restored controller
     * @param minHeight            lowest allowed bow-head height
     * @param maxHeight            highest allowed bow-head height
     * @param contactTolerance     tolerance for establishing contact
     * @param detachTolerance      tolerance for losing contact
     * @param unavailableHoldTicks ticks to hold while a contact query is unavailable
     * @param snapshot             state previously exported by {@link #snapshot()}, may be null
     * @return a controller positioned at the sanitized persisted state
     * @throws IllegalArgumentException if the configuration parameters themselves are invalid
     */
    public static PantographController restore(
            PantographMotion motion,
            double minHeight,
            double maxHeight,
            double contactTolerance,
            double detachTolerance,
            int unavailableHoldTicks,
            PantographControllerSnapshot snapshot) {
        PantographController controller = new PantographController(
                motion, minHeight, maxHeight, contactTolerance, detachTolerance, unavailableHoldTicks);
        if (snapshot == null || !isRestorable(snapshot)) {
            return controller;
        }

        controller.previousHeight = clamp(snapshot.previousHeight(), minHeight, maxHeight);
        controller.currentHeight = clamp(snapshot.currentHeight(), minHeight, maxHeight);
        controller.targetHeight = clamp(snapshot.targetHeight(), minHeight, maxHeight);
        double maximumSpeed = motion.maxVerticalSpeed();
        controller.verticalVelocity = clamp(snapshot.verticalVelocity(), -maximumSpeed, maximumSpeed);
        controller.contactHeight = snapshot.contactHeight();
        controller.raisedCommand = snapshot.raisedCommand();
        controller.mechanicalState = snapshot.mechanicalState();
        controller.inContact = snapshot.inContact();
        controller.energized = snapshot.energized();
        controller.unavailableTicks = Math.max(0, snapshot.unavailableTicks());
        controller.offlineChasing = snapshot.offlineChasing();
        controller.tickCounter = Math.max(0L, snapshot.tickCounter());
        return controller;
    }

    private static boolean isRestorable(PantographControllerSnapshot snapshot) {
        if (snapshot.mechanicalState() == null || Double.isInfinite(snapshot.contactHeight())) {
            return false;
        }
        return Double.isFinite(snapshot.previousHeight())
                && Double.isFinite(snapshot.currentHeight())
                && Double.isFinite(snapshot.targetHeight())
                && Double.isFinite(snapshot.verticalVelocity());
    }

    /**
     * Advances the mechanism by one tick.
     *
     * @param input contact wire observation for this tick
     * @return all events produced by this tick, in emission order
     */
    public List<PantographEvent> tick(ContactInput input) {
        Objects.requireNonNull(input, "input");
        long tick = ++tickCounter;
        previousHeight = currentHeight;
        PantographMechanicalState oldState = mechanicalState;
        boolean oldContact = inContact;
        boolean oldEnergized = energized;
        boolean hadContactAtTickStart = inContact;

        boolean found = input.kind() == ContactInput.Kind.FOUND;
        boolean unavailable = input.kind() == ContactInput.Kind.UNAVAILABLE;
        double wireHeight = found ? input.targetHeight() : Double.NaN;

        if (found) {
            contactHeight = wireHeight;
        } else if (!unavailable) {
            contactHeight = Double.NaN;
        }
        if (!unavailable) {
            unavailableTicks = 0;
        }

        boolean holdingUnavailable = false;
        if (unavailable && raisedCommand) {
            unavailableTicks++;
            if (unavailableTicks <= unavailableHoldTicks) {
                holdingUnavailable = true;
                targetHeight = currentHeight;
                verticalVelocity = 0.0;
                energized = false;
                // Mechanical contact is retained during the short hold; only power is paused.
            } else {
                inContact = false;
                energized = false;
                offlineChasing = true;
                contactHeight = Double.NaN;
                targetHeight = maxHeight;
                moveToward(maxHeight, motion.activeRaiseSpeed());
            }
        } else if (!raisedCommand) {
            offlineChasing = false;
            updateContact(found, wireHeight, input.energized());
            targetHeight = minHeight;
            moveToward(minHeight, motion.activeLowerSpeed());
            updateContact(found, wireHeight, input.energized());
        } else if (found) {
            boolean hadContact = inContact;
            updateContact(true, wireHeight, input.energized());
            targetHeight = clamp(wireHeight, minHeight, maxHeight);
            double speedLimit;
            if (inContact) {
                speedLimit = motion.contactFollowSpeed();
            } else if (offlineChasing || hadContact || wireHeight < currentHeight) {
                // Catching a lost wire or pressing down onto a lower wire must be prompt.
                speedLimit = motion.maxVerticalSpeed();
            } else {
                speedLimit = motion.activeRaiseSpeed();
            }
            moveToward(targetHeight, speedLimit);
            updateContact(true, wireHeight, input.energized());
            if (hadContactAtTickStart && !inContact) {
                offlineChasing = true;
            }
            if (inContact) {
                offlineChasing = false;
            }
        } else {
            // ABSENT: climb to the top stop with no contact and no power. Losing
            // an established wire enters the free-climb phase; a pantograph that
            // has not touched a wire yet is still in its initial RAISING phase.
            if (hadContactAtTickStart) {
                offlineChasing = true;
            }
            inContact = false;
            energized = false;
            targetHeight = maxHeight;
            moveToward(maxHeight, motion.activeRaiseSpeed());
        }

        if (!holdingUnavailable) {
            mechanicalState = determineState();
        }

        List<PantographEvent> events = new ArrayList<>(3);
        if (oldContact != inContact) {
            events.add(event(inContact ? PantographEvent.Type.CONTACT_ESTABLISHED
                    : PantographEvent.Type.CONTACT_LOST, oldState, tick));
        }
        if (oldEnergized != energized) {
            events.add(event(PantographEvent.Type.ENERGY_CHANGED, oldState, tick));
        }
        if (oldState != mechanicalState) {
            events.add(event(PantographEvent.Type.STATE_CHANGED, oldState, tick));
        }
        for (PantographEvent event : events) {
            notifyListeners(event);
        }
        return List.copyOf(events);
    }

    private PantographMechanicalState determineState() {
        if (!raisedCommand) {
            return currentHeight <= minHeight + EPSILON
                    ? PantographMechanicalState.LOWERED
                    : PantographMechanicalState.LOWERING;
        }
        if (inContact) {
            return PantographMechanicalState.CONTACT;
        }
        if (offlineChasing) {
            return PantographMechanicalState.FREE;
        }
        if (targetHeight > currentHeight + EPSILON && currentHeight < maxHeight - EPSILON) {
            return PantographMechanicalState.RAISING;
        }
        return PantographMechanicalState.FREE;
    }

    /**
     * Applies contact hysteresis at the current bow-head height.
     */
    private void updateContact(boolean found, double wireHeight, boolean powered) {
        if (!found) {
            inContact = false;
            energized = false;
            return;
        }
        double difference = Math.abs(wireHeight - currentHeight);
        if (inContact) {
            if (difference > detachTolerance) {
                inContact = false;
                energized = false;
            } else {
                energized = powered;
            }
        } else if (difference <= contactTolerance) {
            inContact = true;
            energized = powered;
        } else {
            energized = false;
        }
    }

    /**
     * Moves the bow head toward {@code target} with bounded acceleration and
     * speed. A braking-distance cap prevents overshoot while still giving smooth
     * acceleration/deceleration.
     */
    private void moveToward(double target, double speedLimit) {
        double acceleration = motion.acceleration();
        double absoluteLimit = Math.min(speedLimit, motion.maxVerticalSpeed());
        double error = target - currentHeight;

        double desiredVelocity;
        if (Math.abs(error) <= EPSILON) {
            desiredVelocity = 0.0;
        } else {
            double brakingSpeed = discreteBrakingSpeed(Math.abs(error), acceleration);
            double magnitude = Math.min(absoluteLimit, brakingSpeed);
            desiredVelocity = Math.copySign(magnitude, error);
        }

        double deltaVelocity = desiredVelocity - verticalVelocity;
        if (Math.abs(deltaVelocity) <= acceleration) {
            verticalVelocity = desiredVelocity;
        } else {
            verticalVelocity += Math.copySign(acceleration, deltaVelocity);
        }
        verticalVelocity = clamp(verticalVelocity, -motion.maxVerticalSpeed(), motion.maxVerticalSpeed());

        double step = Math.abs(error) <= EPSILON ? 0.0 : verticalVelocity;
        if (Math.abs(error) > EPSILON && Math.signum(step) == Math.signum(error)
                && Math.abs(step) > Math.abs(error)) {
            step = error;
            verticalVelocity = step;
        }

        double nextHeight = currentHeight + step;
        if (nextHeight >= maxHeight) {
            nextHeight = maxHeight;
        } else if (nextHeight <= minHeight) {
            nextHeight = minHeight;
        }
        currentHeight = nextHeight;
    }

    private PantographEvent event(PantographEvent.Type type, PantographMechanicalState oldState, long tick) {
        return new PantographEvent(type, oldState, mechanicalState, previousHeight, currentHeight,
                inContact, energized, contactHeight, tick);
    }

    private void notifyListeners(PantographEvent event) {
        for (Consumer<PantographEvent> listener : listeners) {
            try {
                listener.accept(event);
            } catch (RuntimeException ex) {
                // A broken sync listener must not break the mechanical simulation.
                org.slf4j.LoggerFactory.getLogger(PantographController.class)
                        .error("Pantograph event listener failed for {}", event, ex);
            }
        }
    }

    /**
     * Largest speed whose discrete braking profile (speed reduced by
     * {@code acceleration} every tick) can still stop within {@code distance}.
     * Solving against the discrete profile keeps the final stop within the
     * per-tick acceleration limit, instead of dropping the velocity abruptly
     * when the target is reached.
     */
    private static double discreteBrakingSpeed(double distance, double acceleration) {
        if (distance <= 0.0) {
            return 0.0;
        }
        double speed = Math.sqrt(2.0 * acceleration * distance);
        for (int i = 0; i < 24; i++) {
            double steps = Math.max(1.0, Math.ceil(speed / acceleration));
            double next = (distance + acceleration * steps * (steps - 1.0) / 2.0) / steps;
            if (Math.abs(next - speed) <= 1.0e-14 * Math.max(1.0, next)) {
                return next;
            }
            speed = next;
        }
        return speed;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public void addListener(Consumer<PantographEvent> listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }

    public void removeListener(Consumer<PantographEvent> listener) {
        listeners.remove(listener);
    }

    /** Sets the raise/lower command independently from contact and power. */
    public void setRaised(boolean raised) {
        this.raisedCommand = raised;
    }

    public PantographMotion getMotion() {
        return motion;
    }

    public double getPreviousHeight() {
        return previousHeight;
    }

    public double getCurrentHeight() {
        return currentHeight;
    }

    public double getTargetHeight() {
        return targetHeight;
    }

    public double getVerticalVelocity() {
        return verticalVelocity;
    }

    public double getMinHeight() {
        return minHeight;
    }

    public double getMaxHeight() {
        return maxHeight;
    }

    /** Known contact-wire height (block-local Y), or NaN when no wire is known. */
    public double getContactHeight() {
        return contactHeight;
    }

    public boolean isRaisedCommand() {
        return raisedCommand;
    }

    public PantographMechanicalState getMechanicalState() {
        return mechanicalState;
    }

    public boolean isInContact() {
        return inContact;
    }

    public boolean isEnergized() {
        return energized;
    }

    public double getContactTolerance() {
        return contactTolerance;
    }

    public double getDetachTolerance() {
        return detachTolerance;
    }

    public int getUnavailableHoldTicks() {
        return unavailableHoldTicks;
    }

    public long getTickCounter() {
        return tickCounter;
    }
}
