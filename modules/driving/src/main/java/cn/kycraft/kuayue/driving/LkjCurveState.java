package cn.kycraft.kuayue.driving;

import java.util.List;
import java.util.Objects;
import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;
import net.minecraft.resources.ResourceLocation;

/** Server-owned live display inputs. Vehicle braking data is never inferred from actual speed. */
public final class LkjCurveState {
    public LkjVehicleData vehicleData;
    public LkjCurve.Route route;
    public ResourceLocation calculatorId = LkjCurveCalculators.DEFAULT;
    private LkjRouteGrades compiledGrades;
    private TrainGradeModel gradeModel = TrainGradeModel.unsupported();

    /**
     * Explicit input boundary for a compiled-line/vehicle provider. This class reads no world,
     * train backend, controls, equipment, rail mode, or dimension gravity. Example:
     * <pre>
     * state.configure(realVehicleData,
     *     new LkjCurve.Route(position, lineLimit, targets, brakeMode, context, direction, null),
     *     new LkjRouteGrades(List.of(new LkjRouteGrades.Segment(0, 500, 10),
     *                                new LkjRouteGrades.Segment(500, 1000, -10))),
     *     explicitlySelectedGradeModel);
     * state.updateRoute(nextRoutePositionAndTargets, nextCompiledGrades);
     * state.selectGradeModel(nextExplicitModel);
     * </pre>
     * Project user constraint: before ANY new realtime data enters LKJ, discuss its source,
     * purpose and update mechanism with the user. Never query world/train/backend mode implicitly
     * inside snapshot(). This is a project integration rule, not an equipment-protocol claim.
     * Null vehicle data stays unconfigured; missing compiled coverage stays unknown, not flat.
     */
    public void configure(LkjVehicleData vehicle, LkjCurve.Route route, LkjRouteGrades grades,
                          TrainGradeModel model) {
        vehicleData = vehicle;
        updateRoute(route, grades);
        selectGradeModel(model);
    }

    public void updateRoute(LkjCurve.Route route, LkjRouteGrades grades) {
        this.route = route;
        compiledGrades = grades;
    }

    public void selectGradeModel(TrainGradeModel model) { gradeModel = Objects.requireNonNull(model); }

    private LkjCurve.Route resolvedFrom, resolvedRoute;
    private LkjRouteGrades resolvedGrades;
    private TrainGradeModel resolvedModel;

    private record Resolved(LkjCurve.Status status, LkjCurve.Route route) {}

    private Resolved resolve(boolean connected) {
        if (!connected) return new Resolved(LkjCurve.Status.DISCONNECTED, null);
        if (vehicleData == null) return new Resolved(LkjCurve.Status.VEHICLE_UNCONFIGURED, null);
        if (route == null) return new Resolved(LkjCurve.Status.ROUTE_UNAVAILABLE, null);
        TrainGradeModel model = gradeModel;
        if (!model.supported()) return new Resolved(LkjCurve.Status.GRADE_UNSUPPORTED, null);
        if (resolvedRoute != null && Objects.equals(route, resolvedFrom)
                && compiledGrades == resolvedGrades && model.equals(resolvedModel))
            return new Resolved(LkjCurve.Status.READY, resolvedRoute);
        double required = 0;
        for (var target : route.targets())
            if (target.valid() && target.gradeDecelerationOverride() == null)
                required = Math.max(required, route.direction() * (target.routePositionMeters() - route.currentPositionMeters()));
        if (required > 0 && compiledGrades == null) return new Resolved(LkjCurve.Status.GRADE_UNAVAILABLE, null);
        LkjGradeProfile profile;
        try {
            profile = required == 0 ? new LkjGradeProfile(List.of())
                    : compiledGrades.aheadComplete(route.currentPositionMeters(), route.direction(), required, model);
        } catch (IllegalArgumentException invalid) { return new Resolved(LkjCurve.Status.DATA_UNSUPPORTED, null); }
        if (profile.work(0, required).isEmpty()) return new Resolved(LkjCurve.Status.GRADE_UNAVAILABLE, null);
        resolvedFrom = route;
        resolvedGrades = compiledGrades;
        resolvedModel = model;
        resolvedRoute = new LkjCurve.Route(route.currentPositionMeters(), route.lineSpeedKph(), route.targets(),
                route.brakeMode(), route.context(), route.direction(), profile);
        return new Resolved(LkjCurve.Status.READY, resolvedRoute);
    }

    private LkjVehicleData inputVehicle;
    private LkjCurve.Route inputRoute;
    private ResourceLocation inputCalculator;
    private LkjCurveInput input;
    private double inputPreview;

    /** Use sparse inputs unless the complete envelope exceeds the target packet budget. */
    public LkjCurveInput snapshot(boolean connected) {
        var resolved = resolve(connected);
        if (resolved.status() != LkjCurve.Status.READY) return LkjCurveInput.unavailable(resolved.status());
        if (calculatorId == null) return LkjCurveInput.unavailable(LkjCurve.Status.CALCULATOR_UNAVAILABLE);
        if (input == null || inputVehicle != vehicleData || !Objects.equals(inputRoute, resolved.route())
                || !calculatorId.equals(inputCalculator) || inputPreview != LkjConfig.previewDistanceMeters()) {
            inputPreview = LkjConfig.previewDistanceMeters();
            input = LkjCurveInput.from(calculatorId, vehicleData, resolved.route());
            inputVehicle = vehicleData;
            inputRoute = resolved.route();
            inputCalculator = calculatorId;
        }
        return input;
    }

    private LkjVehicleData lastZeroVehicle;
    private LkjCurve.Route lastZeroRoute;
    private LkjCurve.Point cachedZero;

    /** Fast server-tick supervision: evaluates only distance-0 without computing 129 display points. */
    public LkjCurve.Point pointZero(boolean connected) {
        var resolved = resolve(connected);
        if (resolved.status() != LkjCurve.Status.READY) return null;
        if (cachedZero == null || lastZeroVehicle != vehicleData || !Objects.equals(lastZeroRoute, resolved.route())) {
            cachedZero = LkjCurve.at(vehicleData, resolved.route(), 0);
            lastZeroVehicle = vehicleData;
            lastZeroRoute = resolved.route();
        }
        return cachedZero;
    }

    /** Only the head is needed for emergency supervision. Use the same resolved grade work. */
    double emergencySpeedKph(double serviceSpeed) {
        if (vehicleData.emergency().equals(vehicleData.service())) return serviceSpeed + 3;
        var r = resolve(true).route();
        var emergency = new LkjCurve.Route(r.currentPositionMeters(), r.lineSpeedKph(),
                r.targets(), LkjVehicleData.BrakeMode.EMERGENCY, r.context(), r.direction(),
                r.gradeProfile());
        var point = LkjCurve.at(vehicleData, emergency, 0);
        return point.source() == LkjCurve.Source.TARGET ? point.allowedSpeedKph()
                : point.allowedSpeedKph() + 3;
    }

    private LkjVehicleData lastVehicle;
    private LkjCurve.Route lastRoute;
    private LkjCurve.View cached;
    private double cachedPreview;

    /** Local server calculation retains support for pure provider functions. */
    public LkjCurve.View view(boolean connected) {
        var resolved = resolve(connected);
        if (resolved.status() != LkjCurve.Status.READY) return LkjCurve.View.unavailable(resolved.status());
        if (cached == null || lastVehicle != vehicleData || !Objects.equals(lastRoute, resolved.route())
                || cachedPreview != LkjConfig.previewDistanceMeters()) {
            cachedPreview = LkjConfig.previewDistanceMeters();
            cached = LkjCurve.calculate(vehicleData, resolved.route());
            lastVehicle = vehicleData;
            lastRoute = resolved.route();
        }
        return cached;
    }
}
