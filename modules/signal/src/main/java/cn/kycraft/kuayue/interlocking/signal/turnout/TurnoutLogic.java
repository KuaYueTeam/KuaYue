package cn.kycraft.kuayue.interlocking.signal.turnout;

/** Command acceptance never fabricates actuator feedback. */
public final class TurnoutLogic {
    public enum Position {
        NORMAL,
        REVERSE,
        UNKNOWN
    }

    public enum Motion {
        IDLE,
        MOVING
    }

    public enum Locked {
        LOCKED,
        UNLOCKED,
        UNKNOWN
    }

    public record Result(boolean accepted, String reason) {}

    private Position requested = Position.UNKNOWN, indicated = Position.UNKNOWN;
    private Motion motion = Motion.IDLE;
    private Locked locked = Locked.UNKNOWN;
    private boolean inhibited, lockRequested;
    private String reason = "";

    public Position requested() {
        return requested;
    }

    public Position indicated() {
        return indicated;
    }

    public Motion motion() {
        return motion;
    }

    public Locked locked() {
        return locked;
    }

    public boolean inhibited() {
        return inhibited;
    }

    public String reason() {
        return reason;
    }

    public boolean lockRequested() {
        return lockRequested;
    }

    public record State(
            Position requested,
            Position indicated,
            Motion motion,
            Locked locked,
            boolean inhibited,
            boolean lockRequested,
            String reason) {}

    public State state() {
        return new State(requested, indicated, motion, locked, inhibited, lockRequested, reason);
    }

    public void restore(State state) {
        requested = state.requested();
        indicated = state.indicated();
        motion = state.motion();
        locked = state.locked();
        inhibited = state.inhibited();
        lockRequested = state.lockRequested();
        reason = state.reason();
    }

    public Result position(Position value) {
        if (value == Position.UNKNOWN) return new Result(false, "不允许请求失表示");
        if (inhibited) return new Result(false, reason);
        requested = value;
        return new Result(true, "命令已接受，等待执行器反馈");
    }

    public Result lock(boolean value) {
        lockRequested = value;
        return new Result(true, "锁闭请求已接受，等待反馈");
    }

    public void inhibit(boolean value, String why) {
        inhibited = value;
        reason = value ? why : "";
    }

    public void feedback(Position value, Motion moving, Locked lock) {
        indicated = value;
        motion = moving;
        locked = lock;
    }
}
