package cn.kycraft.kuayue.driving;

/** Driver handle positions and installed instrument items; never integrates vehicle speed. */
public final class CabState {
    public static final cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg LAYOUT =
            cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg.instruments(4);
    public final DeviceInventory devices = new DeviceInventory(LAYOUT);
    public int power, direction = 1, brakeI, brakeD;
    public boolean engaged;
    net.minecraft.nbt.CompoundTag key;

    boolean keyed() { return key != null; }

    boolean acceptsKey(boolean inserting, boolean occupied) {
        return inserting ? !keyed() && !occupied : keyed();
    }
    final CabPresentation.Desk desk = new CabPresentation.Desk();

    public boolean control(int handle, int value) {
        if (handle < 0 || handle > 3 || value < 0 || value > (handle == 1 ? 2 : 8)) return false;
        switch (handle) {
            case 0 -> power = value;
            case 1 -> direction = value;
            case 2 -> brakeI = value;
            case 3 -> brakeD = value;
        }
        engaged = true;
        return true;
    }

    public cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.CabInput input() {
        var reverser =
                switch (direction) {
                    case 0 -> cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.FORWARD;
                    case 2 -> cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.REVERSE;
                    default -> cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.NEUTRAL;
                };
        return new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.CabInput(
                reverser, power / 8d, brakeI / 8d, brakeD / 8d, false);
    }
}
