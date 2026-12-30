package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Stateful contact query for one pantograph.
 *
 * <p>The query converts the bow-head pose into local coordinates, reads candidate wires from the
 * {@link ContactSpatialIndex} and intersects them with the bow at its longitudinal station. It
 * never loads chunks and never walks the complete connection list: only the chunks under the bow
 * head (and under its swept path) are looked up.</p>
 *
 * <h2>Height and lateral model</h2>
 * <ul>
 *   <li>The supplied {@link PantographLocalFrame} origin is the installation position (normally
 *       the block origin, so local Y is the block-local absolute Y of the contract), not the bow
 *       head. Local {@code +X} is lateral, {@code +Y} is lift and {@code +Z} is longitudinal; all
 *       heights in the result are local Y in that frame.</li>
 *   <li>The bow head centre is at local {@code (0, bowHeadHeight, bowHeadZOffset)}. Rotation,
 *       ramp and roll are already carried by the frame axes. A nonzero {@code bowHeadZOffset}
 *       moves the head centre (and therefore the wire crossing plane, the sweep path and the
 *       reported contact point) along the frame's longitudinal axis; callers must pass the
 *       current offset when the head moves longitudinally.</li>
 *   <li>Lateral distances are measured from the head centre. A wire whose lateral distance is at
 *       most {@code slidingPlateWidth / 2} is in the current-collecting zone; between that and
 *       {@code bowAngleWidth / 2} it is mechanical lead-in; beyond it is not a candidate. The
 *       widths are the full widths defined by the contract.</li>
 *   <li>Among all crossing candidate wires the mechanically lowest one is selected. Ties prefer
 *       the smaller lateral distance, then the lexicographically smaller wire reference.</li>
 * </ul>
 *
 * <h2>Contact hysteresis</h2>
 * <p>Contact is established at or below {@code contactTolerance} and, once established on the same
 * wire, retained until the gap exceeds {@code detachTolerance}. A gap or an absent wire clears
 * contact; a different wire can only be contacted through the normal {@code contactTolerance}.
 * {@code currentCollecting} is contact AND the contact inside the effective sliding-plate zone.
 * The final sample at the current position is authoritative for the persistent state.</p>
 *
 * <h2>Sweep, teleport and unavailability</h2>
 * <p>When the previous head position is known and within the teleport threshold, the path from
 * the previous position to the current one is sampled at no more than {@code maxSweepStep} blocks
 * and the hysteresis state evolves through the samples. Intermediate wire and gap excursions are
 * reported as {@link TransientEvent}s without changing the current result. A world change or a
 * displacement above the teleport threshold resets the state and queries only the current
 * position; no chained sweep across the world is performed. Any unavailable chunk (or an
 * unavailable source) makes the whole result {@code UNAVAILABLE} and clears the contact state.
 * When the previous head position is {@code null}, no sweep is performed and the current
 * position is evaluated directly.</p>
 *
 * <p>Instances keep per-pantograph hysteresis state and are not thread-safe; use one instance per
 * pantograph on the server thread.</p>
 */
public final class ContactQuery {
    /** Default and maximum sweep step in blocks. One step is of the order of the bow's longitudinal size. */
    public static final double MAX_SWEEP_STEP = 0.25;

    /** Default distance above which the head is considered teleported (no sweep). */
    public static final double DEFAULT_TELEPORT_THRESHOLD = 64.0;

    private static final int MAX_SWEEP_SAMPLES = 20_000;
    private static final double EPSILON = 1.0e-9;

    /**
     * Pose of the bow head for one query.
     *
     * @param frame                 installation frame (origin = installation position, local axes),
     *                              not the bow head
     * @param bowHeadHeight         bow head centre height in local Y (block-local absolute Y)
     * @param bowHeadZOffset        bow head centre offset in local Z from the installation frame
     *                              origin (blocks); the current head centre is
     *                              {@code frame.toWorld(0, bowHeadHeight, bowHeadZOffset)}. Pass
     *                              the current longitudinal offset whenever the head moves along
     *                              the frame; {@code 0} keeps the legacy installation-station
     *                              behaviour.
     * @param previousHeadWorld     world-space bow head centre from the previous tick, or
     *                              {@code null} when tracking just started or a sweep must not be
     *                              performed
     */
    public record Pose(PantographLocalFrame frame, double bowHeadHeight, double bowHeadZOffset,
                       @Nullable Vec3 previousHeadWorld) {
        public Pose {
            Objects.requireNonNull(frame, "frame");
            if (!Double.isFinite(bowHeadHeight)) {
                throw new IllegalArgumentException("bowHeadHeight must be finite");
            }
            if (!Double.isFinite(bowHeadZOffset)) {
                throw new IllegalArgumentException("bowHeadZOffset must be finite");
            }
            if (previousHeadWorld != null && (!Double.isFinite(previousHeadWorld.x)
                    || !Double.isFinite(previousHeadWorld.y) || !Double.isFinite(previousHeadWorld.z))) {
                throw new IllegalArgumentException("previousHeadWorld must be finite");
            }
        }

        /** Pose at the installation longitudinal station ({@code bowHeadZOffset = 0}), no sweep. */
        public Pose(PantographLocalFrame frame, double bowHeadHeight) {
            this(frame, bowHeadHeight, 0.0, null);
        }

        /**
         * Pose at the installation longitudinal station ({@code bowHeadZOffset = 0}) with a
         * previous head position for the sweep.
         */
        public Pose(PantographLocalFrame frame, double bowHeadHeight, @Nullable Vec3 previousHeadWorld) {
            this(frame, bowHeadHeight, 0.0, previousHeadWorld);
        }

        /** Pose at a longitudinal offset with no previous position (first query / no sweep). */
        public Pose(PantographLocalFrame frame, double bowHeadHeight, double bowHeadZOffset) {
            this(frame, bowHeadHeight, bowHeadZOffset, null);
        }

        /** Head centre in frame-local coordinates. */
        public Vec3 headLocal() {
            return new Vec3(0.0, bowHeadHeight, bowHeadZOffset);
        }
    }

    /**
     * Geometric parameters in blocks. A zero strip spacing samples a single sliding surface.
     * For twin strips the lower of the two wire crossings limits the raised bow.
     */
    public record Parameters(double slidingPlateWidth, double bowAngleWidth, double contactTolerance,
                             double detachTolerance, double maxSweepStep, double teleportThreshold, double stripSpacing) {
        public Parameters {
            requireFinitePositive(slidingPlateWidth, "slidingPlateWidth");
            requireFinitePositive(bowAngleWidth, "bowAngleWidth");
            if (bowAngleWidth + EPSILON < slidingPlateWidth) {
                throw new IllegalArgumentException("bowAngleWidth must be at least slidingPlateWidth");
            }
            if (!Double.isFinite(contactTolerance) || contactTolerance < 0.0) {
                throw new IllegalArgumentException("contactTolerance must be finite and non-negative");
            }
            if (!Double.isFinite(detachTolerance) || detachTolerance < contactTolerance) {
                throw new IllegalArgumentException("detachTolerance must be finite and at least contactTolerance");
            }
            if (!Double.isFinite(stripSpacing) || stripSpacing < 0)
                throw new IllegalArgumentException("stripSpacing must be finite and non-negative");
            requireFinitePositive(maxSweepStep, "maxSweepStep");
            requireFinitePositive(teleportThreshold, "teleportThreshold");
        }

        /** Parameters with the contract sweep step and teleport threshold. */
        public static Parameters of(double slidingPlateWidth, double bowAngleWidth,
                                    double contactTolerance, double detachTolerance) {
            return of(slidingPlateWidth, bowAngleWidth, contactTolerance, detachTolerance, 0);
        }

        /** Uses two parallel strips separated longitudinally by the given centre spacing in blocks. */
        public static Parameters of(double slidingPlateWidth, double bowAngleWidth,
                                    double contactTolerance, double detachTolerance, double stripSpacing) {
            return new Parameters(slidingPlateWidth, bowAngleWidth, contactTolerance, detachTolerance,
                    MAX_SWEEP_STEP, DEFAULT_TELEPORT_THRESHOLD, stripSpacing);
        }

        public Parameters withSweep(double maxSweepStep, double teleportThreshold) {
            return new Parameters(slidingPlateWidth, bowAngleWidth, contactTolerance, detachTolerance,
                    maxSweepStep, teleportThreshold, stripSpacing);
        }
    }

    private record Candidate(ContactWireSource.ContactWire wire, double lateral, double yLocal, Vec3 contactWorld) {
        String wireRef() {
            return wire.wireRef();
        }

        /** Vertical distance between the head center and the wire at this sample. */
        double gap() {
            return Math.abs(yLocal);
        }
    }

    private record SampleOutcome(Vec3 headWorld, @Nullable Candidate candidate, boolean inContact,
                                 boolean collecting, boolean insulated) {}

    private static final class ContactState {
        boolean inContact;
        @Nullable
        String wireRef;
    }

    private List<SampleOutcome> lastSweep = List.of();
    private final ContactSpatialIndex index;
    private final ContactWireSource source;
    private final EnergizedStateSource energizedStates;

    private boolean inContact;
    @Nullable
    private String lastWireRef;
    @Nullable
    private Object lastWorld;

    public ContactQuery(ContactSpatialIndex index) {
        this(index, EnergizedStateSource.WIRE_STATES);
    }

    public ContactQuery(ContactSpatialIndex index, EnergizedStateSource energizedStates) {
        this.index = Objects.requireNonNull(index, "index");
        this.source = index.source();
        this.energizedStates = Objects.requireNonNull(energizedStates, "energizedStates");
    }

    /** Creates a query with its own spatial index over {@code source}. */
    public static ContactQuery of(ContactWireSource source) {
        return new ContactQuery(new ContactSpatialIndex(Objects.requireNonNull(source, "source")));
    }

    /** Creates a query with its own spatial index and a custom energized-state source. */
    public static ContactQuery of(ContactWireSource source, EnergizedStateSource energizedStates) {
        return new ContactQuery(new ContactSpatialIndex(Objects.requireNonNull(source, "source")), energizedStates);
    }

    public ContactSpatialIndex index() {
        return index;
    }

    /** Whether the bow is currently mechanically in contact with a wire. */
    public boolean inContact() {
        return inContact;
    }

    /**
     * Reference of the wire selected by the latest query (the mechanical candidate even when the
     * bow is above it), or {@code null} after ABSENT, UNAVAILABLE, teleport or a world reset.
     */
    public @Nullable String lastWireRef() {
        return lastWireRef;
    }

    /** A continuous collected interval on a particular wire, in world coordinates and travel order. */
    public record Slide(String wireRef, Vec3 from, Vec3 to) {}

    /**
     * Returns contact intervals of the last completed sweep. At a joint both spans project
     * the crossing onto their own endpoint. A gap, teleport or unavailable sample cannot
     * bridge two separate contacts.
     */
    public List<Slide> slides() {
        if (lastSweep.isEmpty()) return List.of();
        var result = new ArrayList<Slide>();
        for (int i = 0; i < lastSweep.size(); i++) {
            var start = lastSweep.get(i);
            if (!start.collecting()) continue;
            String ref = start.candidate().wireRef();
            Vec3 from = start.candidate().contactWorld();
            if (i > 0 && lastSweep.get(i - 1).collecting())
                from = lastSweep.get(i - 1).candidate().contactWorld();
            while (i + 1 < lastSweep.size() && lastSweep.get(i + 1).collecting()
                    && lastSweep.get(i + 1).candidate().wireRef().equals(ref)) i++;
            Vec3 to = lastSweep.get(i).candidate().contactWorld();
            if (i + 1 < lastSweep.size() && lastSweep.get(i + 1).collecting())
                to = lastSweep.get(i + 1).candidate().contactWorld();
            if (from.distanceToSqr(to) > EPSILON * EPSILON) result.add(new Slide(ref, from, to));
        }
        return result;
    }

    /** Clears the hysteresis state. The next query behaves like a first query at its position. */
    public void reset() {
        inContact = false;
        lastWireRef = null;
        lastWorld = null;
        lastSweep = List.of();
    }

    /**
     * Evaluates the contact state at the supplied pose.
     *
     * @param worldIdentity stable identity object of the world/level (normally the {@code Level});
     *                      a change resets contact state and the index
     * @param pose          bow-head pose
     * @param parameters    widths and tolerances
     * @param gameTime      current game time, used by the low-frequency index rebuild
     */
    public ContactQueryResult query(Object worldIdentity, Pose pose, Parameters parameters, long gameTime) {
        Objects.requireNonNull(worldIdentity, "worldIdentity");
        Objects.requireNonNull(pose, "pose");
        Objects.requireNonNull(parameters, "parameters");

        lastSweep = List.of();
        PantographLocalFrame frame = pose.frame();
        // The head can sit at a nonzero longitudinal offset in the installation frame (for
        // example a folded arm or a tilted head); derive the actual head position from the pose
        // so the sweep and the crossing plane use the real station instead of the block origin.
        Vec3 currentHead = frame.toWorld(pose.headLocal());

        boolean worldChanged = lastWorld != null && lastWorld != worldIdentity;
        Vec3 previousHead = pose.previousHeadWorld();
        boolean teleport = previousHead != null
                && previousHead.distanceToSqr(currentHead)
                > parameters.teleportThreshold() * parameters.teleportThreshold();
        if (worldChanged || teleport) {
            inContact = false;
            lastWireRef = null;
        }
        lastWorld = worldIdentity;

        if (!source.isAvailable()) {
            // Do not leave an earlier snapshot active while the source is unreadable; on the
            // next available query the index must rebuild before serving wires again.
            index.markSourceUnavailable();
            return unavailable(UnavailableReason.SOURCE_UNAVAILABLE);
        }

        index.ensureFresh(worldIdentity, BlockPos.containing(currentHead), gameTime, true);

        if (!source.isAvailable()) {
            index.markSourceUnavailable();
            return unavailable(UnavailableReason.SOURCE_UNAVAILABLE);
        }
        if (index.recoveredDuringEnsure()) {
            // The index was just rebuilt after a failed/unavailable snapshot. Report this one
            // observation as unavailable instead of silently treating the previous failure as an
            // empty world; the rebuilt snapshot is used by the next query.
            return unavailable(UnavailableReason.INDEX_UNAVAILABLE);
        }

        boolean sweep = previousHead != null && !worldChanged && !teleport;
        List<Vec3> sweepHeads = new ArrayList<>();
        if (sweep) {
            double distance = previousHead.distanceTo(currentHead);
            int steps = distance <= EPSILON ? 0 : (int) Math.ceil(distance / parameters.maxSweepStep());
            steps = Math.min(steps, MAX_SWEEP_SAMPLES);
            Vec3 delta = currentHead.subtract(previousHead);
            sweepHeads.add(previousHead);
            for (int i = 1; i < steps; i++) {
                sweepHeads.add(previousHead.add(delta.scale((double) i / steps)));
            }
            sweepHeads.add(currentHead);
        } else {
            sweepHeads.add(currentHead);
        }

        ContactState state = new ContactState();
        state.inContact = inContact;
        state.wireRef = lastWireRef;
        List<SampleOutcome> outcomes = new ArrayList<>(sweepHeads.size());

        for (Vec3 headWorld : sweepHeads) {
            Evaluation evaluation = evaluateAt(frame, headWorld, parameters);
            if (evaluation.unavailableReason != null) {
                return unavailable(evaluation.unavailableReason);
            }
            Candidate candidate = evaluation.candidate;
            boolean contacting = updateContactState(state, candidate, parameters);
            boolean collecting = contacting && candidate != null
                    && candidate.lateral() <= parameters.slidingPlateWidth() * 0.5 + EPSILON;
            boolean insulated = candidate != null && source.insulated(candidate.wire(), candidate.contactWorld());
            outcomes.add(new SampleOutcome(headWorld, candidate, contacting, collecting, insulated));
        }

        if (sweep) lastSweep = outcomes;
        List<TransientEvent> transientEvents = collectTransientEvents(outcomes, sweep);

        SampleOutcome current = outcomes.get(outcomes.size() - 1);
        inContact = current.inContact();
        lastWireRef = current.candidate() == null ? null : current.candidate().wireRef();

        if (current.candidate() == null) {
            return ContactQueryResult.absent(transientEvents);
        }

        Candidate candidate = current.candidate();
        double targetHeight = frame.toLocal(candidate.contactWorld()).y;
        ElectricalState electricalState = current.insulated() ? ElectricalState.DEENERGIZED
                : supplyState(candidate.wire(), candidate.contactWorld(), energizedStates);
        if (electricalState == null) {
            electricalState = ElectricalState.UNAVAILABLE;
        }
        return ContactQueryResult.found(targetHeight, candidate.wireRef(), candidate.contactWorld(),
                current.collecting(), electricalState, transientEvents);
    }

    static ElectricalState supplyState(ContactWireSource.ContactWire wire, Vec3 point, EnergizedStateSource source) {
        // Steel shares the messenger physics preset. Only the installed kind identifies the cable.
        return wire.kind() == OverheadLineWireKind.STEEL_STRING
                ? ElectricalState.DEENERGIZED : source.stateAt(wire, point);
    }

    private ContactQueryResult unavailable(UnavailableReason reason) {
        inContact = false;
        lastWireRef = null;
        return ContactQueryResult.unavailable(reason, List.of());
    }

    private static boolean updateContactState(ContactState state, @Nullable Candidate candidate,
                                              Parameters parameters) {
        if (candidate == null) {
            state.inContact = false;
            state.wireRef = null;
            return false;
        }
        String ref = candidate.wireRef();
        if (state.inContact && ref.equals(state.wireRef)) {
            if (candidate.gap() > parameters.detachTolerance() + EPSILON) {
                state.inContact = false;
                state.wireRef = null;
            }
        } else if (candidate.gap() <= parameters.contactTolerance() + EPSILON) {
            state.inContact = true;
            state.wireRef = ref;
        } else {
            state.inContact = false;
            state.wireRef = null;
        }
        return state.inContact;
    }

    private record Evaluation(@Nullable Candidate candidate, @Nullable UnavailableReason unavailableReason) {
        static Evaluation ready(@Nullable Candidate candidate) {
            return new Evaluation(candidate, null);
        }

        static Evaluation unavailable(UnavailableReason reason) {
            return new Evaluation(null, reason);
        }
    }

    /**
     * Evaluates one head position. The head-center frame shares the installation orientation and
     * has the head center as origin; the returned contact point is in world coordinates and the
     * lowest candidate is independent of the head's local height.
     */
    private Evaluation evaluateAt(PantographLocalFrame baseFrame, Vec3 headWorld, Parameters parameters) {
        if (parameters.stripSpacing() == 0) return stripAt(baseFrame, headWorld, parameters);
        Vec3 offset = baseFrame.forward().scale(parameters.stripSpacing() / 2);
        var rear = stripAt(baseFrame, headWorld.subtract(offset), parameters);
        if (rear.unavailableReason() != null) return rear;
        var front = stripAt(baseFrame, headWorld.add(offset), parameters);
        if (front.unavailableReason() != null || rear.candidate() == null) return front;
        return front.candidate() != null && isBetter(front.candidate(), rear.candidate()) ? front : rear;
    }

    private Evaluation stripAt(PantographLocalFrame baseFrame, Vec3 headWorld, Parameters parameters) {
        PantographLocalFrame headFrame = baseFrame.withOrigin(headWorld);
        double halfBow = parameters.bowAngleWidth() * 0.5;

        // Candidate chunks: chunks touched by the lateral segment of the bow at this head position.
        Vec3 left = headFrame.toWorld(new Vec3(-halfBow, 0.0, 0.0));
        Vec3 right = headFrame.toWorld(new Vec3(halfBow, 0.0, 0.0));
        int minChunkX = Math.min(chunkCoord(left.x), Math.min(chunkCoord(right.x), chunkCoord(headWorld.x)));
        int maxChunkX = Math.max(chunkCoord(left.x), Math.max(chunkCoord(right.x), chunkCoord(headWorld.x)));
        int minChunkZ = Math.min(chunkCoord(left.z), Math.min(chunkCoord(right.z), chunkCoord(headWorld.z)));
        int maxChunkZ = Math.max(chunkCoord(left.z), Math.max(chunkCoord(right.z), chunkCoord(headWorld.z)));

        Map<String, ContactWireSource.ContactWire> wires = new LinkedHashMap<>();
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                ContactSpatialIndex.Lookup lookup = index.lookup(chunkX, chunkZ);
                if (!lookup.isAvailable()) {
                    return Evaluation.unavailable(lookup.unavailableReason());
                }
                for (ContactWireSource.ContactWire wire : lookup.wires()) {
                    wires.putIfAbsent(wire.wireRef(), wire);
                }
            }
        }

        Candidate best = null;
        for (ContactWireSource.ContactWire wire : wires.values()) {
            Candidate candidate = bestCrossing(wire, headFrame, halfBow);
            if (candidate == null) {
                continue;
            }
            if (best == null || isBetter(candidate, best)) {
                best = candidate;
            }
        }
        return Evaluation.ready(best);
    }

    /**
     * Finds the lowest crossing of one wire with the head's local {@code z = 0} plane inside the
     * bow-angle half-width. Returns {@code null} when the wire does not cross the bow.
     */
    private static @Nullable Candidate bestCrossing(ContactWireSource.ContactWire wire,
                                                    PantographLocalFrame headFrame, double halfBow) {
        List<Vec3> samples = wire.samples();
        if (samples.size() < 2) {
            return null;
        }
        Candidate best = null;
        Vec3 previous = headFrame.toLocal(samples.get(0));
        for (int i = 1; i < samples.size(); i++) {
            Vec3 current = headFrame.toLocal(samples.get(i));
            Candidate crossing = crossingOnSegment(wire, previous, current, headFrame, halfBow);
            if (crossing != null && (best == null || isBetter(crossing, best))) {
                best = crossing;
            }
            previous = current;
        }
        return best;
    }

    private static @Nullable Candidate crossingOnSegment(ContactWireSource.ContactWire wire, Vec3 a, Vec3 b,
                                                         PantographLocalFrame headFrame, double halfBow) {
        double az = a.z;
        double bz = b.z;
        if (Math.abs(az) <= EPSILON && Math.abs(bz) <= EPSILON) {
            // Segment lies in the bow plane: use its midpoint if it is inside the lateral extent.
            Vec3 mid = a.add(b).scale(0.5);
            return candidateFromLocal(wire, mid.x, mid.y, 0.0, headFrame, halfBow);
        }
        if ((az > 0.0 && bz > 0.0) || (az < 0.0 && bz < 0.0)) {
            return null;
        }
        double denominator = az - bz;
        if (Math.abs(denominator) <= EPSILON * EPSILON) {
            return null;
        }
        double t = az / denominator;
        if (t < -EPSILON || t > 1.0 + EPSILON) {
            return null;
        }
        t = Math.max(0.0, Math.min(1.0, t));
        double x = a.x + (b.x - a.x) * t;
        double y = a.y + (b.y - a.y) * t;
        return candidateFromLocal(wire, x, y, 0.0, headFrame, halfBow);
    }

    private static @Nullable Candidate candidateFromLocal(ContactWireSource.ContactWire wire, double x, double y,
                                                          double z, PantographLocalFrame headFrame, double halfBow) {
        double lateral = Math.abs(x);
        if (lateral > halfBow + EPSILON) {
            return null;
        }
        Vec3 contactWorld = headFrame.toWorld(new Vec3(x, y, z));
        return new Candidate(wire, lateral, y, contactWorld);
    }

    private static boolean isBetter(Candidate candidate, Candidate current) {
        if (candidate.yLocal() + EPSILON < current.yLocal()) {
            return true;
        }
        if (candidate.yLocal() > current.yLocal() + EPSILON) {
            return false;
        }
        if (candidate.lateral() + EPSILON < current.lateral()) {
            return true;
        }
        if (candidate.lateral() > current.lateral() + EPSILON) {
            return false;
        }
        return candidate.wireRef().compareTo(current.wireRef()) < 0;
    }

    /**
     * Extracts intermediate excursions. The first sample is the previous head position and the
     * last sample is the current one; only strictly intermediate samples can be transient. A
     * passed wire that is the start or current wire is not transient, and a gap run must have a
     * candidate wire on both sides.
     */
    private static List<TransientEvent> collectTransientEvents(List<SampleOutcome> outcomes, boolean sweep) {
        if (!sweep || outcomes.size() < 3) {
            return List.of();
        }
        String startRef = outcomes.get(0).candidate() == null ? null : outcomes.get(0).candidate().wireRef();
        String finalRef = outcomes.get(outcomes.size() - 1).candidate() == null
                ? null : outcomes.get(outcomes.size() - 1).candidate().wireRef();
        List<TransientEvent> events = new ArrayList<>();
        List<String> passedRefs = new ArrayList<>();

        boolean inGap = false;
        boolean enteredRunner = false;
        for (int i = 1; i < outcomes.size() - 1; i++) {
            SampleOutcome outcome = outcomes.get(i);
            if (outcome.insulated() && !outcomes.get(i - 1).insulated()) enteredRunner = true;
            if (enteredRunner && !outcomes.get(i + 1).insulated()) {
                if (outcome.collecting()) events.add(new TransientEvent(TransientEvent.Kind.INSULATOR_PASSED,
                        outcome.candidate().wireRef(), outcome.headWorld()));
                enteredRunner = false;
            }
            if (outcome.candidate() == null) {
                if (!inGap) {
                    boolean before = anyCandidate(outcomes, 0, i);
                    boolean after = anyCandidate(outcomes, i + 1, outcomes.size());
                    if (before && after) {
                        events.add(new TransientEvent(TransientEvent.Kind.GAP_CROSSED, null, outcome.headWorld()));
                        inGap = true;
                    }
                }
            } else {
                inGap = false;
                String ref = outcome.candidate().wireRef();
                if (!ref.equals(startRef) && !ref.equals(finalRef) && !passedRefs.contains(ref)) {
                    passedRefs.add(ref);
                    events.add(new TransientEvent(TransientEvent.Kind.WIRE_PASSED, ref, outcome.headWorld()));
                }
            }
        }
        return List.copyOf(events);
    }

    private static boolean anyCandidate(List<SampleOutcome> outcomes, int fromInclusive, int toExclusive) {
        for (int i = fromInclusive; i < toExclusive; i++) {
            if (outcomes.get(i).candidate() != null) {
                return true;
            }
        }
        return false;
    }

    private static int chunkCoord(double coordinate) {
        return ((int) Math.floor(coordinate)) >> 4;
    }

    private static void requireFinitePositive(double value, String name) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " must be finite and positive");
        }
    }
}
