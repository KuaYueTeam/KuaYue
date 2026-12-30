package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.time.RailwayClock;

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
        long lastSpeedTick = Long.MIN_VALUE;
        boolean speedFault;
        List<String> maintenance = LkjPerformance.defaults();
        LkjPerformance manual;
        CompoundTag unreadable;
        LkjSignalControl signalControl = new LkjSignalControl();
        final LkjBrakeControl brakes = new LkjBrakeControl();
        final LkjSpeedHistory history = new LkjSpeedHistory();
        LkjSettings.Confirmation confirmation = LkjSettings.Confirmation.NONE;
        WorkFiles files = new WorkFiles();
        LkjRuntime runtime;
        Optional<LkjGpsData> gps = Optional.empty();
        long gpsReferenceTick = Long.MIN_VALUE;
        String gpsError = "";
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
    private boolean evaluationFailed;

    private void evaluationResult(RuntimeException failure) {
        if (evaluationFailed == (failure != null)) return;
        evaluationFailed = failure != null;
        if (evaluationFailed) com.mojang.logging.LogUtils.getLogger()
                .warn("LKJ {} 监控计算异常，已投入监控={}", id, memory.everArmed, failure);
        else com.mojang.logging.LogUtils.getLogger().info("LKJ {} 监控计算恢复", id);
    }
    private TrainSecuritySystem.DeviceConnection bus;
    private TrainDeviceLocation location;
    private TrainSignalProvider.Input input = TrainSignalProvider.Input.unavailable();
    enum DutyPosition { MAIN, HELPER, ISOLATED }
    private DutyPosition dutyPosition = DutyPosition.MAIN;

    DutyPosition dutyPosition() { return dutyPosition; }
    void cycleDuty() {
        dutyPosition = switch (dutyPosition) {
            case MAIN -> DutyPosition.HELPER;
            case HELPER -> DutyPosition.ISOLATED;
            case ISOLATED -> DutyPosition.MAIN;
        };
        memory.persistenceDirty = true;
    }

    TrainCircuitSystem.MonitorOutput appliedOutput() {
        return dutyPosition == DutyPosition.MAIN ? output : CLEAR;
    }

    private TrainCircuitSystem.MonitorOutput output = CLEAR;
    private Status status = Status.OFFLINE;
    private long cycles, lastTick = Long.MIN_VALUE, speedTick = Long.MIN_VALUE;
    private double signedSpeed = Double.NaN;
    private TrainInputEvents.Speed motion;
    private cn.kycraft.lattice.create.content.train.device.TrainDeviceManager manager;
    private double previousMagnitude = Double.NaN;
    private LkjPerformance performance = LkjPerformance.BASIC;

    void trainManager(cn.kycraft.lattice.create.content.train.device.TrainDeviceManager value) {
        manager = value;
    }

    List<String> maintenanceFields() {
        var fields = performance.display(memory.maintenance);
        if (security != null && location != null)
            fields.set(LkjPerformance.MIN_SOURCES, Integer.toString(security.minimumSources(location)));
        return fields;
    }

    LkjRuntime.Result maintain(UUID display, List<String> fields) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        if (!stoppedForMaintenance()) return LkjRuntime.Result.no("停车且速度有效后方可修改检修参数");
        try {
            var manual = LkjPerformance.manual(fields);
            if (security != null && location != null)
                security.minimumSources(location, Integer.parseInt(fields.get(LkjPerformance.MIN_SOURCES)));
            memory.maintenance = List.copyOf(fields);
            if (memory.runtime != null) LkjPerformance.applyWindows(memory.runtime, memory.maintenance);
            memory.manual = manual;
            memory.persistenceDirty = true;
            updatePerformance(Double.NaN);
            return LkjRuntime.Result.yes();
        } catch (IllegalArgumentException invalid) {
            return LkjRuntime.Result.no(invalid.getMessage());
        }
    }

    private void updatePerformance(double acceleration) {
        var next = memory.manual != null ? memory.manual
                : LkjPerformance.automatic(manager, location == null ? -1 : location.carriageIndex(),
                        gradeModel.backend(), acceleration);
        boolean change = next.braking() != performance.braking();
        performance = next;
        if (change && state.settings.invalidField().isEmpty()) configureGameVehicle();
    }
    private CarriageEventBus.Message<TrainInputEvents.TrackCodes> carriers;
    private CarriageEventBus.Message<GpsReceiver.Reading> coordinates;
    private final LkjGpsPosition gps = new LkjGpsPosition();
    private UUID departureDisplay;
    private long manualCorrectionTick = Long.MIN_VALUE;
    private long gpsCorrectionTick = Long.MIN_VALUE;
    private LkjData.LineDirection signalBand = LkjData.LineDirection.DOWN;
    private LkjCabSignal cabSignal = LkjCabSignal.NONE;
    private record Approach(long tick, UUID provider, LkjRuntime.SignalView signal) {}
    private static final double HU_ADVANCE_METRES = 50;
    private Approach approach;

    private void receiveCode() {
        cabSignal = LkjCabSignal.NONE;
        if (!validSpeed() || motion == null || location == null || carriers == null
                || carriers.occurredTick() != lastTick || !carriers.payload().frame().equals(motion.frame())) return;
        var ref = memory.runtime != null && memory.runtime.positioned() ? memory.reference : motion.cab();
        var codes = carriers.payload().at(ref, location.carriageId());
        String band = signalBand == LkjData.LineDirection.UP ? "上行" : "下行";
        cabSignal = LkjCabSignal.decode(codes.get(band));
    }

    public LkjData.LineDirection signalBand() {
        return signalBand;
    }

    public void signalBand(LkjData.LineDirection band) {
        Objects.requireNonNull(band);
        if (signalBand == band) return;
        approach = null;
        signalBand = band;
        memory.persistenceDirty = true;
        receiveCode();
    }

    private String inputError = "";
    private String acquisitionError = "";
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
        this(id, LkjHostStorage.read(tag));
        dutyPosition = parseDutyPosition(tag);
        signalBand = parseSignalBand(tag, state.settings.direction());
    }

    static LkjData.LineDirection parseSignalBand(CompoundTag tag, LkjData.LineDirection fallback) {
        if (tag == null || !tag.contains("SignalBand", Tag.TAG_STRING))
            return fallback == null ? LkjData.LineDirection.DOWN : fallback;
        try {
            return LkjData.LineDirection.valueOf(tag.getString("SignalBand"));
        } catch (IllegalArgumentException ignored) {
            return fallback == null ? LkjData.LineDirection.DOWN : fallback;
        }
    }

    static DutyPosition parseDutyPosition(CompoundTag tag) {
        if (tag == null || !tag.contains("DutySwitch", Tag.TAG_STRING)) return DutyPosition.MAIN;
        try {
            return DutyPosition.valueOf(tag.getString("DutySwitch"));
        } catch (IllegalArgumentException ignored) {
            return DutyPosition.MAIN;
        }
    }

    LkjMonitorHost(UUID id, Memory memory) {
        this.id = Objects.requireNonNull(id);
        this.memory = Objects.requireNonNull(memory);
        state = memory.state;
        if (memory.manual != null) performance = memory.manual;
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

    boolean storageAvailable() {
        return memory.unreadable == null;
    }

    public boolean filesValid() {
        return memory.filesValid;
    }

    /** Positioning geometry for the currently loaded batch, independent of pending file transfers. */
    public Optional<LkjGpsData> gpsData() {
        return memory.gps;
    }

    String gpsLoadError() {
        return memory.gpsError;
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
        if (memory.unreadable != null) return "主机数据格式错误，已保留原件";
        if (!inputError.isEmpty()) return inputError;
        if (memory.speedFault) return "故障 · 速度信号故障";
        return switch (status) {
            case OFFLINE -> "主机离线";
            case INPUT_UNAVAILABLE -> "采集输入不可用";
            case CURVE_UNAVAILABLE -> "参数或位置未初始化";
            case MONITORING -> output.tractionBlocked() ? "监控运行 · 卸载" : "监控运行";
            case BRAKING -> output.emergency() ? "紧急制动"
                    : memory.brakes.releaseAllowed() ? "常用制动 · 允许缓解" : "常用制动";
            case FAULT -> output.emergency() ? "监控故障 · 紧急保持" : "监控故障 · 未投入";
        };
    }

    public void connect(
            TrainCircuitSystem circuit,
            TrainSecuritySystem security,
            TrainDeviceLocation location) {
        if (this.location != null
                && this.location.carriageId().equals(location.carriageId())
                && this.location.position().equals(location.position())
                && this.circuit == circuit
                && this.security == security
                && bus != null
                && bus.active()
                && connection != null
                && connection.active()) {
            this.location = location;
            displayLocations.replaceAll((id, at) -> new TrainDeviceLocation(
                    location.trainId(), location.carriageIndex(), location.carriageId(), at.position()));
            return;
        }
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
                    acquisitionError = "";
                    sourceValid = true;
                });
        bus.subscribe(
                TrainInputEvents.VALIDITY,
                m -> {
                    if (!m.payload().valid()) {
                        acquisitionError = m.payload().reason();
                        sourceValid = false;
                        carriers = null;
                        approach = null;
                        gradeModel = TrainGradeModel.unsupported();
                        state.lkjCurve.selectGradeModel(gradeModel);
                        speedTick = Long.MIN_VALUE;
                        joints.clear();
                        // Retained pre-attachment invalidity can be followed by this phase's
                        // valid sample. tick() decides failure after the complete input phase;
                        // source invalidation still clears pending pulses immediately.
                    }
                });
        bus.subscribe(TrainInputEvents.TRACK_CODES, m -> carriers = m);
        bus.subscribe(GpsReceiver.POSITION, m -> coordinates = m);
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
        locateDisplay(displayLocation, displayId);
        return security.register(
                displayLocation, displayId, TrainSecuritySystem.Capability.endpoint("LKJ屏显"));
    }

    void locateDisplay(TrainDeviceLocation at, UUID display) {
        bindDisplay(display);
        displayLocations.put(display, at);
    }

    public void bindDisplay(UUID display) {
        memory.displays.add(Objects.requireNonNull(display));
    }

    public void unbindDisplay(UUID display) {
        if (display.equals(departureDisplay)) departureDisplay = null;
        memory.displays.remove(display);
        displayLocations.remove(display);
        memory.persistenceDirty = true;
    }

    public boolean hasAuthority(UUID display) {
        return memory.displays.contains(display)
                && (memory.authorizedDisplayId == null
                        || memory.authorizedDisplayId.equals(display));
    }

    public boolean stoppedForMaintenance() {
        return validSpeed() && Math.abs(signedSpeed) <= STOP_THRESHOLD;
    }

    // File service can run before the first collector has been commissioned. A separate
    // standstill check must never supply a speed pulse or authorize driving parameters.
    String fileMaintenanceError() {
        if (hasSpeedSample() && Math.abs(signedSpeed) > STOP_THRESHOLD)
            return "停车后方可维护主机文件";
        if (manager == null || location == null || manager.getTrain() == null)
            return stoppedForMaintenance() ? "" : "无法确认列车停稳";
        var train = manager.getTrain();
        var speed = cn.kycraft.lattice.create.compat.drive.ActualTrainSpeed.sample(
                train, location, SignalCollector.carrier(train).name());
        if (speed.isEmpty() || !Double.isFinite(speed.getAsDouble())) return "无法确认列车停稳";
        return Math.abs(speed.getAsDouble()) <= STOP_THRESHOLD ? "" : "停车后方可维护主机文件";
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
        if (memory.unreadable != null) return LkjRuntime.Result.no("主机格式无法读取，原件已保留");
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
                    RailwayClock.now());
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
        if (routeOrStationChanged && heldService()) return LkjRuntime.Result.no("请先缓解常用制动");
        if (!settings.values().equals(state.settings.values()) && !stoppedForMaintenance())
            return LkjRuntime.Result.no("停车且速度有效后方可修改参数");
        var configured =
                memory.runtime.configure(
                        Integer.parseInt(settings.get(LkjSettings.Field.SECTION)),
                        Integer.parseInt(settings.get(LkjSettings.Field.STATION)),
                        settings.trainLengthMeters(),
                        direction);
        if (!configured.accepted()) return configured;
        LkjPerformance.applyWindows(memory.runtime, memory.maintenance);
        if (routeOrStationChanged
                || !settings.get(LkjSettings.Field.TRAIN_TYPE).equals(state.settings.get(LkjSettings.Field.TRAIN_TYPE))
                || !settings.get(LkjSettings.Field.TRAIN_NUMBER).equals(state.settings.get(LkjSettings.Field.TRAIN_NUMBER))
                || duty != null && !duty.id().equals(memory.notices.view().issue()))
            memory.history.reset();
        memory.confirmation =
                memory.runtime.positioned()
                        ? LkjSettings.Confirmation.NONE
                        : settings.compareWith(state.settings, memory.runtime.departureStationName());
        if (routeOrStationChanged) memory.signalControl.reset();
        boolean syncBand =
                direction != state.settings.direction()
                        || !memory.everArmed
                        || !memory.runtime.positioned();
        state.settings = new LkjSettings(settings);
        if (syncBand) signalBand = direction;
        if (duty != null && !duty.id().equals(memory.notices.view().issue())) {
            memory.notices = new LkjNotices(duty);
            unlockedUntil = 0;
        }
        updateNotices();
        if (!memory.runtime.positioned() && validSpeed() && Math.abs(signedSpeed) <= STOP_THRESHOLD) {
            departureDisplay = display;
            gps.reset();
            memory.everArmed = false;
            memory.speedFault = false;
            output = CLEAR;
        }
        memory.persistenceDirty = true;
        configureGameVehicle();
        publishInitialization();
        return LkjRuntime.Result.yes();
    }

    private void configureGameVehicle() {
        state.lkjCurve.vehicleData = performance.vehicle(state.settings);
        state.lkjCurve.selectGradeModel(gradeModel);
    }

    public LkjRuntime.Result start(UUID display) {
        return start(display, null);
    }

    private LkjRuntime.Result start(UUID display, LkjGpsPosition.Match crossing) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        if (!inputError.isEmpty()) return LkjRuntime.Result.no(inputError);
        if (memory.runtime == null || !validSpeed()) return LkjRuntime.Result.no("线路或速度输入不可用");
        if (memory.runtime.positioned()) return LkjRuntime.Result.no("已开车对标，请使用校正");
        if (memory.speedFault) return LkjRuntime.Result.no("速度信号故障，请停车重新确认参数");
        if (!gradeModel.supported()) return LkjRuntime.Result.no("采集器动力坡道模型不可用");
        if (motion == null || motion.cab() == null)
            return LkjRuntime.Result.no("主控驾驶台方向不可用");
        var reference = motion.cab();
        if (location == null || !reference.leadingCarriageId().equals(location.carriageId()))
            return LkjRuntime.Result.no("设备须与列头参考转向架位于同一车厢");
        double positionedSpeed = reference.speed(motion);
        var trial = memory.runtime.departureCandidate();
        var orders = new LkjSignalControl();
        var curve = new LkjCurveState();
        curve.vehicleData = state.lkjCurve.vehicleData;
        curve.selectGradeModel(gradeModel);
        try {
            var result = trial.start(lastTick, positionedSpeed);
            if (!result.accepted()) return result;
            if (crossing != null && !trial.alignPosition(lastTick, crossing.at()))
                return LkjRuntime.Result.no("开车对标位置无效");
            receiveCode();
            buildCurve(trial, orders, curve);
            if (curve.pointZero(true) == null) return LkjRuntime.Result.no("开车失败，首条监控曲线不可用");
        } catch (RuntimeException invalid) {
            return LkjRuntime.Result.no("开车失败，线路或制动数据无效");
        }
        memory.runtime = trial;
        departureDisplay = null;
        memory.gpsReferenceTick = lastTick;
        gps.reset();
        memory.history.reset();
        memory.reference = reference;
        memory.signalControl = orders;
        signedSpeed = positionedSpeed;
        memory.persistenceDirty = true;
        memory.authorizedDisplayId = display;
        memory.shunting = false;
        memory.everArmed = true;
        memory.lastSpeedTick = lastTick;
        clearConfirmation();
        state.lkjCurve.updateRoute(curve.route, trial.grades());
        return LkjRuntime.Result.yes();
    }

    public LkjRuntime.Result enterShunting(UUID display) {
        var allowed = permission(display);
        if (!allowed.accepted()) return allowed;
        if (heldService()) return LkjRuntime.Result.no("请先缓解常用制动");
        if (!validSpeed() || Math.abs(signedSpeed) > STOP_THRESHOLD) return LkjRuntime.Result.no("停车后方可进入调车");
        memory.authorizedDisplayId = null;
        memory.shunting = true;
        departureDisplay = null;
        memory.speedFault = false;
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
        if (heldService()) return LkjRuntime.Result.no("请先缓解常用制动");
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
        if (result.accepted()) manualCorrectionTick = lastTick;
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
        if (heldService()) return LkjRuntime.Result.no("请先缓解常用制动");
        String error = fileMaintenanceError();
        if (!error.isEmpty()) return LkjRuntime.Result.no(error);
        // Loading a batch also clears protection state. Missing input may not release it.
        if (!validSpeed() && (memory.everArmed || memory.speedFault || output.emergency()))
            return LkjRuntime.Result.no("请恢复速度信号后重启");
        memory.signalControl.reset();
        memory.startupSequence++;
        memory.persistenceDirty = true;
        memory.confirmation = LkjSettings.Confirmation.NONE;
        departureDisplay = null;
        gps.reset();
        var result = LkjHostStorage.loadFiles(memory);
        memory.history.reset();
        if (result.valid()) {
            memory.speedFault = false;
            updateNotices();
            memory.everArmed = false;
            output = CLEAR;
        }
        state.lkjCurve.updateRoute(null, null);
        if (bus != null)
            bus.emit(
                    LkjHostEvents.STARTUP, new LkjHostEvents.Startup(id, result.valid()), lastTick);
        publishInitialization();
        return result.valid() ? new LkjRuntime.Result(true, memory.gpsError)
                : LkjRuntime.Result.no("重启完成，线路装载失败：" + (result.issues().isEmpty()
                        ? "数据不完整" : result.issues().getFirst().message()));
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
                                case MAINTENANCE -> maintain(display, request.settings());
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
                                case RELEASE_BRAKE -> releaseBrake();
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

    private boolean hasSpeedSample() {
        return sourceValid && speedTick == lastTick && Double.isFinite(signedSpeed);
    }

    private boolean validSpeed() {
        return hasSpeedSample() && inputError.isEmpty();
    }

    private LkjGpsPosition.Match receivePosition() {
        var runtime = memory.runtime;
        if (runtime == null || runtime.initialRoute() == null || memory.gps.isEmpty()
                || !validSpeed() || memory.speedFault || memory.shunting || signalInputUnavailable
                || coordinates == null || coordinates.occurredTick() != lastTick || motion == null
                || (!runtime.positioned() && departureDisplay == null)) {
            gps.reset();
            return null;
        }
        var reference = runtime.positioned() ? memory.reference : motion.cab();
        var fix = coordinates.payload().at(reference, location.carriageId());
        if (fix == null || !reference.frame().equals(motion.frame())) {
            gps.reset();
            return null;
        }
        var match = gps.sample(lastTick, coordinates.sourceId(), reference, fix,
                reference.speed(motion), runtime, memory.gps.get());
        if (match == null) return null;
        if (!match.warning().isEmpty()) {
            bus.emit(LkjHostEvents.ROUTE_WARNING, match.warning(), lastTick);
            bus.emit(LkjHostEvents.VOICE, new LkjHostEvents.Voice(id, match.warning()), lastTick);
            return null;
        }
        if (!runtime.positioned()) {
            if (match.crosses(runtime.departureAt())) start(departureDisplay, match);
            return null;
        }
        return match;
    }

    private boolean correctGps(LkjGpsPosition.Match match) {
        var runtime = memory.runtime;
        if (match == null || memory.gpsReferenceTick == Long.MIN_VALUE
                || lastTick - memory.gpsReferenceTick < LkjGpsPosition.INTERVAL
                || Math.abs(match.at() - runtime.position()) < 1e-6
                || !LkjGpsPosition.interval(runtime, match)
                || !runtime.alignPosition(lastTick, match.at())) return false;
        gpsCorrectionTick = memory.gpsReferenceTick = lastTick;
        memory.persistenceDirty = true;
        publishCorrection(LkjRuntime.Result.yes(), lastTick);
        return true;
    }

    // A carrier change belongs to the signal approached on the preceding sample. If wheels
    // or a correction already passed it, HU must not skip another short section.
    private boolean advanceOnHu(Approach before, LkjGpsPosition.Match fix) {
        var runtime = memory.runtime;
        if (before == null || before.tick() != lastTick - 1 || cabSignal != LkjCabSignal.HU
                || !before.provider().equals(carriers.sourceId()) || signalInputUnavailable
                || signedSpeed <= 0 || runtime.lastDisplacement() <= 0) return false;
        var signal = runtime.nextSignal();
        if (signal == null || !signal.equals(before.signal()) || signal.at() - runtime.position() >= HU_ADVANCE_METRES
                || fix != null && fix.at() < signal.at() || !runtime.allowsHuAdvance(signal)) return false;
        if (!runtime.alignPosition(lastTick, signal.at())) return false;
        memory.persistenceDirty = true;
        publishCorrection(LkjRuntime.Result.yes(), lastTick);
        return true;
    }

    public void tick(long tick) {
        if (lastTick == tick) return;
        lastTick = tick;
        cycles++;
        if (!online()) {
            status = Status.OFFLINE;
            return;
        }
        inputError = !hasSpeedSample() && "速度信号故障".equals(acquisitionError) ? acquisitionError : "";
        if (memory.authorizedDisplayId != null && !memory.displays.contains(memory.authorizedDisplayId)
                && stoppedForMaintenance()) {
            memory.authorizedDisplayId = null;
            memory.persistenceDirty = true;
        }
        if (memory.runtime != null) LkjPerformance.applyWindows(memory.runtime, memory.maintenance);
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
        // World time is stable across a paused save. A gap with advancing world time
        // cannot be reconstructed from the first speed sample after reconnection.
        boolean gap = memory.lastSpeedTick != Long.MIN_VALUE
                && (tick < memory.lastSpeedTick || tick - memory.lastSpeedTick > 1);
        if (memory.everArmed && (!hasSpeedSample() || gap)) {
            if (!memory.speedFault && bus != null)
                bus.emit(LkjHostEvents.VOICE, new LkjHostEvents.Voice(id, "速度信号故障"), tick);
            memory.speedFault = true;
            memory.persistenceDirty = true;
            if (memory.runtime != null) memory.runtime.missingInput();
        }
        // A new consist invalidates the axle reference, even if speed pulses never stopped.
        if (hasSpeedSample()) memory.lastSpeedTick = tick;
        // Track code is sampled before movement. A joint crossed during this step can
        // arrive with HU on the next tick, after the wheels already passed this signal.
        var approached = memory.runtime != null && memory.runtime.positioned() ? memory.runtime.nextSignal() : null;
        if (validSpeed()) {
            double magnitude = Math.abs(signedSpeed);
            updatePerformance(gap ? Double.NaN : (magnitude - previousMagnitude) * 20);
            previousMagnitude = magnitude;
            if (memory.runtime != null) memory.runtime.speed(tick, signedSpeed);
        } else {
            previousMagnitude = Double.NaN;
        }
        updateNotices();
        boolean pathMayChange = !pendingRequests.isEmpty() || !joints.isEmpty();
        var commands = List.copyOf(pendingRequests);
        pendingRequests.clear();
        for (var request : commands)
            if (request.payload().action() != LkjHostEvents.Action.RELEASE_BRAKE) handle(request);
        var fix = receivePosition();
        receiveCode();
        var before = approach;
        approach = null;
        var restriction = LkjSpeedRestriction.NONE;
        if (!validSpeed()) {
            if (memory.everArmed && memory.runtime != null) memory.runtime.missingInput();
            unavailable(inputError.isEmpty() ? Status.INPUT_UNAVAILABLE : Status.FAULT);
        } else if (memory.speedFault) {
            unavailable(Status.FAULT);
        } else if (memory.shunting) {
            state.lkjCurve.updateRoute(null, null);
            evaluateShunting();
        } else if (!gradeModel.supported() || memory.runtime == null || !memory.runtime.positioned()) {
            unavailable(Status.CURVE_UNAVAILABLE);
        } else {
            boolean corrected = manualCorrectionTick == tick;
            boolean crossed = false;
            for (var joint : List.copyOf(joints)) {
                if (memory.reference == null || !memory.reference.accepts(joint.payload())
                        || joint.occurredTick() <= gpsCorrectionTick) continue;
                int direction = memory.reference.passageDirection(joint.payload());
                crossed |= direction > 0 && joint.occurredTick() >= tick - 1 && joint.occurredTick() <= tick
                        && !memory.runtime.handledJoint(joint.payload().eventId());
                var result = memory.runtime.joint(joint.payload().eventId(), joint.occurredTick(), direction);
                corrected |= result.accepted();
                publishCorrection(result, joint.occurredTick());
            }
            if (!corrected && (correctGps(fix) || crossed && advanceOnHu(before, fix))) pathMayChange = true;
            try {
                if (pathMayChange) updateNotices();
                refreshCurve();
                restriction = evaluate();
                if (!signalInputUnavailable && (cabSignal == LkjCabSignal.U || cabSignal == LkjCabSignal.UU))
                    approach = new Approach(tick, carriers.sourceId(), approached);
                evaluationResult(null);
            } catch (RuntimeException invalid) {
                evaluationResult(invalid);
                unavailable(Status.FAULT);
            }
        }
        if (signalInputUnavailable || memory.unreadable != null) unavailable(Status.FAULT);
        // A release keypress must pass this tick's speed, signal and fault checks.
        for (var request : commands)
            if (request.payload().action() == LkjHostEvents.Action.RELEASE_BRAKE) handle(request);
        joints.clear();
        // TCS receives the speed sample from this carriage's acquisition bus. A fault
        // in one host's positioning must not overwrite another host's stop evidence.
        connection.drive(appliedOutput());
        recordHistory(tick, restriction);
        publish();
    }

    private void recordHistory(long tick, LkjSpeedRestriction restriction) {
        if (!validSpeed()) {
            memory.history.suspend();
            return;
        }
        boolean normal = memory.authorizedDisplayId != null && !memory.shunting
                && memory.runtime != null && memory.runtime.positioned();
        if (status == Status.FAULT) restriction = LkjSpeedRestriction.NONE;
        memory.history.sample(tick, signedSpeed, memory.runtime, normal,
                restriction.point(), restriction.special());
    }

    private void refreshCurve() {
        if (memory.runtime == null || !memory.runtime.positioned()) {
            state.lkjCurve.updateRoute(null, null);
            return;
        }
        buildCurve(memory.runtime, memory.signalControl, state.lkjCurve);
    }

    private void buildCurve(LkjRuntime runtime, LkjSignalControl orders, LkjCurveState curve) {
        var settings = state.settings;
        var context =
                new LkjCurve.Context(
                        Integer.parseInt(settings.get(LkjSettings.Field.CARS)),
                        Double.parseDouble(settings.get(LkjSettings.Field.WEIGHT)),
                        1,
                        0,
                        true,
                        0);
        curve.updateRoute(
                new LkjCurve.Route(
                        runtime.position(),
                        runtime.occupiedLimit(),
                        orders.targets(cabSignal, runtime,
                                curve.vehicleData, context, gradeModel),
                        LkjVehicleData.BrakeMode.SERVICE,
                        context,
                        1,
                        null),
                runtime.grades());
    }

    private boolean heldService() {
        return memory.brakes.stage() == LkjBrakeControl.Stage.SERVICE;
    }

    private LkjRuntime.Result releaseBrake() {
        if (!validSpeed() || status == Status.FAULT) return LkjRuntime.Result.no("监控输入不可用");
        if (output.emergency()) return LkjRuntime.Result.no("紧急制动，停车后自动解除");
        if (!heldService()) return LkjRuntime.Result.no("未施加常用制动");
        if (!memory.brakes.release()) return LkjRuntime.Result.no("尚未达到缓解条件");
        output = CLEAR;
        status = Status.MONITORING;
        memory.persistenceDirty = true;
        return LkjRuntime.Result.yes();
    }

    private void evaluateShunting() {
        supervise(LkjBrakeControl.Limits.fixed(LkjConfig.shuntingSpeedLimitKph(), 5), false);
    }

    private LkjSpeedRestriction evaluate() {
        var point = state.lkjCurve.pointZero(true);
        if (point == null) {
            unavailable(Status.CURVE_UNAVAILABLE);
            return LkjSpeedRestriction.NONE;
        }
        boolean special = LkjSpeedRestriction.special(point, memory.runtime, memory.notices)
                || LkjSpeedRestriction.platform(point) && state.lkjCurve.route.targets().stream()
                        .anyMatch(t -> t.valid() && t.id().startsWith("cab/side/")
                                && t.routePositionMeters() <= state.lkjCurve.route.currentPositionMeters()
                                && t.speedKph() == point.allowedSpeedKph());
        supervise(LkjBrakeControl.Limits.curve(state.lkjCurve, point, special),
                cabSignal == LkjCabSignal.H);
        return new LkjSpeedRestriction(point, special);
    }

    private void supervise(LkjBrakeControl.Limits limits, boolean immediateStop) {
        double speed = input.speedKph().orElse(Double.NaN);
        if (!Double.isFinite(speed)) {
            unavailable(Status.INPUT_UNAVAILABLE);
            return;
        }
        var brakes = memory.brakes;
        var previous = brakes.stage();
        double previousRelease = brakes.releaseSpeed();
        brakes.update(Math.abs(speed), limits, immediateStop);
        if (previous != brakes.stage() || previousRelease != brakes.releaseSpeed())
            memory.persistenceDirty = true;
        output = brakes.output();
        memory.everArmed = true;
        status = output.minimumBrake() > 0 ? Status.BRAKING : Status.MONITORING;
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
        connection.drive(appliedOutput());
    }

    private void unavailable(Status initial) {
        if (bus != null) state.lkjCurve.updateRoute(null, null);
        status = memory.everArmed ? Status.FAULT : initial;
        output = memory.everArmed ? FAULT : CLEAR;
        // Faults use TCS's manual reset latch. An old automatic stop may never clear it.
        if (memory.everArmed && memory.brakes.stage() != LkjBrakeControl.Stage.CLEAR) {
            memory.brakes.restore(LkjBrakeControl.Stage.CLEAR, 0);
            memory.persistenceDirty = true;
        }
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
    private LkjSpeedHistory.View publishedHistory;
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
                        memory.unreadable != null ? "主机数据格式错误" : memory.speedFault ? "速度信号故障" : inputError,
                        deviceErrors, cabSignal, LkjBrakeLights.from(output, memory.brakes.releaseAllowed())),
                lastTick);
        var curve = curveInput();
        if (!Objects.equals(curve, publishedCurve)) {
            bus.emit(LkjHostEvents.CURVE, new LkjHostEvents.Curve(id, curve), lastTick);
            publishedCurve = curve;
        }
        var history = memory.history.view();
        if (history != publishedHistory) {
            bus.emit(LkjHostEvents.HISTORY, new LkjHostEvents.History(id, history), lastTick);
            publishedHistory = history;
        }
    }

    public CompoundTag save() {
        return LkjHostStorage.save(memory, dutyPosition, signalBand);
    }

    /** Mechanical move closes subscriptions without inventing a device-removal fault. */
    public void detach() {
        if (bus != null) bus.close();
        bus = null;
        publishedNotices = null;
        publishedLayers = null;
        publishedCurve = null;
        publishedHistory = null;
        memory.history.suspend();
        if (connection != null) connection.close();
        connection = null;
        security = null;
        circuit = null;
        location = null;
        pendingRequests.clear();
        sourceValid = false;
        gradeModel = TrainGradeModel.unsupported();
        previousMagnitude = Double.NaN;
        motion = null;
        carriers = null;
        coordinates = null;
        departureDisplay = null;
        gps.reset();
        cabSignal = LkjCabSignal.NONE;
        approach = null;
        inputError = "";
        acquisitionError = "";
        deviceErrors = Map.of();
        speedTick = Long.MIN_VALUE;
        joints.clear();
        if (memory.runtime != null) memory.runtime.suspendSamples();
    }

    @Override
    public void close() {
        if (connection != null) {
            if (memory.everArmed && dutyPosition == DutyPosition.MAIN) connection.drive(FAULT);
        }
        detach();
        output = memory.everArmed ? FAULT : CLEAR;
        status = Status.OFFLINE;
        input = TrainSignalProvider.Input.unavailable();
    }
}
