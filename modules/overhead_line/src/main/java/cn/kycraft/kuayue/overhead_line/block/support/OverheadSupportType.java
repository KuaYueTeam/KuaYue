package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Objects;

/** Shared UI and authoritative validation specification. Distances are blocks, yaw is degrees. */
public enum OverheadSupportType {
    A1("a1", "a1", 7, "goal1", "goal3", false, null,
            new float[]{-.4f, -.1f, -.2f, -.1f, -1, -1, -1, -180},
            new float[]{.3f, .5f, .1f, .1f, 1, 1, 1, 180}),
    // Longer A2 contact arm: conservative trial envelope, checked against the actual seven-chain rig.
    A2("a2", "a2", 7, "goal1", "goal3", false, null,
            new float[]{-.3f, -.1f, -.15f, -.08f, -1, -1, -1, -180},
            new float[]{.2f, .3f, .08f, .08f, 1, 1, 1, 180}),
    // B-type five-chain rigs: legacy b/b2 block IDs use the new b1/b2 bbmodel geometry.
    // Slot pair 0/1 drives goal_arm (support control point), 2/3 drives goal (contact).
    B1("b", "b1", 5, "goal_arm", "goal", true, "arm_goal",
            new float[]{-.4f, -.4f, -.08f, -.15f, -1, -1, -1, -180},
            new float[]{.4f, .4f, .15f, .15f, 1, 1, 1, 180}),
    B2("b2", "b2", 5, "goal_arm", "goal", true, "arm_goal",
            new float[]{-.4f, -.4f, -.08f, -.15f, -1, -1, -1, -180},
            new float[]{.4f, .4f, .15f, .15f, 1, 1, 1, 180}),
    // 1.0-flavour C double-arm supports. Each arm is an independent single-arm IK rig instance.
    // Left hanger = local -Z, right hanger = local +Z; in the editor's default view left is screen-left.
    // C mirrors the 1.0 renderer: A2 at -0.4, A1 at +0.4. C2 swaps the two arms.
    C("c", "a2", 7, "goal1", "goal3", false, null,
            new float[]{-.4f, -.1f, -.2f, -.1f, -1, -1, -1, -180},
            new float[]{.3f, .5f, .1f, .1f, 1, 1, 1, 180},
            new Arm(A2, -0.4f), new Arm(A1, 0.4f)),
    C2("c2", "a1", 7, "goal1", "goal3", false, null,
            new float[]{-.4f, -.1f, -.2f, -.1f, -1, -1, -1, -180},
            new float[]{.3f, .5f, .1f, .1f, 1, 1, 1, 180},
            new Arm(A1, -0.4f), new Arm(A2, 0.4f));

    /** One independently solved arm: a single-arm rig type and its fixed local +Z mount offset. */
    public record Arm(OverheadSupportType rigType, float lateralOffset) {
        public Arm {
            Objects.requireNonNull(rigType, "rigType");
            if (rigType.isComposite() || !Float.isFinite(lateralOffset))
                throw new IllegalArgumentException("Composite arm must name a finite single-arm rig");
        }
    }

    private static final String[] KEYS = {"messenger_x", "messenger_y", "contact_x", "contact_y",
            "offset_x", "offset_y", "offset_z", "rotation_y"};
    public static final String LEFT_SUFFIX = "_left";
    public static final String RIGHT_SUFFIX = "_right";
    private final ResourceLocation blockId;
    private final ResourceLocation model;
    private final int chainCount;
    private final String primaryGoal, secondaryGoal;
    private final boolean controlPointCaptions;
    private final String primaryGoalAlias;
    private final float[] min, max;
    private final Arm[] arms;

    OverheadSupportType(String blockSuffix, String modelSuffix, int chainCount,
                        String primaryGoal, String secondaryGoal,
                        boolean controlPointCaptions, String primaryGoalAlias,
                        float[] min, float[] max) {
        this(blockSuffix, modelSuffix, chainCount, primaryGoal, secondaryGoal, controlPointCaptions,
                primaryGoalAlias, min, max, null, null);
    }

    OverheadSupportType(String blockSuffix, String modelSuffix, int chainCount,
                        String primaryGoal, String secondaryGoal,
                        boolean controlPointCaptions, String primaryGoalAlias,
                        float[] min, float[] max, Arm left, Arm right) {
        blockId = ResourceLocation.fromNamespaceAndPath("kuayue", "overhead_line_support_" + blockSuffix);
        model = ResourceLocation.fromNamespaceAndPath("kuayue",
                "models/block/overhead_line/overhead_line_support_" + modelSuffix + ".bbmodel");
        this.chainCount = chainCount;
        this.primaryGoal = primaryGoal;
        this.secondaryGoal = secondaryGoal;
        this.controlPointCaptions = controlPointCaptions;
        this.primaryGoalAlias = primaryGoalAlias;
        this.min = min;
        this.max = max;
        this.arms = left == null ? null : new Arm[]{left, right};
    }

    public ResourceLocation blockId() { return blockId; }
    public ResourceLocation model() { return model; }
    public float min(int index) { return min[index]; }
    public float max(int index) { return max[index]; }
    public float step(int index) { return index == 7 ? .5f : .01f; }
    public int chainCount() { return chainCount; }
    // The B arm target drives IK only. Its position is still required by the editor.
    public boolean supportsMessenger() { return this != B1 && this != B2; }

    /** True for the two-arm C/C2 types whose arms are solved and adjusted independently. */
    public boolean isComposite() { return arms != null; }
    public int armCount() { return arms == null ? 1 : arms.length; }
    /** Arm 0 is the left hanger (local -Z), arm 1 the right hanger (local +Z). */
    public Arm arm(int index) {
        if (arms == null) {
            if (index != 0) throw new IndexOutOfBoundsException("Single-arm support has one hanger");
            return new Arm(this, 0f);
        }
        return arms[index];
    }
    /** Left = arm 0 (local -Z / screen-left in the editor's default view); right = arm 1. */
    public static int leftArm() { return 0; }
    public static int rightArm() { return 1; }
    public static String armBone(String base, int arm) {
        return base + (arm == leftArm() ? LEFT_SUFFIX : RIGHT_SUFFIX);
    }
    public static List<OverheadSupportType> singleArmTypes() {
        return java.util.Arrays.stream(values()).filter(type -> !type.isComposite()).toList();
    }
    public static List<OverheadSupportType> compositeTypes() {
        return java.util.Arrays.stream(values()).filter(OverheadSupportType::isComposite).toList();
    }

    public String primaryGoal() { return primaryGoal; }
    public String secondaryGoal() { return secondaryGoal; }
    /** Persisted NBT/network storage key, shared with A1/A2 saves for every type. */
    public String key(int index) { return KEYS[index]; }
    /** Stores the primary control's first two captions under the control-point labels for this type. */
    public boolean usesControlPointCaptions() { return controlPointCaptions; }
    /** Whether this bone name refers to this type's primary goal, including its declared alias. */
    public boolean isPrimaryGoalBone(String bone) {
        return bone != null && (bone.equals(primaryGoal)
                || (primaryGoalAlias != null && bone.equals(primaryGoalAlias)));
    }
    /** Localized parameter caption key; types that use control-point captions label slots 0/1 accordingly. */
    public String captionKey(int index) {
        if (index < 2 && controlPointCaptions) return index == 0 ? "control_x" : "control_y";
        return KEYS[index];
    }
    public boolean accepts(ResourceLocation declaredType, OverheadSupportAdjustment value) {
        if (!blockId.equals(declaredType) || value == null) return false;
        var values = value.values();
        for (int i = 0; i < 8; i++)
            if (!Float.isFinite(values[i]) || values[i] < min[i] || values[i] > max[i]) return false;
        return true;
    }
    /** Authoritative per-arm validation: each C/C2 hanger uses its own rig envelope. */
    public boolean accepts(ResourceLocation declaredType, OverheadSupportAdjustments value) {
        if (!blockId.equals(declaredType) || value == null) return false;
        if (!inEnvelope(arm(0).rigType(), value.arm0())) return false;
        if (isComposite()) return inEnvelope(arm(1).rigType(), value.arm1());
        return value.arm1().equals(OverheadSupportAdjustment.ZERO);
    }
    private static boolean inEnvelope(OverheadSupportType envelope, OverheadSupportAdjustment value) {
        if (value == null) return false;
        var values = value.values();
        for (int i = 0; i < 8; i++)
            if (!Float.isFinite(values[i]) || values[i] < envelope.min[i] || values[i] > envelope.max[i])
                return false;
        return true;
    }
    public static OverheadSupportType fromId(ResourceLocation id) {
        for (var type : values()) if (type.blockId.equals(id)) return type;
        return null;
    }
    public static OverheadSupportType fromModel(ResourceLocation model) {
        for (var type : values()) if (type.model.equals(model)) return type;
        return null;
    }
    public static OverheadSupportType find(BlockState state) {
        return state.getBlock() instanceof ModelledOverheadSupportBlock
                ? fromId(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock())) : null;
    }
}
