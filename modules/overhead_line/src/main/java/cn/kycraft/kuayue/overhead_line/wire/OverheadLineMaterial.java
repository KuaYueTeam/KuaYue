package cn.kycraft.kuayue.overhead_line.wire;

/** Material presets in kilograms, metres (blocks), newtons and seconds. */
public enum OverheadLineMaterial {
    MESSENGER("messenger", 1.068, 14.4e6, 1.6, 0xFF383838),
    CONTACT("contact", 1.068, 14.4e6, 1.6, 0xFF383838),
    DROPPER("dropper", 0.089, 1.2e6, 2.2, 0xFF6A3A31),
    ELECTRONIC("electronic", 0.45, 1.8e6, 1.8, 0xFF5A0C00),
    // 7x19 stainless wire rope, scaled from S3i's 5 mm / 0.093 kg/m listing.
    // The game's 0.05 m item width remains a visual setting, independent of rope mass.
    STEEL_WIRE("steel_wire", 0.093, 9.33e5, 1.6, 0xFF4E4E4E);

    private final String id;
    private final double linearDensity;
    private final double axialStiffness;
    private final double damping;
    private final int color;

    OverheadLineMaterial(String id, double linearDensity, double axialStiffness, double damping, int color) {
        this.id = id;
        this.linearDensity = linearDensity;
        this.axialStiffness = axialStiffness;
        this.damping = damping;
        this.color = color;
    }

    public String id() { return id; }
    public double linearDensity() { return linearDensity; }
    public double axialStiffness() { return axialStiffness; }
    public double damping() { return damping; }
    // Base RGB values match shades in the wire item sprites.
    public int color() { return color; }

    public static OverheadLineMaterial byId(String id) {
        for (var material : values()) {
            if (material.id.equals(id)) return material;
        }
        throw new IllegalArgumentException("Unknown overhead line material: " + id);
    }
}
