package cn.kycraft.kuayue.overhead_line.physics;

import cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A span with kinematic end pins and tension-only elastic links. Distances are in blocks
 * (one block per metre). Call {@link #tick(Endpoints)} once per 20 Hz game tick.
 */
public final class WireSpanSimulation {
    public static final double MIN_INSTALLED_LENGTH = 1.0e-4;
    public static final double MAX_INSTALLED_LENGTH = 512.0;
    public static final int MAX_DROPPERS = 64;

    private static final double MAX_COORDINATE = 32_000_000;
    private static final double MAX_ENDPOINT_RANGE = 8192;
    private static final double MIN_STATION_GAP = 1.0e-6;
    private static final double END_DROPPER_SPACING = 4;
    private static final double MAX_DROPPER_SPACING = 10;
    private static final double NODE_SPACING = 3;

    private static final double GRAVITY = 9.81;
    private static final int SUBSTEPS = 4;
    private static final int ITERATIONS = 6;
    private static final double STEP = 1.0 / (20 * SUBSTEPS);
    private static final int INITIAL_SETTLE_TICKS = 2;
    private static final double MAX_SPEED = 100;
    private static final double MAX_PROJECTION_DISPLACEMENT = 0.75;
    private static final double TELEPORT_DISTANCE_SQUARED = 32 * 32;
    private static final double SLEEP_MOVEMENT_SQUARED = 0.001 * 0.001;
    private static final int QUIET_TICKS_TO_SLEEP = 12;

    /** Independent 3D pins for each wire, with both contact pins absent for a single wire. */
    public record Endpoints(Vec3 from, Vec3 to, Vec3 contactFrom, Vec3 contactTo) {
        public Endpoints {
            requirePosition(from);
            requirePosition(to);
            requireNearby(from, to);
            if ((contactFrom == null) != (contactTo == null)) {
                throw new IllegalArgumentException("Both contact pins are required for a railway span");
            }
            if (contactFrom != null) {
                requirePosition(contactFrom);
                requirePosition(contactTo);
                requireNearby(from, contactFrom);
                requireNearby(from, contactTo);
            }
        }

        public boolean railway() {
            return contactFrom != null;
        }
    }

    /** Immutable unstretched lengths, with droppers in ascending station order. */
    public record Installation(double primaryLength, double contactLength, List<Dropper> droppers) {
        public Installation {
            requireLength(primaryLength);
            Objects.requireNonNull(droppers, "droppers");
            if (droppers.size() > MAX_DROPPERS) {
                throw new IllegalArgumentException("Too many droppers");
            }
            droppers = List.copyOf(droppers);
            if (contactLength == 0) {
                contactLength = 0;
                if (!droppers.isEmpty()) {
                    throw new IllegalArgumentException("Droppers require a contact wire");
                }
            } else {
                requireLength(contactLength);
            }
            double previous = 0;
            for (Dropper dropper : droppers) {
                if (dropper.station - previous < MIN_STATION_GAP) {
                    throw new IllegalArgumentException("Droppers must be ordered at distinct stations");
                }
                previous = dropper.station;
            }
        }
    }

    public record Dropper(double station, double length) {
        public Dropper {
            if (!Double.isFinite(station) || station < MIN_STATION_GAP || station > 1 - MIN_STATION_GAP) {
                throw new IllegalArgumentException("Dropper station must be within the span");
            }
            requireLength(length);
        }
    }

    /** Immutable line polylines and dropper attachment pairs, all in world coordinates. */
    public record Geometry(List<Vec3> primary, List<Vec3> contact, List<Segment> droppers) {
        public Geometry {
            primary = List.copyOf(primary);
            contact = List.copyOf(contact);
            droppers = List.copyOf(droppers);
        }
    }

    /** Endpoints of one dropper, in primary-to-contact order. */
    public record Segment(Vec3 from, Vec3 to) {
        public Segment {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }

        /** Excess length available for drawing slack using the matching installed dropper. */
        public double slackLength(Dropper installed) {
            return Math.max(0, installed.length - from.distanceTo(to));
        }
    }

    private final Installation installation;
    private final OverheadLineMaterial primaryMaterial;
    private final boolean straight;
    private final Grid grid;
    private final Cable primaryCable;
    private final Cable contactCable;
    private final DistanceConstraint[] dropperLinks;

    private Endpoints endpoints;
    private boolean sleeping;
    private int quietTicks;
    private Geometry previous;
    private Geometry current;
    private double sampledPartialTick;
    private Geometry sampledGeometry;

    /** Install each main wire at its own 3D chord length and fit droppers to the contact chord. */
    public static Installation install(Endpoints endpoints, OverheadLineMaterial primary) {
        Objects.requireNonNull(endpoints, "endpoints");
        Objects.requireNonNull(primary, "primary material");
        double primaryLength = endpoints.from.distanceTo(endpoints.to);
        requireLength(primaryLength);
        if (!endpoints.railway()) return new Installation(primaryLength, 0, List.of());
        double contactLength = endpoints.contactFrom.distanceTo(endpoints.contactTo);
        requireLength(contactLength);
        List<Double> stations = dropperStations(endpoints);
        StaticCableShape messenger = primaryShape(endpoints, primary, primaryLength,
                stations.isEmpty() ? 0 : contactLength);
        List<Dropper> droppers = new ArrayList<>(stations.size());
        for (double station : stations) {
            Vec3 target = endpoints.contactFrom.lerp(endpoints.contactTo, station);
            double measured = messenger.at(station).distanceTo(target);
            droppers.add(new Dropper(station, Math.max(MIN_INSTALLED_LENGTH, measured)));
        }
        return new Installation(primaryLength, contactLength, droppers);
    }

    public WireSpanSimulation(Endpoints initial, Installation installation, OverheadLineMaterial primary,
                              boolean straight) {
        this.installation = Objects.requireNonNull(installation, "installation");
        primaryMaterial = Objects.requireNonNull(primary, "primary material");
        this.straight = straight;
        requireTopology(initial);
        endpoints = initial;
        grid = straight && !initial.railway() ? new Grid(new double[] {0, 1}, new int[0]) : Grid.of(installation);
        dropperLinks = new DistanceConstraint[straight ? 0 : installation.droppers.size()];
        if (straight) {
            primaryCable = Cable.empty();
            contactCable = Cable.empty();
            sleeping = true;
            current = straightGeometry(initial);
        } else {
            primaryCable = new Cable(grid, installation.primaryLength, primary);
            contactCable = initial.railway() ? new Cable(grid, installation.contactLength, OverheadLineMaterial.CONTACT)
                    : Cable.empty();
            for (int i = 0; i < dropperLinks.length; i++) {
                int node = grid.dropperNodes[i];
                double length = installation.droppers.get(i).length;
                dropperLinks[i] = new DistanceConstraint(primaryCable.nodes[node], contactCable.nodes[node],
                        length, OverheadLineMaterial.STEEL_WIRE);
            }
            finishParticles(primaryCable.nodes);
            finishParticles(contactCable.nodes);
            seed(initial);
            for (int i = 0; i < INITIAL_SETTLE_TICKS; i++) {
                advance(initial, initial);
            }
            stopParticles();
            current = snapshot();
        }
        previous = current;
    }

    public void tick(Endpoints endpoints) {
        requireTopology(endpoints);
        boolean moved = !endpoints.equals(this.endpoints);
        Geometry oldPrevious = previous;
        previous = current;
        if (moved || !sleeping) {
            if (straight) {
                publish(straightGeometry(endpoints));
            } else {
                if (moved) {
                    sleeping = false;
                    quietTicks = 0;
                }
                Endpoints oldPins = this.endpoints;
                if (moved && teleported(oldPins, endpoints)) {
                    // A discontinuous move changes the seed and velocities, never the installation.
                    seed(endpoints);
                    oldPins = endpoints;
                }
                advance(oldPins, endpoints);
                if (!moved) {
                    quietTicks = atRest() ? quietTicks + 1 : 0;
                    if (quietTicks >= QUIET_TICKS_TO_SLEEP) {
                        sleeping = true;
                        stopParticles();
                    }
                }
                publish(snapshot());
            }
            this.endpoints = endpoints;
        }
        if (oldPrevious != previous || previous != current) sampledGeometry = null;
    }

    public Geometry current() {
        return current;
    }

    /** Blend completed game-tick snapshots. Fractions outside [0, 1] select an endpoint. */
    public Geometry interpolate(double partialTick) {
        if (previous == current || partialTick >= 1 || Double.isNaN(partialTick)) return current;
        if (partialTick <= 0) return previous;
        if (sampledGeometry != null && sampledPartialTick == partialTick) return sampledGeometry;
        Geometry sampled = geometry(blend(previous.primary, current.primary, partialTick),
                blend(previous.contact, current.contact, partialTick));
        if (sampled.equals(previous)) sampled = previous;
        if (sampled.equals(current)) sampled = current;
        if (!sampled.equals(sampledGeometry)) sampledGeometry = sampled;
        sampledPartialTick = partialTick;
        return sampledGeometry;
    }

    public boolean isSleeping() {
        return sleeping;
    }

    private void requireTopology(Endpoints points) {
        Objects.requireNonNull(points, "endpoints");
        if (points.railway() != (installation.contactLength != 0)) {
            throw new IllegalArgumentException("Endpoint topology does not match the installation");
        }
    }

    private static void requirePosition(Vec3 point) {
        Objects.requireNonNull(point, "endpoint");
        if (!(Math.abs(point.x) <= MAX_COORDINATE && Math.abs(point.y) <= MAX_COORDINATE
                && Math.abs(point.z) <= MAX_COORDINATE)) {
            throw new IllegalArgumentException("Endpoint is outside the finite world coordinate range");
        }
    }

    private static void requireNearby(Vec3 origin, Vec3 point) {
        if (origin.distanceToSqr(point) > MAX_ENDPOINT_RANGE * MAX_ENDPOINT_RANGE) {
            throw new IllegalArgumentException("Endpoint lies outside the span's movement range");
        }
    }

    private static void requireLength(double length) {
        if (!(length >= MIN_INSTALLED_LENGTH && length <= MAX_INSTALLED_LENGTH)) {
            throw new IllegalArgumentException("Installed wire length is outside the supported range");
        }
    }

    public static List<Double> dropperStations(Endpoints endpoints) {
        double horizontal = horizontalDistance(endpoints.contactFrom, endpoints.contactTo);
        if (horizontal < MIN_INSTALLED_LENGTH) horizontal = horizontalDistance(endpoints.from, endpoints.to);
        if (horizontal < MIN_INSTALLED_LENGTH) return List.of();
        if (horizontal <= 12) return List.of(0.5);
        double start = END_DROPPER_SPACING / horizontal;
        double interior = horizontal - 2 * END_DROPPER_SPACING;
        int intervals = (int) Math.ceil(interior / MAX_DROPPER_SPACING);
        List<Double> stations = new ArrayList<>(intervals + 1);
        for (int i = 0; i <= intervals; i++) {
            stations.add(start + (interior / horizontal) * i / intervals);
        }
        return stations;
    }

    private static double horizontalDistance(Vec3 from, Vec3 to) {
        return Math.hypot(to.x - from.x, to.z - from.z);
    }

    private static StaticCableShape primaryShape(Endpoints endpoints, OverheadLineMaterial primary,
                                                 double primaryLength, double supportedContactLength) {
        double weight = GRAVITY * (primaryLength * primary.linearDensity()
                + supportedContactLength * OverheadLineMaterial.CONTACT.linearDensity());
        return StaticCableShape.find(endpoints.from, endpoints.to, primaryLength, primary.axialStiffness(), weight);
    }

    private static void finishParticles(Particle[] nodes) {
        for (Particle node : nodes) {
            node.inverseMass = node.pinned ? 0 : 1 / node.mass;
            node.dampingFactor = Math.exp(-node.dampingMass / node.mass * STEP);
        }
    }

    private void seed(Endpoints pins) {
        StaticCableShape shape = primaryShape(pins, primaryMaterial, installation.primaryLength,
                installation.droppers.isEmpty() ? 0 : installation.contactLength);
        seedWire(primaryCable.nodes, shape);
        if (pins.railway()) {
            OverheadLineMaterial material = OverheadLineMaterial.CONTACT;
            double length = installation.contactLength;
            // The installed droppers are fitted against the contact chord. Seed off-chord when a
            // restored/moved installation has substantial slack or when the wire has no droppers.
            boolean needsSagSeed = !hasDroppers() || length > pins.contactFrom.distanceTo(pins.contactTo) + 1.0e-3;
            StaticCableShape contactShape = needsSagSeed ? StaticCableShape.find(pins.contactFrom, pins.contactTo,
                    length, material.axialStiffness(), length * material.linearDensity() * GRAVITY)
                    : new StaticCableShape(pins.contactFrom, pins.contactTo, Vec3.ZERO, 0);
            seedWire(contactCable.nodes, contactShape);
        }
    }

    private boolean hasDroppers() {
        return !installation.droppers.isEmpty();
    }

    private void seedWire(Particle[] nodes, StaticCableShape shape) {
        for (int i = 0; i < nodes.length; i++) {
            nodes[i].set(shape.at(grid.stations[i]));
            nodes[i].stop();
        }
    }

    private static boolean teleported(Endpoints from, Endpoints to) {
        return from.from.distanceToSqr(to.from) > TELEPORT_DISTANCE_SQUARED
                || from.to.distanceToSqr(to.to) > TELEPORT_DISTANCE_SQUARED
                || (from.railway() && (from.contactFrom.distanceToSqr(to.contactFrom) > TELEPORT_DISTANCE_SQUARED
                || from.contactTo.distanceToSqr(to.contactTo) > TELEPORT_DISTANCE_SQUARED));
    }

    private void advance(Endpoints from, Endpoints to) {
        for (int step = 1; step <= SUBSTEPS; step++) {
            predict(primaryCable.nodes, from.from, from.to, to.from, to.to, step);
            if (from.railway()) {
                predict(contactCable.nodes, from.contactFrom, from.contactTo, to.contactFrom, to.contactTo, step);
            }
            primaryCable.reset();
            contactCable.reset();
            for (DistanceConstraint dropper : dropperLinks) dropper.lambda = 0;
            for (int iteration = 0; iteration < ITERATIONS; iteration++) {
                primaryCable.solve();
                for (DistanceConstraint dropper : dropperLinks) dropper.solve();
                contactCable.solve();
            }
            updateVelocities(primaryCable.nodes);
            updateVelocities(contactCable.nodes);
        }
    }

    private static void predict(Particle[] nodes, Vec3 oldFrom, Vec3 oldTo, Vec3 from, Vec3 to, int step) {
        double t = (double) step / SUBSTEPS;
        nodes[0].set(step == SUBSTEPS ? from : oldFrom.lerp(from, t));
        nodes[nodes.length - 1].set(step == SUBSTEPS ? to : oldTo.lerp(to, t));
        for (int i = 1; i < nodes.length - 1; i++) nodes[i].predict();
    }

    private static void updateVelocities(Particle[] nodes) {
        for (int i = 1; i < nodes.length - 1; i++) nodes[i].updateVelocity();
    }

    private boolean atRest() {
        // Judge completed tick snapshots. The alternating wire/dropper projections can
        // produce nonzero substep velocities even when the tick-to-tick shape is static.
        return barelyMoved(primaryCable.nodes, current.primary) && barelyMoved(contactCable.nodes, current.contact);
    }

    private static boolean barelyMoved(Particle[] nodes, List<Vec3> previous) {
        for (int i = 1; i < nodes.length - 1; i++) {
            Particle node = nodes[i];
            Vec3 point = previous.get(i);
            double dx = node.x - point.x;
            double dy = node.y - point.y;
            double dz = node.z - point.z;
            if (dx * dx + dy * dy + dz * dz > SLEEP_MOVEMENT_SQUARED) return false;
        }
        return true;
    }

    private void stopParticles() {
        for (Particle node : primaryCable.nodes) node.stop();
        for (Particle node : contactCable.nodes) node.stop();
    }

    private void publish(Geometry snapshot) {
        if (!current.equals(snapshot)) current = snapshot;
    }

    private Geometry straightGeometry(Endpoints pins) {
        return geometry(chord(pins.from, pins.to), pins.railway() ? chord(pins.contactFrom, pins.contactTo) : List.of());
    }

    private List<Vec3> chord(Vec3 from, Vec3 to) {
        List<Vec3> points = new ArrayList<>(grid.stations.length);
        points.add(from);
        for (int i = 1; i < grid.stations.length - 1; i++) points.add(from.lerp(to, grid.stations[i]));
        points.add(to);
        return points;
    }

    private Geometry snapshot() {
        return geometry(positions(primaryCable.nodes), positions(contactCable.nodes));
    }

    private Geometry geometry(List<Vec3> primary, List<Vec3> contact) {
        List<Segment> droppers = new ArrayList<>(grid.dropperNodes.length);
        for (int node : grid.dropperNodes) droppers.add(new Segment(primary.get(node), contact.get(node)));
        return new Geometry(primary, contact, droppers);
    }

    private static List<Vec3> positions(Particle[] nodes) {
        List<Vec3> points = new ArrayList<>(nodes.length);
        for (Particle node : nodes) points.add(new Vec3(node.x, node.y, node.z));
        return points;
    }

    private static List<Vec3> blend(List<Vec3> previous, List<Vec3> current, double t) {
        List<Vec3> points = new ArrayList<>(current.size());
        for (int i = 0; i < current.size(); i++) points.add(previous.get(i).lerp(current.get(i), t));
        return points;
    }

    /** One set of material coordinates ensures both wires have nodes at the same dropper stations. */
    private record Grid(double[] stations, int[] dropperNodes) {
        static Grid of(Installation installation) {
            int[] dropperNodes = new int[installation.droppers.size()];
            List<Double> stations = new ArrayList<>();
            stations.add(0.0);
            double from = 0;
            double longerWire = Math.max(installation.primaryLength, installation.contactLength);
            for (int i = 0; i <= dropperNodes.length; i++) {
                double to = i == dropperNodes.length ? 1 : installation.droppers.get(i).station;
                int parts = Math.max(1, (int) Math.ceil((to - from) * longerWire / NODE_SPACING));
                if (dropperNodes.length == 0) parts = Math.max(2, parts);
                for (int part = 1; part < parts; part++) stations.add(from + (to - from) * part / parts);
                stations.add(to);
                if (i < dropperNodes.length) dropperNodes[i] = stations.size() - 1;
                from = to;
            }
            return new Grid(stations.stream().mapToDouble(Double::doubleValue).toArray(), dropperNodes);
        }
    }

    /**
     * Solve each main wire as one XPBD block. Adjacent links share exactly one
     * particle, so the linearized constraint system is tridiagonal. Projecting
     * each link separately would propagate tension only a few nodes per sweep.
     */
    private static final class Cable {
        private static final int ACTIVE_SET_PASSES = 4;
        private static final Cable EMPTY = new Cable(new Grid(new double[0], new int[0]), 0, null);

        private final Particle[] nodes;
        private final DistanceConstraint[] links;
        private final double[] offDiagonal, upper, correction;
        private final boolean[] active;

        Cable(Grid grid, double length, OverheadLineMaterial material) {
            nodes = new Particle[grid.stations.length];
            int linkCount = Math.max(0, nodes.length - 1);
            links = new DistanceConstraint[linkCount];
            offDiagonal = new double[linkCount];
            upper = new double[linkCount];
            correction = new double[linkCount];
            active = new boolean[linkCount];
            for (int i = 0; i < nodes.length; i++) {
                nodes[i] = new Particle(i == 0 || i == nodes.length - 1);
                if (i > 0) {
                    double linkLength = length * (grid.stations[i] - grid.stations[i - 1]);
                    links[i - 1] = new DistanceConstraint(nodes[i - 1], nodes[i], linkLength, material);
                }
            }
        }

        static Cable empty() {
            return EMPTY;
        }

        void reset() {
            for (DistanceConstraint link : links) link.lambda = 0;
        }

        void solve() {
            if (links.length == 0) return;
            for (int i = 0; i < links.length; i++) {
                DistanceConstraint link = links[i];
                link.linearize();
                active[i] = link.distance > 0;
                if (i > 0) {
                    DistanceConstraint previous = links[i - 1];
                    offDiagonal[i] = -nodes[i].inverseMass
                            * (previous.nx * link.nx + previous.ny * link.ny + previous.nz * link.nz);
                }
            }
            for (int pass = 0; pass < ACTIVE_SET_PASSES; pass++) {
                if (!solveActiveLinks()) {
                    // Very short links may make a taut linearized system numerically singular.
                    for (DistanceConstraint link : links) link.solve();
                    return;
                }
                boolean changed = false;
                for (int i = 0; i < links.length; i++) {
                    if (active[i] && correction[i] > -links[i].lambda) {
                        active[i] = false;
                        changed = true;
                    }
                }
                if (!changed) break;
            }
            // If pruning reached its iteration cap, keep the update tension-only.
            for (int i = 0; i < links.length; i++) correction[i] = Math.min(correction[i], -links[i].lambda);
            double scale = limitProjection();
            for (int i = 0; i < links.length; i++) links[i].apply(scale * correction[i]);
        }

        private boolean solveActiveLinks() {
            for (int i = 0; i < links.length; i++) {
                DistanceConstraint link = links[i];
                if (!active[i]) {
                    upper[i] = 0;
                    correction[i] = -link.lambda;
                    continue;
                }
                double diagonal = link.diagonal();
                double rhs = -link.residual();
                if (i > 0) {
                    diagonal -= offDiagonal[i] * upper[i - 1];
                    rhs -= offDiagonal[i] * correction[i - 1];
                }
                double next = 0;
                if (i + 1 < links.length) {
                    if (active[i + 1]) next = offDiagonal[i + 1];
                    else rhs += offDiagonal[i + 1] * links[i + 1].lambda;
                }
                if (!(diagonal > 1.0e-12 * link.diagonal())) return false;
                upper[i] = next / diagonal;
                correction[i] = rhs / diagonal;
            }
            for (int i = links.length - 2; i >= 0; i--) {
                correction[i] -= upper[i] * correction[i + 1];
            }
            return true;
        }

        private double limitProjection() {
            double maxSquared = MAX_PROJECTION_DISPLACEMENT * MAX_PROJECTION_DISPLACEMENT;
            for (int i = 1; i < nodes.length - 1; i++) {
                DistanceConstraint from = links[i - 1];
                DistanceConstraint to = links[i];
                double w = nodes[i].inverseMass;
                double dx = w * (from.nx * correction[i - 1] - to.nx * correction[i]);
                double dy = w * (from.ny * correction[i - 1] - to.ny * correction[i]);
                double dz = w * (from.nz * correction[i - 1] - to.nz * correction[i]);
                maxSquared = Math.max(maxSquared, dx * dx + dy * dy + dz * dz);
            }
            return MAX_PROJECTION_DISPLACEMENT / Math.sqrt(maxSquared);
        }
    }

    private static final class Particle {
        private final boolean pinned;
        private double mass;
        private double dampingMass;
        private double inverseMass;
        private double dampingFactor;
        private double x, y, z;
        private double oldX, oldY, oldZ;
        private double vx, vy, vz;

        Particle(boolean pinned) {
            this.pinned = pinned;
        }

        void addMass(double portion, double damping) {
            mass += portion;
            dampingMass += portion * damping;
        }

        void set(Vec3 position) {
            x = position.x;
            y = position.y;
            z = position.z;
        }

        void predict() {
            oldX = x;
            oldY = y;
            oldZ = z;
            vx *= dampingFactor;
            vy = vy * dampingFactor - GRAVITY * STEP;
            vz *= dampingFactor;
            x += vx * STEP;
            y += vy * STEP;
            z += vz * STEP;
        }

        void updateVelocity() {
            vx = (x - oldX) / STEP;
            vy = (y - oldY) / STEP;
            vz = (z - oldZ) / STEP;
            double speedSquared = speedSquared();
            if (speedSquared > MAX_SPEED * MAX_SPEED) {
                double scale = MAX_SPEED / Math.sqrt(speedSquared);
                vx *= scale;
                vy *= scale;
                vz *= scale;
            }
        }

        double speedSquared() {
            return vx * vx + vy * vy + vz * vz;
        }

        void stop() {
            vx = vy = vz = 0;
        }
    }

    private static final class DistanceConstraint {
        private final Particle from;
        private final Particle to;
        private final double length;
        private final double complianceOverStepSquared;
        private double lambda;
        private double distance;
        private double nx, ny, nz;

        DistanceConstraint(Particle from, Particle to, double length, OverheadLineMaterial material) {
            this.from = from;
            this.to = to;
            this.length = length;
            complianceOverStepSquared = length / (material.axialStiffness() * STEP * STEP);
            double halfMass = 0.5 * length * material.linearDensity();
            from.addMass(halfMass, material.damping());
            to.addMass(halfMass, material.damping());
        }

        void linearize() {
            double dx = to.x - from.x;
            double dy = to.y - from.y;
            double dz = to.z - from.z;
            double squared = dx * dx + dy * dy + dz * dz;
            if (squared < 1.0e-24) {
                distance = nx = ny = nz = 0;
                return;
            }
            distance = Math.sqrt(squared);
            nx = dx / distance;
            ny = dy / distance;
            nz = dz / distance;
        }

        double diagonal() {
            return from.inverseMass + to.inverseMass + complianceOverStepSquared;
        }

        double residual() {
            return distance - length + complianceOverStepSquared * lambda;
        }

        void solve() {
            linearize();
            if (distance == 0) {
                lambda = 0;
                return;
            }
            // The multiplier may pull, or release a previous pull in this substep.
            double limit = MAX_PROJECTION_DISPLACEMENT / Math.max(from.inverseMass, to.inverseMass);
            double correction = Math.min(-lambda, -residual() / diagonal());
            apply(Math.clamp(correction, -limit, limit));
        }

        void apply(double correction) {
            lambda += correction;
            if (!from.pinned) {
                double scale = correction * from.inverseMass;
                from.x -= nx * scale;
                from.y -= ny * scale;
                from.z -= nz * scale;
            }
            if (!to.pinned) {
                double scale = correction * to.inverseMass;
                to.x += nx * scale;
                to.y += ny * scale;
                to.z += nz * scale;
            }
        }
    }
}
