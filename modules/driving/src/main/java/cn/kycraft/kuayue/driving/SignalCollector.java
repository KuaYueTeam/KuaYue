package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.interlocking.signal.circuit.TrainSignalCollector;
import cn.kycraft.lattice.create.compat.drive.ReferenceRailContact;
import cn.kycraft.lattice.create.content.train.security.JointTransition;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;
import cn.kycraft.lattice.create.content.train.security.TrainSignalMessage;
import cn.kycraft.lattice.create.content.train.security.TrainSignalProvider;

import com.simibubi.create.content.trains.entity.Train;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Acquisition boundary for Create and native Loconautics/Simurail motion.
 */
public final class SignalCollector implements TrainSignalProvider {
    private final UUID id;
    private final MonitorEquipmentBlock.Kind kind;
    private Input input = Input.unavailable();
    private OptionalInt locomotiveSignal = OptionalInt.empty();
    private Optional<Boolean> insulatedJoint = Optional.empty();
    private final List<TrainSignalMessage> transitions = new ArrayList<>();
    private long transitionSequence;
    private cn.kycraft.lattice.create.content.train.drive.TrainGradeModel publishedModel;
    private TrainInputEvents.Speed motion;

    public SignalCollector(UUID id, MonitorEquipmentBlock.Kind kind) {
        this.id = Objects.requireNonNull(id);
        this.kind = Objects.requireNonNull(kind);
        if (!speedSupported()) throw new IllegalArgumentException("Not a speed collector");
    }

    public UUID id() {
        return id;
    }

    public MonitorEquipmentBlock.Kind kind() {
        return kind;
    }

    public boolean speedSupported() {
        return kind != MonitorEquipmentBlock.Kind.HOST && kind != MonitorEquipmentBlock.Kind.GPS;
    }

    // A native shadow has no trustworthy Create train.speed, even when its position is stationary.
    static MonitorEquipmentBlock.Kind carrier(Train train) {
        if (cn.kycraft.lattice.create.compat.drive.NativeTdsCarrier.owns(train))
            return MonitorEquipmentBlock.Kind.SIMURAIL;
        if (cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter.isLoconauticsShadow(train))
            return MonitorEquipmentBlock.Kind.LOCONAUTICS;
        return MonitorEquipmentBlock.Kind.CREATE;
    }

    boolean supports(MonitorEquipmentBlock.Kind carrier) {
        return kind == carrier || carrier == MonitorEquipmentBlock.Kind.CREATE
                && kind == MonitorEquipmentBlock.Kind.LATTICE;
    }

    public String label() {
        return switch (kind) {
            case CREATE -> "Create采集箱";
            case LATTICE -> "Lattice采集箱";
            case LOCONAUTICS -> "Loconautics采集箱";
            case SIMURAIL -> "Simurail采集箱";
            case HOST, GPS -> throw new IllegalStateException("Not a speed collector");
        };
    }

    /** Explicit equipment-level contract only; no occupancy-to-lamp or joint inference. */
    public void setIndication(OptionalInt locomotiveSignal, Optional<Boolean> insulatedJoint) {
        this.locomotiveSignal = Objects.requireNonNull(locomotiveSignal);
        Objects.requireNonNull(insulatedJoint);
        if (this.insulatedJoint.isPresent()
                && insulatedJoint.isPresent()
                && !this.insulatedJoint.equals(insulatedJoint))
            transitions.add(
                    new JointTransition(
                            ++transitionSequence, this.insulatedJoint.get(), insulatedJoint.get()));
        this.insulatedJoint = Objects.requireNonNull(insulatedJoint);
    }

    /**
     * The already-approved Create train.speed input, preserving the existing display conversion.
     */
    public void updateExistingSpeed(double trainSpeed) {
        double speedKph = trainSpeed * 72;
        var speed =
                (kind == MonitorEquipmentBlock.Kind.CREATE
                                        || kind == MonitorEquipmentBlock.Kind.LATTICE)
                                && Double.isFinite(speedKph)
                        ? OptionalDouble.of(speedKph)
                        : OptionalDouble.empty();
        input =
                new Input(
                        speed,
                        OptionalDouble.empty(),
                        Optional.empty(),
                        locomotiveSignal,
                        insulatedJoint);
    }

    private cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem.DeviceConnection
            connection;

    public void connect(
            cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem security,
            cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location) {
        if (connection != null
                && connection.active()
                && connection.location().sameRouting(location)) return;
        if (connection != null) connection.close();
        connection =
                security.register(
                        location,
                        id,
                        new cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem.Capability(
                                label(), this));
        // TDS needs an incumbent to start its voting group. Every connected board
        // in the group contributes, including replacements for a missing incumbent.
        // Re-register the incumbent too, so a reloaded carriage uses the live board's group.
        if (security.providers(location).stream().noneMatch(p -> p.selected() && !p.id().equals(id)))
            security.selectProvider(location, id);
        resetTransientInput();
    }

    private String motionBackend() {
        // Both boards measure the same Create motion frame. Traction mode only changes the grade model.
        return kind == MonitorEquipmentBlock.Kind.LATTICE ? "CREATE" : kind.name();
    }

    public void publish(Train train, long tick) {
        if (connection == null || !connection.active()) return;
        if (!supports(carrier(train))) {
            offline();
            return;
        }
        var manager = cn.kycraft.lattice.create.content.train.device.TrainDeviceManager.getManager(train);
        var circuit = manager.carriage(connection.location()).circuit();
        var actual =
                cn.kycraft.lattice.create.compat.drive.ActualTrainSpeed.input(
                        train,
                        connection.location(),
                        motionBackend(),
                        circuit.selectedCab(connection.location()),
                        circuit.cabPlacements(connection.location()));
        // CreateDriveAdapter uses this same resolved execution to decide whether the fixed
        // Lattice integrator replaces Create physics. A collector label is not the drive mode.
        var execution = manager.circuit().resolution();
        var model =
                gradeModel(
                        execution.controlled()
                                && execution.mode()
                                        == cn.kycraft.lattice.create.content.train.circuit
                                                .TrainCircuitSystem.TractionMode.LATTICE);
        if (!model.equals(publishedModel)) {
            connection.emit(
                    TrainInputEvents.MODEL,
                    new TrainInputEvents.Model(model),
                    tick);
            publishedModel = model;
        }
        motion = actual.orElse(null);
        if (actual.isPresent()) {
            connection.emit(
                    TrainInputEvents.SPEED,
                    actual.get(),
                    tick);
            if (motion.frame() != null)
                connection.emit(
                        TrainInputEvents.TRACK_CODES,
                        new TrainInputEvents.TrackCodes(
                                motion.frame(), codes(train, true), codes(train, false)),
                        tick);
            input =
                    new Input(
                            OptionalDouble.of(Math.abs(actual.get().metersPerSecond()) * 3.6),
                            OptionalDouble.empty(),
                            Optional.empty(),
                            OptionalInt.empty(),
                            insulatedJoint,
                            tick,
                            List.of());
        } else input = Input.unavailable();
        if (insulatedJoint.isPresent())
            connection.emit(
                    TrainInputEvents.JOINT_LEVEL,
                    new TrainInputEvents.JointLevel(
                            insulatedJoint.get()),
                    tick);
        transitions.clear();
    }

    private Map<String, String> codes(Train train, boolean forward) {
        return ReferenceRailContact.find(train, connection.location(), motionBackend(), motion.frame(), forward)
                .map(contact -> TrainSignalCollector.codesAt(contact.graph(), contact.point()))
                .orElseGet(Map::of);
    }

    cn.kycraft.lattice.create.content.train.drive.TrainGradeModel gradeModel(boolean latticeExecution) {
        var backend = kind;
        if (kind == MonitorEquipmentBlock.Kind.CREATE || kind == MonitorEquipmentBlock.Kind.LATTICE)
            backend =
                    latticeExecution
                            ? MonitorEquipmentBlock.Kind.LATTICE
                            : MonitorEquipmentBlock.Kind.CREATE;
        // External integrations retain their own physics under TCS handle control.
        return LkjConfig.gradeModel(backend);
    }

    /** Both physical end references remain distinguishable for independently positioned hosts. */
    public void referenceBogiePassed(
            UUID eventId, cn.kycraft.lattice.create.content.train.device.AxleReference axle) {
        if (connection != null && connection.active() && motion != null && motion.frame() != null)
            connection.emit(
                    TrainInputEvents.JOINT,
                    new TrainInputEvents.JointPassage(
                            eventId,
                            axle.direction(),
                            motion.frame(),
                            axle.forwardReference(),
                            axle.reverseReference()),
                    axle.tick());
    }

    public boolean inputAvailable() {
        return input.speedKph().isPresent();
    }

    public void close() {
        if (connection != null) connection.close();
        connection = null;
        offline();
    }

    public void offline() {
        motion = null;
        input = Input.unavailable();
        locomotiveSignal = OptionalInt.empty();
        insulatedJoint = Optional.empty();
        transitions.clear();
    }

    /** Reconnecting starts with its current valid level, never queued historical edges. */
    @Override
    public void resetTransientInput() {
        publishedModel = null;
        transitions.clear();
    }

    @Override
    public String redundancyGroup() {
        return "kuayue:lkj";
    }

    @Override
    public Input sample() {
        var result =
                new Input(
                        input.speedKph(),
                        input.distanceMeters(),
                        input.runningMode(),
                        locomotiveSignal,
                        insulatedJoint,
                        Long.MIN_VALUE,
                        transitions);
        transitions.clear();
        return result;
    }
}
