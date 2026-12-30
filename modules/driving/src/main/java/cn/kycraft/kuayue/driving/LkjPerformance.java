package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.drive.TrainDynamicsSystem;
import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Longitudinal ratings in m/s². Traction and service braking are independent quantities. */
record LkjPerformance(String source, double acceleration, double braking) {
    static final LkjPerformance BASIC = new LkjPerformance("基础车型估算", 2, 3);
    static final int MODE = 12, ACCEL = 13, BRAKE = 14, MIN_SOURCES = 15,
            JOINT_WINDOW = 16, MANUAL_WINDOW = 17, SIZE = 18;

    LkjPerformance {
        if (!Double.isFinite(acceleration) || acceleration < 0 || !Double.isFinite(braking)
                || braking < 0) throw new IllegalArgumentException("动力参数无效");
    }

    static List<String> defaults() {
        var fields = new ArrayList<>(Collections.nCopies(MODE, ""));
        fields.addAll(List.of("0", "200", "300", "1", "", ""));
        return List.copyOf(fields);
    }

    static void applyWindows(LkjRuntime runtime, List<String> fields) {
        var joint = fields.get(JOINT_WINDOW);
        var manual = fields.get(MANUAL_WINDOW);
        runtime.windows(joint.isBlank() ? LkjConfig.automaticWindowMeters() : Integer.parseInt(joint),
                manual.isBlank() ? LkjConfig.manualWindowMeters() : Integer.parseInt(manual));
    }

    static LkjPerformance manual(List<String> fields) {
        if (fields.size() != SIZE || fields.stream().anyMatch(f -> !f.matches("[0-9]{0,6}")))
            throw new IllegalArgumentException("检修参数格式错误");
        if (fields.get(MIN_SOURCES).isEmpty() || Integer.parseInt(fields.get(MIN_SOURCES)) < 1)
            throw new IllegalArgumentException("最少相同路数应为正整数");
        if (fields.get(MODE).equals("0")) return null;
        if (!fields.get(MODE).equals("1")) throw new IllegalArgumentException("模式请输入 0 自动或 1 手动");
        if (fields.get(ACCEL).isEmpty() || fields.get(BRAKE).isEmpty() || Integer.parseInt(fields.get(BRAKE)) == 0)
            throw new IllegalArgumentException("请输入加速度和正的制动减速度");
        return new LkjPerformance("手动", Integer.parseInt(fields.get(ACCEL)) / 100.0,
                Integer.parseInt(fields.get(BRAKE)) / 100.0);
    }

    static LkjPerformance automatic(TrainDeviceManager manager, int carIndex, TrainGradeModel.Backend backend,
                                    double observedAcceleration) {
        if (manager == null || manager.getTrain() == null) return BASIC;
        switch (backend) {
            case CREATE -> {
                double rate = manager.getTrain().acceleration() * 400;
                if (Double.isFinite(rate) && rate >= 0) return new LkjPerformance("机械动力", rate, rate);
            }
            case LATTICE -> {
                var system = manager.getSystem(TrainDynamicsSystem.TYPE);
                var cars = new ArrayList<TrainDynamicsSystem.CarEquipment>();
                boolean estimated = false;
                for (var car : manager.carriages()) {
                    var equipment = car.equipment();
                    if (equipment == null) {
                        if (system == null) return BASIC;
                        equipment = system.basicVehicle;
                        estimated = true;
                    }
                    cars.add(equipment);
                }
                if (!cars.isEmpty()) return ratings(cars, estimated);
            }
            case LOCONAUTICS -> {
                if (ModList.get().isLoaded("loconautics"))
                    return LkjLoconautics.ratings(manager.getTrain(), carIndex, observedAcceleration);
            }
            default -> { }
        }
        return BASIC;
    }

    static LkjPerformance ratings(List<TrainDynamicsSystem.CarEquipment> cars, boolean estimated) {
        double mass = 0, traction = 0, brakes = 0;
        for (var car : cars) {
            mass += car.massKg();
            for (var axle : car.axles()) {
                traction += axle.tractionNewtons();
                brakes += axle.brakeNewtons();
            }
        }
        return new LkjPerformance(estimated ? "Lattice 含基础车型" : "Lattice 编组",
                traction / mass, brakes / mass);
    }

    List<String> display(List<String> stored) {
        var fields = new ArrayList<>(stored);
        if (fields.get(MODE).equals("0")) {
            fields.set(ACCEL, Long.toString(Math.round(acceleration * 100)));
            fields.set(BRAKE, Long.toString(Math.round(braking * 100)));
        }
        fields.add(source);
        return fields;
    }

    LkjVehicleData vehicle(LkjSettings settings) {
        double maximum = settings.get(LkjSettings.Field.CATEGORY).equals("1") ? 80
                : 160 - 20 * Integer.parseInt(settings.get(LkjSettings.Field.SPEED_CLASS));
        var zero = new LkjVehicleData.Polynomial(0, 0, 0);
        var start = LkjVehicleData.SpeedReference.START;
        var brake = new LkjVehicleData.Braking(
                new LkjVehicleData.DirectBrake(List.of(new LkjVehicleData.Band(
                        0, new LkjVehicleData.Polynomial(braking, 0, 0)))),
                c -> 1, new LkjVehicleData.PolynomialResponse(zero, start), start);
        return new LkjVehicleData("kuayue:game_basic", maximum, brake, brake, zero, start, c -> 0);
    }
}
