package cn.kycraft.kuayue.driving;

import net.neoforged.neoforge.common.ModConfigSpec;
import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;

/** Server configuration, synchronized by NeoForge; never a per-host player parameter. */
public final class LkjConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    public static final ModConfigSpec.DoubleValue PREVIEW = BUILDER
            .comment("Forward display range in metres; independent of train length and occupied limits.")
            .defineInRange("previewDistanceMeters", 2000D, 1D, 100000D);
    public static final ModConfigSpec.DoubleValue AUTOMATIC_WINDOW = BUILDER
            .comment("Inclusive automatic correction error window in metres.")
            .defineInRange("automaticCorrectionWindowMeters", 50D, 0D, Double.MAX_VALUE);
    public static final ModConfigSpec.DoubleValue MANUAL_WINDOW = BUILDER
            .comment("Inclusive manual correction error window in metres.")
            .defineInRange("manualCorrectionWindowMeters", 300D, 0D, Double.MAX_VALUE);
    public static final ModConfigSpec.DoubleValue LOCONAUTICS_GRAVITY = BUILDER
            .comment("Downward gravity for Loconautics prediction (m/s^2). Default 11 follows Sable DimensionPhysics.DEFAULT_GRAVITY.")
            .defineInRange("loconauticsDownwardGravityMps2", 11D, 0D, Double.MAX_VALUE);
    public static final ModConfigSpec.DoubleValue SIMURAIL_GRAVITY = BUILDER
            .comment("Downward gravity for Simurail prediction (m/s^2). Default 11 follows Sable DimensionPhysics.DEFAULT_GRAVITY.")
            .defineInRange("simurailDownwardGravityMps2", 11D, 0D, Double.MAX_VALUE);
    public static final ModConfigSpec.DoubleValue SHUNTING_LIMIT = BUILDER
            .comment("Shunting speed limit in km/h.")
            .defineInRange("shuntingSpeedLimitKph", 40D, 1D, 120D);
    private static final ModConfigSpec.DoubleValue SIDE = BUILDER
            .comment("Ordinary diverging route ceiling in km/h. A lower compiled restriction still applies.")
            .defineInRange("ordinarySideLimitKph", 45D, 1D, 200D);
    private static final ModConfigSpec.DoubleValue FAST_SIDE = BUILDER
            .comment("Flashing double-yellow diverging route ceiling in km/h.")
            .defineInRange("flashingSideLimitKph", 80D, 1D, 200D);
    public static double sideLimitKph(boolean flashing) { return value(flashing ? FAST_SIDE : SIDE); }

    public static final ModConfigSpec SPEC = BUILDER.build();
    private LkjConfig() {}

    private static double value(ModConfigSpec.DoubleValue value) {
        return SPEC.isLoaded() ? value.getAsDouble() : value.getDefault();
    }
    public static double previewDistanceMeters() { return value(PREVIEW); }
    public static double automaticWindowMeters() { return value(AUTOMATIC_WINDOW); }
    public static double manualWindowMeters() { return value(MANUAL_WINDOW); }
    public static double shuntingSpeedLimitKph() { return value(SHUNTING_LIMIT); }

    /** Equipment kind is established by the installed acquisition device, not an LKJ selector. */
    public static TrainGradeModel gradeModel(MonitorEquipmentBlock.Kind kind) {
        return switch (kind) {
            case CREATE -> TrainGradeModel.create();
            case LATTICE -> TrainGradeModel.lattice();
            case LOCONAUTICS -> new TrainGradeModel(TrainGradeModel.Backend.LOCONAUTICS, value(LOCONAUTICS_GRAVITY));
            case SIMURAIL -> new TrainGradeModel(TrainGradeModel.Backend.SIMURAIL, value(SIMURAIL_GRAVITY));
            case HOST -> throw new IllegalArgumentException("A host is not an acquisition device");
        };
    }
}
