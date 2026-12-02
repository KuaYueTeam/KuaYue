package cn.kycraft.kuayue.overhead_line.wire;

public enum OverheadLineWireKind {
    OVERHEAD_LINE_WIRE("overhead_line_wire", OverheadLineMaterial.MESSENGER),
    ELECTRONIC_WIRE("electronic_wire", OverheadLineMaterial.ELECTRONIC);

    private final String id;
    private final OverheadLineMaterial primaryMaterial;

    OverheadLineWireKind(String id, OverheadLineMaterial primaryMaterial) {
        this.id = id;
        this.primaryMaterial = primaryMaterial;
    }

    public String id() {
        return id;
    }

    public OverheadLineMaterial primaryMaterial() {
        return primaryMaterial;
    }

    public static OverheadLineWireKind byId(String id) {
        return switch (id) {
            case "overhead_line_wire" -> OVERHEAD_LINE_WIRE;
            case "electronic_wire" -> ELECTRONIC_WIRE;
            default -> throw new IllegalArgumentException("Unknown wire kind: " + id);
        };
    }
}
