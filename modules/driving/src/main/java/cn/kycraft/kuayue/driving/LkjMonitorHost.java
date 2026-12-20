package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.storage.WorkFiles;
import cn.kycraft.kuayue.driving.card.DutyCard;

import cn.kycraft.kuayue.driving.data.*;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;
import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;
import cn.kycraft.lattice.create.content.train.security.*;

import net.minecraft.nbt.*;

import java.util.*;

/** Physical host; every update and request is independent of any open menu. */
public final class LkjMonitorHost implements TrainMonitoringCore, AutoCloseable {
    public enum Status {
        OFFLINE,
        INPUT_UNAVAILABLE,
        CURVE_UNAVAILABLE,
        MONITORING,
        BRAKING,
        FAULT
    }

    public static final double STOP_THRESHOLD = 1e-6;
    public static final TrainCircuitSystem.MonitorOutput CLEAR =
            TrainCircuitSystem.MonitorOutput.clear();
    public static final TrainCircuitSystem.MonitorOutput FAULT =
            new TrainCircuitSystem.MonitorOutput(true, 1, true);

    static final class Memory {
        final LkjState state;
        LkjSettings.Confirmation confirmation = LkjSettings.Confirmation.NONE;
        WorkFiles files = new WorkFiles();
        LkjRuntime runtime;
        LkjNotices notices = new LkjNotices(null);
        boolean everArmed, shunting, filesValid;
        boolean persistenceDirty = true, startupPending = true;
        long startupSequence;
        UUID authorizedDisplayId;
        TrainInputEvents.CabReference reference;
        final Set<UUID> displays = new HashSet<>();

        Memory(LkjState state) {
            this.state = state;
        }
    }

    private final UUID id;
    private final Memory memory;
    private final LkjState state;
    private TrainCircuitSystem.MonitorConnection connection;
    private TrainSecuritySystem security;
    private TrainCircuitSystem circuit;
    private boolean signalInputUnavailable;
    private TrainSecuritySystem.DeviceConnection bus;
    private TrainDeviceLocation location;
    private TrainSignalProvider.Input input = TrainSignalProvider.Input.unavailable();
    private TrainCircuitSystem.MonitorOutput output = CLEAR;
    private Status status = Status.OFFLINE;
    private long cycles, lastTick = Long.MIN_VALUE, speedTick = Long.MIN_VALUE;
    private double signedSpeed = Double.NaN;
    private TrainInputEvents.Speed motion;
    private String inputError = "";
    private Map<UUID, String> deviceErrors = Map.of();
    private final Map<UUID, TrainDeviceLocation> displayLocations = new HashMap<>();
    // The tutorial command only prefills the display. Confirmation still uses its selected row.
    void selectSettingsDirectionForTesting(LkjData.LineDirection direction) {
        var preview = new LkjSettings(state.settings);
        preview.direction(direction);
        publishInitialization(preview);
    }

    private boolean sourceValid;
    private TrainGradeModel gradeModel = TrainGradeModel.unsupported();
    private final List<CarriageEventBus.Message<TrainInputEvents.JointPassage>> joints =
            new ArrayList<>();
    private final List<CarriageEventBus.Message<LkjHostEvents.Request>> pendingRequests =
            new ArrayList<>();
    private final Set<UUID> requests = new LinkedHashSet<>();

    public LkjMonitorHost(UUID id) {
        this(id, new CompoundTag());
    }

    public LkjMonitorHost(UUID id, CompoundTag tag) {
        this(id, readMemory(tag));
    }

    LkjMonitorHost(UUID id, Memory memory) {
        this.id = Objects.requireNonNull(id);
        this.memory = Objects.requireNonNull(memory);
        state = memory.state;
        if (memory.runtime != null
                && state.settings.invalidField().isEmpty()) configureGameVehicle();
    }

    Memory memory() {
        return memory;
    }

    public UUID id() {
        return id;
    }

    public LkjState state() {
        return state;
    }

    public Status status() {
        return status;
    }

    public TrainSignalProvider.Input input() {
        return input;
    }

    public TrainCircuitSystem.MonitorOutput output() {
        return output;
    }

    public long cycles() {
        return cycles;
    }

    public boolean online() {
        return connection != null;
    }

    public UUID authorizedDisplayId() {
        return memory.authorizedDisplayId;
    }

    public boolean shunting() {
        return memory.shunting;
    }

    public boolean filesValid() {
        return memory.filesValid;
    }

    public WorkFiles files() {
        return memory.files;
    }

    public WorkFiles fileArea() {
        return memory.files;
    }

    public void filesChanged() {
        memory.persistenceDirty = true;
    }

    public boolean consumePersistenceDirty() {
        boolean dirty = memory.persistenceDirty;
        memory.persistenceDirty = false;
        return dirty;
    }

    public LkjRuntime.Result reload(UUID display) {
        return restart(display);
    }

    public LkjRuntime runtime() {
        return memory.runtime;
    }

    public LkjRuntime.Snapshot runtimeSnapshot() {
        return memory.runtime == null ? null : memory.runtime.snapshot();
    }

    public LkjCurveInput curveInput() {
        return state.lkjCurve.snapshot(online());
    }

    public String displayStatus() {
        if (!inputError.isEmpty()) return inputError;
        return switch (status) {
            case OFFLINE -> "主机离线";
            case INPUT_UNAVAILABLE -> "采集输入不可用";
            case CURVE_UNAVAILABLE -> "参数或位置未初始化";
            case MONITORING -> "监控运行";
            case BRAKING -> "曲线超限 · 常用制动";
            case FAULT -> "监控故障 · 紧急保持";
        };
    }

    public void connect(
            TrainCircuitSystem circuit,
            TrainSecuritySystem security,
            TrainDeviceLocation location) {
        if (this.location != null
                && this.location.sameRouting(location)
                && bus != null
                && bus.active()
                && connection != null) return;
        detach();
        this.location = location;
        this.security = security;
        this.circuit = circuit;
        connection = circuit.registerMonitor(location, id, "LKJ监控主机");
        bus = security.register(location, id, TrainSecuritySystem.Capability.endpoint("LKJ监控主机"));
        bus.subscribe(TrainInputEvents.MODEL, m -> {
            gradeModel = m.payload().gradeModel();
            state.lkjCurve.selectGradeModel(gradeModel);
        });
        bus.subscribe(
                TrainInputEvents.SPEED,
                m -> {
                    motion = m.payload();
                    var errors=new HashMap<>(motion.deviceErrors());
                    if(circuit!=null)displayLocations.forEach((display,at)->{
                        for(var cab:circuit.cabPlacements(at))if(cab.location().equals(at) && motion.deviceErrors().containsKey(cab.id()))errors.put(display,motion.deviceErrors().get(cab.id()));
                    });
                    deviceErrors = Map.copyOf(errors);
                    signedSpeed = motion.metersPerSecond();
                    speedTick = m.occurredTick();
                    sourceValid = true;
                });
        bus.subscribe(
                TrainInputEvents.VALIDITY,
                m -> {
                    if (!m.payload().valid()) {
                        sourceValid = false;
                        gradeModel = TrainGradeModel.unsupported();
                        state.lkjCurve.selectGradeModel(gradeModel);
                        speedTick = Long.MIN_VALUE;
                        joints.clear();
                        // Retained pre-attachment invalidity can be followed by this phase's
                        // valid sample. tick() decides failure after the complete input phase;
                        // source invalidation still clears pending pulses immediately.
                    }
                });
        bus.subscribe(TrainInputEvents.JOINT, joints::add);
        bus.subscribe(
                TrainInputEvents.SIGNAL_TEST,
                m -> {
                    if (memory.runtime != null) {
                        var result =
                                memory.runtime.signal(
                                        m.payload().signalId(),
                                        m.payload().red(),
                                        m.payload().valid());
                        if (!m.payload().valid() && memory.everArmed) signalInputUnavailable = true;
                        else if (m.payload().valid()) signalInputUnavailable = false;
                    }
                });
        bus.subscribe(
                LkjHostEvents.REQUEST,
                m -> {
                    if (m.payload().hostId().equals(id)) pendingRequests.add(m);
                });
        if (memory.startupPending) {
            memory.startupSequence++;
            bus.emit(
                    LkjHostEvents.STARTUP,
                    new LkjHostEvents.Startup(id, memory.filesValid),
                    lastTick);
            memory.startupPending = false;
        }
        updateNotices();
        publishInitialization();
        publish();
    }

    /** Existing isolated calculation tests can still attach a monitor without a running bus. */
    public void connect(TrainCircuitSystem circuit) {
        if (connection == null) connection = circuit.registerMonitor(id, "LKJ监控主机");
    }

    public TrainSecuritySystem.DeviceConnection openDisplay(
            TrainDeviceLocation displayLocation, UUID displayId) {
        if (location == null || !location.carriageId().equals(displayLocation.carriageId()))
            throw new IllegalArgumentException("屏显与主机不在同一车厢");
        bindDisplay(displayId);
        displayLocations.put(displayId,displayLocation);
        return security.register(
                displayLocation, displayId, TrainSecuritySystem.Capability.endpoint("LKJ屏显"));
    }

    public void bindDisplay(UUID display) {
        memory.displays.add(Objects.requireNonNull(display));
    }

    public void unbindDisplay(UUID display) {
        memory.displays.remove(display);
        displayLocations.remove(display);
        if (display != null && display.equals(memory.authorizedDisplayId))
            memory.authorizedDisplayId = null;
        memory.persistenceDirty = true;
    }

    public boolean hasAuthority(UUID display) {
        return memory.displays.contains(display)
                && (memory.authorizedDisplayId == null
                        || memory.authorizedDisplayId.equals(display));
    }

    public boolean stoppedForMaintenance() {
        return validSpeed() ? Math.abs(signedSpeed) <= STOP_THRESHOLD : !memory.everArmed;
    }

    public String deviceError(UUID display) {
        var direct=deviceErrors.get(display);
        if(direct!=null)return direct;
        var placement=displayLocations.get(display);
        if(placement!=null && circuit!=null)
            for(var cab:circuit.cabPlacements(placement))
                if(cab.location().equals(placement))return deviceErrors.getOrDefault(cab.id(),"");
        return "";
    }

    private LkjRuntime.Result permission(UUID display) {
        String error = deviceError(display);
        if (!error.isEmpty()) return LkjRuntime.Result.no(error);
        return hasAuthority(display) ? LkjRuntime.Result.yes() : LkjRuntime.Result.no("屏显未绑定或无操作权");
    }

    public LkjRuntime.Result applySettings(UUID display, LkjSettings settings) {
        return applySettings(display, settings, null);
    }

    private void updateNotices() {
        if (memory.runtime != null && memory.notices.card() != null)
            memory.runtime.notices(
                    memory.notices,
                    state.settings.get(LkjSettings.Field.CATEGORY).equals("1"),
                    java.time.LocalDateTime.now(LkjNotices.ZONE));
    }

    LkjRuntime.Result applySettings(UUID display, LkjSettings settings, DutyCard duty) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        if (settings.invalidField().isPresent()) return LkjRuntime.Result.no("参数未填写完整");
        if (memory.runtime == null) return LkjRuntime.Result.no("未装载有效线路信息！");
        var direction = settings.direction();
        if (duty != null && !stoppedForMaintenance()) return LkjRuntime.Result.no("停车后方可读卡");
        // The confirmed fields choose a route in the onboard data. Do not try to
        // match the issuing computer's project or override the driver's choices.
        boolean routeOrStationChanged =
                direction != state.settings.direction()
                        || !settings.get(LkjSettings.Field.SECTION)
                                .equals(state.settings.get(LkjSettings.Field.SECTION))
                        || !settings.get(LkjSettings.Field.STATION)
                                .equals(state.settings.get(LkjSettings.Field.STATION));
        if (routeOrStationChanged && !stoppedForMaintenance())
            return LkjRuntime.Result.no("运行中禁止修改交路或站名");
        var configured =
                memory.runtime.configure(
                        Integer.parseInt(settings.get(LkjSettings.Field.SECTION)),
                        Integer.parseInt(settings.get(LkjSettings.Field.STATION)),
                        settings.trainLengthMeters(),
                        direction);
        memory.runtime.windows(
                LkjConfig.automaticWindowMeters(), LkjConfig.manualWindowMeters());
        if (!configured.accepted()) return configured;
        memory.confirmation =
                memory.runtime.positioned()
                        ? LkjSettings.Confirmation.NONE
                        : settings.compareWith(state.settings, memory.runtime.departureStationName());
        state.settings = new LkjSettings(settings);
        if (duty != null && !duty.id().equals(memory.notices.view().issue())) {
            memory.notices = new LkjNotices(duty);
            unlockedUntil = 0;
        }
        updateNotices();
        if (!memory.runtime.positioned() && validSpeed() && Math.abs(signedSpeed) <= STOP_THRESHOLD) {
            memory.everArmed = false;
            output = CLEAR;
        }
        memory.persistenceDirty = true;
        configureGameVehicle();
        publishInitialization();
        return LkjRuntime.Result.yes();
    }

    /**
     * Explicit project starter model: one 40t car and 120kN brake rating, same as Lattice's game
     * vehicle.
     */
    private void configureGameVehicle() {
        double maximum =
                state.settings.get(LkjSettings.Field.CATEGORY).equals("1")
                        ? 80
                        : 160
                                - 20
                                        * Integer.parseInt(
                                                state.settings.get(LkjSettings.Field.SPEED_CLASS));
        var brake =
                new LkjVehicleData.Braking(
                        new LkjVehicleData.DirectBrake(
                                List.of(
                                        new LkjVehicleData.Band(
                                                0, new LkjVehicleData.Polynomial(3, 0, 0)))),
                        c -> 1,
                        new LkjVehicleData.PolynomialResponse(
                                new LkjVehicleData.Polynomial(0, 0, 0),
                                LkjVehicleData.SpeedReference.START),
                        LkjVehicleData.SpeedReference.START);
        state.lkjCurve.vehicleData =
                new LkjVehicleData(
                        "kuayue:game_basic",
                        maximum,
                        brake,
                        brake,
                        new LkjVehicleData.Polynomial(0, 0, 0),
                        LkjVehicleData.SpeedReference.START,
                        c -> 0);
        state.lkjCurve.selectGradeModel(gradeModel);
    }

    public LkjRuntime.Result start(UUID display) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        if (!inputError.isEmpty()) return LkjRuntime.Result.no(inputError);
        if (memory.runtime == null || !validSpeed()) return LkjRuntime.Result.no("线路或速度输入不可用");
        if (!gradeModel.supported()) return LkjRuntime.Result.no("采集器动力坡道模型不可用");
        if (motion == null || motion.cab() == null)
            return LkjRuntime.Result.no("主控驾驶台方向不可用");
        var reference = motion.cab();
        if (location == null || !reference.leadingCarriageId().equals(location.carriageId()))
            return LkjRuntime.Result.no("设备须与列头参考转向架位于同一车厢");
        double positionedSpeed = reference.speed(motion);
        var result = memory.runtime.start(lastTick, positionedSpeed);
        if (result.accepted()) {
            memory.reference = reference;
            signedSpeed = positionedSpeed;
            memory.persistenceDirty = true;
            memory.authorizedDisplayId = display;
            memory.shunting = false;
            clearConfirmation();
            refreshCurve();
        }
        return result;
    }

    public LkjRuntime.Result enterShunting(UUID display) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        if (!validSpeed() || Math.abs(signedSpeed) > STOP_THRESHOLD) return LkjRuntime.Result.no("停车后方可进入调车");
        memory.authorizedDisplayId = null;
        memory.shunting = true;
        clearConfirmation();
        memory.everArmed = false;
        output = CLEAR;
        if (memory.runtime != null) memory.runtime.missingInput();
        state.lkjCurve.updateRoute(null, null);
        return LkjRuntime.Result.yes();
    }

    public LkjRuntime.Result exitShunting(UUID display) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        if (!memory.shunting) return LkjRuntime.Result.no("当前不在调车状态");
        if (!validSpeed() || Math.abs(signedSpeed) > STOP_THRESHOLD)
            return LkjRuntime.Result.no("停车且速度有效后方可退出调车");
        memory.authorizedDisplayId = null;
        memory.shunting = false;
        memory.everArmed = false;
        output = CLEAR;
        if (memory.runtime != null) memory.runtime.missingInput();
        return LkjRuntime.Result.yes();
    }

    public LkjRuntime.Result requestCorrection(UUID display, int direction) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        if (memory.runtime == null || !validSpeed()) return LkjRuntime.Result.no("输入不可用");
        var result = memory.runtime.manual(lastTick, direction);
        publishCorrection(result, lastTick);
        return result;
    }

    public LkjRuntime.Result selectRoute(UUID display, Map<UUID, Integer> choices) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        return memory.runtime == null
                ? LkjRuntime.Result.no("线路不可用")
                : memory.runtime.choose(choices);
    }

    public LkjRuntime.Result restart(UUID display) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        if (!validSpeed() || Math.abs(signedSpeed) > STOP_THRESHOLD)
            return LkjRuntime.Result.no("停车且速度有效后重启");
        memory.startupSequence++;
        memory.confirmation = LkjSettings.Confirmation.NONE;
        var result = LkjDataCodec.load(memory.files);
        memory.filesValid = result.valid();
        memory.runtime = result.valid() ? new LkjRuntime(result.data()) : null;
        if (result.valid()) {
            updateNotices();
            memory.everArmed = false;
            output = CLEAR;
        }
        state.lkjCurve.updateRoute(null, null);
        if (bus != null)
            bus.emit(
                    LkjHostEvents.STARTUP, new LkjHostEvents.Startup(id, result.valid()), lastTick);
        publishInitialization();
        return LkjRuntime.Result.yes();
    }

    private void handle(CarriageEventBus.Message<LkjHostEvents.Request> message) {
        var request = message.payload();
        if (!requests.add(request.requestId())) return;
        while (requests.size() > 2048) requests.remove(requests.iterator().next());
        UUID display = message.sourceId();
        LkjRuntime.Result result;
        memory.persistenceDirty = true;
        try {
            var allowed = permission(display);
            result =
                    !allowed.accepted()
                            ? allowed
                            : switch (request.action()) {
                                case SETTINGS -> {
                                    var settings = new LkjSettings();
                                    if (request.settings().size()
                                            != LkjSettings.Field.values().length)
                                        yield LkjRuntime.Result.no("参数字段不完整");
                                    boolean valid = true;
                                    for (var field : LkjSettings.Field.values())
                                        valid &=
                                                settings.set(
                                                        field,
                                                        request.settings().get(field.ordinal()));
                                    yield valid
                                            ? applySettings(display, settings, request.duty())
                                            : LkjRuntime.Result.no("参数无效");
                                }
                                case RELEASE_NOTICE -> {
                                    if (request.release() == null
                                            || !validSpeed()
                                            || request.release().shortcut()
                                                    == stoppedForMaintenance())
                                        yield LkjRuntime.Result.no("运行状态已改变，请重新选择");
                                    var released = memory.notices.release(request.release());
                                    if (released.accepted()) {
                                        unlockedUntil = lastTick + 80;
                                        updateNotices();
                                    }
                                    yield released;
                                }
                                case START -> start(display);
                                case ENTER_SHUNTING -> enterShunting(display);
                                case EXIT_SHUNTING -> exitShunting(display);
                                case CORRECT -> requestCorrection(display, request.value());
                                case ROUTE_SELECTION ->
                                        selectRoute(display, request.routeChoices());
                                case RESTART -> restart(display);
                            };
        } catch (RuntimeException invalid) {
            result = LkjRuntime.Result.no("操作参数无效");
        }
        bus.emit(
                LkjHostEvents.RESULT,
                new LkjHostEvents.Result(
                        request.requestId(), id, display, result.accepted(), result.reason()),
                lastTick);
        publish();
    }

    private boolean validSpeed() {
        return sourceValid && speedTick == lastTick && Double.isFinite(signedSpeed) && inputError.isEmpty();
    }

    public void tick(long tick) {
        if (lastTick == tick) return;
        lastTick = tick;
        cycles++;
        if (!online()) {
            status = Status.OFFLINE;
            return;
        }
        inputError = "";
        if (memory.runtime != null) memory.runtime.windows(
                LkjConfig.automaticWindowMeters(), LkjConfig.manualWindowMeters());
        if (motion != null && speedTick == tick && memory.reference != null) {
            if (memory.reference.frame().equals(motion.frame())) signedSpeed = memory.reference.speed(motion);
            else {
                if (inputError.isEmpty()) inputError = "车辆参考已变化，请重新开车定位";
                memory.reference = null;
                memory.persistenceDirty = true;
            }
        }
        if (memory.runtime != null && (!inputError.isEmpty()
                || (memory.runtime.positioned() && memory.reference == null)))
            memory.runtime.missingInput();
        input =
                new TrainSignalProvider.Input(
                        validSpeed()
                                ? OptionalDouble.of(Math.abs(signedSpeed) * 3.6)
                                : OptionalDouble.empty(),
                        OptionalDouble.empty(),
                        Optional.empty(),
                        OptionalInt.empty(),
                        Optional.empty(),
                        tick,
                        List.of());
        if (validSpeed() && memory.runtime != null) memory.runtime.speed(tick, signedSpeed);
        updateNotices();
        boolean pathMayChange = !pendingRequests.isEmpty() || !joints.isEmpty();
        for (var request : List.copyOf(pendingRequests)) handle(request);
        pendingRequests.clear();
        if (!validSpeed()) {
            if (memory.everArmed && memory.runtime != null) memory.runtime.missingInput();
            unavailable(inputError.isEmpty() ? Status.INPUT_UNAVAILABLE : Status.FAULT);
        } else if (memory.shunting) {
            state.lkjCurve.updateRoute(null, null);
            evaluateShunting();
        } else if (!gradeModel.supported() || memory.runtime == null || !memory.runtime.positioned()) {
            unavailable(Status.CURVE_UNAVAILABLE);
        } else {
            for (var joint : List.copyOf(joints)) {
                if (memory.reference == null || !memory.reference.accepts(joint.payload())) continue;
                publishCorrection(
                        memory.runtime.joint(
                                joint.payload().eventId(),
                                joint.occurredTick(),
                                memory.reference.passageDirection(joint.payload())),
                        joint.occurredTick());
            }
            try {
                if (pathMayChange) updateNotices();
                refreshCurve();
                evaluate();
            } catch (RuntimeException invalid) {
                unavailable(Status.FAULT);
            }
        }
        if (signalInputUnavailable) unavailable(Status.FAULT);
        joints.clear();
        if (circuit != null && location != null)
            circuit.observeSpeed(location, validSpeed() ? signedSpeed / 20 : Double.NaN);
        connection.drive(output);
        publish();
    }

    private void refreshCurve() {
        if (memory.runtime == null || !memory.runtime.positioned()) {
            state.lkjCurve.updateRoute(null, null);
            return;
        }
        var settings = state.settings;
        var context =
                new LkjCurve.Context(
                        Integer.parseInt(settings.get(LkjSettings.Field.CARS)),
                        Double.parseDouble(settings.get(LkjSettings.Field.WEIGHT)),
                        1,
                        0,
                        true,
                        0);
        state.lkjCurve.updateRoute(
                new LkjCurve.Route(
                        memory.runtime.position(),
                        memory.runtime.occupiedLimit(),
                        memory.runtime.targets(),
                        LkjVehicleData.BrakeMode.SERVICE,
                        context,
                        1,
                        null),
                memory.runtime.grades());
    }

    private void evaluateShunting() {
        double speedKph = Math.abs(input.speedKph().orElse(Double.NaN));
        if (!Double.isFinite(speedKph)) {
            unavailable(Status.INPUT_UNAVAILABLE);
            return;
        }
        double limit = LkjConfig.shuntingSpeedLimitKph();
        boolean emergency = speedKph > limit + 5.0;
        boolean over = speedKph > limit;
        output =
                emergency
                        ? FAULT
                        : over ? new TrainCircuitSystem.MonitorOutput(true, 1, false) : CLEAR;
        memory.everArmed = true;
        status = emergency ? Status.FAULT : over ? Status.BRAKING : Status.MONITORING;
    }

    private void evaluate() {
        var point = state.lkjCurve.pointZero(true);
        if (point == null) {
            unavailable(Status.CURVE_UNAVAILABLE);
            return;
        }
        boolean over =
                Math.abs(input.speedKph().orElse(Double.NaN))
                        > point.allowedSpeedKph();
        output = over ? new TrainCircuitSystem.MonitorOutput(true, 1, false) : CLEAR;
        memory.everArmed = true;
        status = over ? Status.BRAKING : Status.MONITORING;
    }

    /**
     * Pure calculation compatibility entry; physical devices use typed subscriptions and tick().
     */
    @Override
    public void accept(TrainSignalProvider.Input input) {
        this.input = Objects.requireNonNull(input);
        cycles++;
        if (!online()) {
            status = Status.OFFLINE;
            return;
        }
        if (input.speedKph().isEmpty()
                || !Double.isFinite(input.speedKph().getAsDouble())
                || input.speedKph().getAsDouble() < 0) unavailable(Status.INPUT_UNAVAILABLE);
        else
            try {
                evaluate();
            } catch (RuntimeException invalid) {
                unavailable(Status.FAULT);
            }
        connection.drive(output);
    }

    private void unavailable(Status initial) {
        if (bus != null) state.lkjCurve.updateRoute(null, null);
        status = memory.everArmed ? Status.FAULT : initial;
        output = memory.everArmed ? FAULT : CLEAR;
    }

    private void clearConfirmation() {
        if (!memory.confirmation.visible()) return;
        memory.confirmation = LkjSettings.Confirmation.NONE;
        publishInitialization();
    }

    private void publishInitialization() {
        publishInitialization(state.settings);
    }

    private void publishInitialization(LkjSettings parameters) {
        if (bus != null)
            bus.emit(
                    LkjHostEvents.INITIALIZATION,
                    new LkjHostEvents.Initialization(id, parameters.values(), memory.confirmation),
                    lastTick);
    }

    private void publishCorrection(LkjRuntime.Result result, long tick) {
        if (bus != null)
            bus.emit(
                    LkjHostEvents.CORRECTION,
                    new LkjHostEvents.Correction(id, result.accepted(), result.reason(), tick),
                    lastTick);
    }

    private LkjHostEvents.Notices publishedNotices;
    private long unlockedUntil;
    private LkjCurveInput publishedCurve;
    private LkjHostEvents.Layers publishedLayers;

    private void publish() {
        if (bus == null || !bus.active()) return;
        var orders = new LkjHostEvents.Notices(id, memory.notices.view(), unlockedUntil);
        if (!orders.equals(publishedNotices)) {
            bus.emit(LkjHostEvents.NOTICES, orders, lastTick);
            publishedNotices = orders;
        }
        var runtime = runtimeSnapshot();
        if (runtime != null) {
            var layers = new LkjHostEvents.Layers(id, runtime.signals(), runtime.marks());
            if (!layers.equals(publishedLayers)) {
                bus.emit(LkjHostEvents.LAYERS, layers, lastTick);
                publishedLayers = layers;
            }
            runtime =
                    new LkjRuntime.Snapshot(
                            runtime.positioned(),
                            runtime.position(),
                            runtime.distanceTravelled(),
                            runtime.kilometre(),
                            runtime.nextSignal(),
                            runtime.effectiveBranch(),
                            runtime.effectiveSiding(),
                            runtime.permissions(),
                            List.of(),
                            List.of(),
                            runtime.trainLengthMeters(),
                            runtime.mileageTicks());
        }
        bus.emit(
                LkjHostEvents.STATE,
                new LkjHostEvents.State(
                        id,
                        memory.authorizedDisplayId,
                        memory.shunting,
                        memory.filesValid,
                        validSpeed(),
                        memory.startupSequence,
                        signedSpeed,
                        status,
                        runtime,
                        inputError,
                        deviceErrors),
                lastTick);
        var curve = curveInput();
        if (!Objects.equals(curve, publishedCurve)) {
            bus.emit(LkjHostEvents.CURVE, new LkjHostEvents.Curve(id, curve), lastTick);
            publishedCurve = curve;
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.put("Settings", state.save());
        if (memory.notices.card() != null) {
            tag.put("Duty", memory.notices.card().save());
            var released = new CompoundTag();
            memory.notices.released().forEach((i, order) -> released.putString("" + i, order));
            tag.put("Released", released);
        }
        tag.put("Files", LkjDataCodec.writeFileArea(memory.files));
        tag.putBoolean("EverArmed", memory.everArmed);
        if (memory.reference != null) {
            var reference = new CompoundTag();
            reference.putUUID("Cab", memory.reference.cabId());
            reference.putUUID("Frame", memory.reference.frame().id());
            reference.putUUID("ForwardCarriage", memory.reference.frame().forwardCarriageId());
            reference.putUUID("ReverseCarriage", memory.reference.frame().reverseCarriageId());
            reference.putInt("Sense", memory.reference.direction());
            tag.put("PositionReference", reference);
        }
        tag.putBoolean("Shunting", memory.shunting);
        if (memory.authorizedDisplayId != null)
            tag.putUUID("AuthorizedDisplay", memory.authorizedDisplayId);
        ListTag displays = new ListTag();
        for (UUID display : memory.displays) displays.add(StringTag.valueOf(display.toString()));
        tag.put("Displays", displays);
        var runtime = memory.runtime;
        if (runtime != null && runtime.initialRoute() != null) {
            CompoundTag r = new CompoundTag();
            r.putUUID("Batch", runtime.data().batchId());
            r.putUUID("Route", runtime.initialRoute());
            r.putUUID("Station", runtime.station());
            r.putDouble("Length", runtime.trainLength());
            r.putDouble("Position", runtime.position());
            r.putDouble("Distance", runtime.distanceTravelled());
            r.putBoolean("Positioned", runtime.positioned());
            ListTag choices = new ListTag();
            runtime.choices()
                    .forEach(
                            (k, v) -> {
                                CompoundTag c = new CompoundTag();
                                c.putUUID("Connection", k);
                                c.putUUID("Choice", v);
                                choices.add(c);
                            });
            r.put("Choices", choices);
            ListTag reds = new ListTag();
            for (UUID red : runtime.redSignals()) reds.add(StringTag.valueOf(red.toString()));
            r.put("Reds", reds);
            tag.put("Runtime", r);
        }
        return tag;
    }

    private static Memory readMemory(CompoundTag tag) {
        Memory m = new Memory(LkjState.read(tag.getCompound("Settings")));
        m.everArmed = tag.getBoolean("EverArmed");
        if (tag.contains("PositionReference")) {
            var reference = tag.getCompound("PositionReference");
            try {
                m.reference = new TrainInputEvents.CabReference(reference.getUUID("Cab"),
                        new TrainInputEvents.MotionFrame(reference.getUUID("Frame"),
                                reference.getUUID("ForwardCarriage"), reference.getUUID("ReverseCarriage")),
                        reference.getInt("Sense"));
            } catch (IllegalArgumentException invalid) {
                m.reference = null;
            }
        }
        m.authorizedDisplayId =
                tag.hasUUID("AuthorizedDisplay") ? tag.getUUID("AuthorizedDisplay") : null;
        m.shunting = m.authorizedDisplayId == null && tag.getBoolean("Shunting");
        for (Tag entry : tag.getList("Displays", Tag.TAG_STRING))
            m.displays.add(UUID.fromString(entry.getAsString()));
        m.files = LkjDataCodec.readFileArea(tag.getCompound("Files"));
        if (tag.contains("Duty")) {
            var duty = DutyCard.read(tag.getCompound("Duty"));
            m.notices = new LkjNotices(duty);
            var released = tag.getCompound("Released");
            for (String k : released.getAllKeys())
                m.notices.release(
                        new LkjNotices.Release(
                                duty.id(),
                                List.of(Integer.parseInt(k)),
                                released.getString(k),
                                false));
        }
        var loaded = LkjDataCodec.load(m.files);
        m.filesValid = loaded.valid();
        if (loaded.valid()) {
            m.runtime = new LkjRuntime(loaded.data());
            CompoundTag r = tag.getCompound("Runtime");
            if (r.hasUUID("Batch") && r.getUUID("Batch").equals(loaded.data().batchId())) {
                Map<UUID, UUID> choices = new LinkedHashMap<>();
                for (Tag entry : r.getList("Choices", Tag.TAG_COMPOUND)) {
                    var c = (CompoundTag) entry;
                    choices.put(c.getUUID("Connection"), c.getUUID("Choice"));
                }
                Set<UUID> reds = new HashSet<>();
                for (Tag entry : r.getList("Reds", Tag.TAG_STRING))
                    reds.add(UUID.fromString(entry.getAsString()));
                try {
                    double length = m.state.settings.trainLengthMeters();
                    if (!Double.isFinite(length)) throw new IllegalArgumentException("计长未配置");
                    m.runtime.restore(
                            r.getUUID("Route"),
                            r.getUUID("Station"),
                            length,
                            r.getDouble("Position"),
                            r.getDouble("Distance"),
                            r.getBoolean("Positioned"),
                            choices,
                            reds);
                } catch (RuntimeException invalid) {
                    m.runtime = new LkjRuntime(loaded.data());
                }
            }
            if (m.reference == null) m.runtime.missingInput();
            m.runtime.windows(LkjConfig.automaticWindowMeters(), LkjConfig.manualWindowMeters());
        }
        if (m.runtime != null)
            m.runtime.notices(
                    m.notices,
                    m.state.settings.get(LkjSettings.Field.CATEGORY).equals("1"),
                    java.time.LocalDateTime.now(LkjNotices.ZONE));
        return m;
    }

    /** Mechanical move closes subscriptions without inventing a device-removal fault. */
    public void detach() {
        if (bus != null) bus.close();
        bus = null;
        publishedNotices = null;
        publishedLayers = null;
        publishedCurve = null;
        connection = null;
        security = null;
        circuit = null;
        location = null;
        pendingRequests.clear();
        sourceValid = false;
        gradeModel = TrainGradeModel.unsupported();
        motion = null;
        inputError = "";
        deviceErrors = Map.of();
        speedTick = Long.MIN_VALUE;
        joints.clear();
        if (memory.runtime != null) memory.runtime.suspendSamples();
    }

    @Override
    public void close() {
        if (connection != null) {
            if (memory.everArmed) connection.drive(FAULT);
            connection.close();
        }
        detach();
        output = memory.everArmed ? FAULT : CLEAR;
        status = Status.OFFLINE;
        input = TrainSignalProvider.Input.unavailable();
    }
}
