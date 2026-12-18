package cn.kycraft.kuayue.driving;

/** Driver handle positions and display drafts; never integrates vehicle speed. */
public final class CabState {
    public final LkjSession session = new LkjSession();
    public final CirSession cir = new CirSession();
    public final LkjDisplayConnection display = new LkjDisplayConnection(this);
    public int observers;
    public java.util.UUID displayHostId;
    public int power, direction = 1, brakeI, brakeD;
    public boolean engaged;
    public LkjSettings settings = new LkjSettings();
    public final LkjCurveState lkjCurve = new LkjCurveState();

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

    public lib.kasuga.create.content.train.circuit.TrainCircuitSystem.CabInput input() {
        var reverser =
                switch (direction) {
                    case 0 -> lib.kasuga.create.content.train.drive.CabCommand.Reverser.FORWARD;
                    case 2 -> lib.kasuga.create.content.train.drive.CabCommand.Reverser.REVERSE;
                    default -> lib.kasuga.create.content.train.drive.CabCommand.Reverser.NEUTRAL;
                };
        return new lib.kasuga.create.content.train.circuit.TrainCircuitSystem.CabInput(
                reverser, power / 8d, brakeI / 8d, brakeD / 8d, false);
    }
}
