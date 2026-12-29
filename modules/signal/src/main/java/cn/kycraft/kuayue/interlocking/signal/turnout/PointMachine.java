package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.signal.turnout.TurnoutLogic.*;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.function.BiConsumer;

/**
 * The two locks have different lifetimes. A seated switch stays mechanically locked after the route
 * lock is released. Only completed seating gives proof.
 */
public final class PointMachine {
    public enum Phase {
        SEATED,
        UNLOCKING,
        TRAVELLING,
        CHECKING,
        STOPPED,
        DAMAGED
    }

    public static final int END = 80, UNLOCK_TICKS = 5, LOCK_TICKS = 5;
    private int stroke, remaining, command;
    private boolean reversing, routeLock, crank, singleLock;
    private Phase phase = Phase.SEATED;
    private int hand;

    public Phase phase() {
        return phase;
    }

    public int stroke() {
        return stroke;
    }

    public boolean damaged() {
        return phase == Phase.DAMAGED;
    }

    public boolean cranked() {
        return crank;
    }

    public boolean reversing() {
        return reversing;
    }

    public boolean locked() {
        return routeLock;
    }

    boolean canRemap() {
        return phase == Phase.SEATED && !routeLock && !singleLock;
    }

    public boolean moving() {
        return phase == Phase.UNLOCKING || phase == Phase.TRAVELLING || phase == Phase.CHECKING;
    }

    public boolean motor() {
        return moving() && !crank;
    }

    public Position physical() {
        return stroke == 0 ? Position.NORMAL : stroke == END ? Position.REVERSE : Position.UNKNOWN;
    }

    public Position proof() {
        return phase == Phase.SEATED ? physical() : Position.UNKNOWN;
    }

    int persistenceBits() {
        return (remaining << 16) | (singleLock ? 2048 : 0);
    }

    public void command(int mask) {
        command = mask & 15;
    }

    void disconnect() {
        command = hand = 0;
        if (moving()) phase = Phase.STOPPED;
    }

    public void singleLock(boolean lock) {
        singleLock = lock;
    }

    public void crank(boolean insert) {
        if (crank == insert) return;
        if (moving()) phase = Phase.STOPPED;
        if (insert) reversing = stroke == 0 || stroke != END && reversing;
        crank = insert;
        hand = 0;
        command = 0;
    }

    public void turnHandle(boolean reverse) {
        if (crank) hand = reverse ? 2 : 1;
    }

    public void runThrough(boolean reverse) {
        phase = Phase.DAMAGED;
        stroke = reverse ? END : 0;
        remaining = 0;
        hand = 0;
    }

    /** Re-label a seated machine after the logical normal exit changed; the blade does not move. */
    void reseat(boolean reverse) {
        stroke = reverse ? END : 0;
        reversing = reverse;
    }

    public void repair() {
        if (damaged() && crank) phase = Phase.STOPPED;
    }

    /** Prepare every machine before resolving mechanical interference. */
    int propose() {
        int lock = command & 12;
        if (lock == 8) routeLock = false;
        if (lock == 4 && phase == Phase.SEATED) routeLock = true;
        int direction = crank ? hand : command & 3;
        hand = 0;
        if (damaged()) return stroke;
        if (direction != 1 && direction != 2
                || !crank && !moving() && (singleLock || lock == 12 || lock == 4 || routeLock)) {
            if (moving()) phase = Phase.STOPPED;
            return stroke;
        }
        boolean reverse = direction == 2;
        int end = reverse ? END : 0;
        if (phase == Phase.SEATED) {
            if (stroke == end) return stroke;
            phase = Phase.UNLOCKING;
            remaining = UNLOCK_TICKS;
        } else if (phase == Phase.STOPPED || reversing != reverse) {
            if (stroke == end) {
                phase = Phase.CHECKING;
                remaining = LOCK_TICKS;
            } else if (stroke == 0 || stroke == END) {
                phase = Phase.UNLOCKING;
                remaining = UNLOCK_TICKS;
            } else phase = Phase.TRAVELLING;
        }
        reversing = reverse;
        if (phase == Phase.UNLOCKING) {
            if (--remaining == 0) phase = Phase.TRAVELLING;
            return stroke;
        }
        if (phase == Phase.CHECKING) {
            if (--remaining == 0) phase = Phase.SEATED;
            return stroke;
        }
        int speed = crank ? 1 : 2;
        return reverse ? Math.min(END, stroke + speed) : Math.max(0, stroke - speed);
    }

    void commit(int value) {
        if (phase != Phase.TRAVELLING) return;
        stroke = value;
        if (stroke == (reversing ? END : 0)) {
            phase = Phase.CHECKING;
            remaining = LOCK_TICKS;
        }
    }

    public void tick() {
        commit(propose());
    }

    /** Physical contacts after the surveyed normal/reverse polarity has been applied. */
    public record Contacts(Position position, boolean locked, boolean motor, boolean moving,
            boolean inhibited, boolean singleLock, int request) {
        public void feedback(BiConsumer<String, Boolean> input) {
            input.accept("定位表示", position == Position.NORMAL);
            input.accept("反位表示", position == Position.REVERSE);
            // Hand cranking must not energize the motor hold circuit.
            input.accept("转换中", motor);
            input.accept("静止", !moving);
            input.accept("失表示", position == Position.UNKNOWN && !motor);
            input.accept("锁闭表示", locked);
            input.accept("解锁表示", !locked);
            input.accept("锁闭未知", false);
            input.accept("反馈有效", true);
            input.accept("操纵受限", inhibited);
            input.accept("定位请求", (request & 1) != 0);
            input.accept("反位请求", (request & 2) != 0);
            input.accept("未指定", (request & 3) == 0);
            input.accept("锁闭请求", (request & 4) != 0);
            input.accept("单锁", singleLock);
        }
    }

    public static int orient(boolean inverted, int mask) {
        return inverted ? (mask & 12) | ((mask & 1) << 1) | ((mask & 2) >> 1) : mask;
    }

    public Contacts contacts(boolean inverted) {
        Position p = proof();
        if (inverted && p != Position.UNKNOWN)
            p = p == Position.NORMAL ? Position.REVERSE : Position.NORMAL;
        return new Contacts(p, locked(), motor(), moving(), damaged() || crank || singleLock,
                singleLock, orient(inverted, command));
    }

    public void feedback(BiConsumer<String, Boolean> input) {
        contacts(false).feedback(input);
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("Stroke", stroke);
        t.putInt("Remaining", remaining);
        t.putString("Phase", phase.name());
        t.putBoolean("Reverse", reversing);
        t.putBoolean("RouteLock", routeLock);
        t.putBoolean("Crank", crank);
        t.putBoolean("Single", singleLock);
        return t;
    }

    public void load(CompoundTag t) {
        int savedStroke = t.getInt("Stroke");
        boolean travelKnown = t.contains("Stroke", Tag.TAG_INT) && savedStroke >= 0 && savedStroke <= END;
        // A missing position cannot safely be mapped to either running rail.
        stroke = travelKnown ? savedStroke : END / 2;
        remaining = t.getInt("Remaining");
        try {
            phase = Phase.valueOf(t.getString("Phase"));
        } catch (IllegalArgumentException e) {
            phase = Phase.STOPPED;
        }
        boolean valid = travelKnown && t.contains("Remaining", Tag.TAG_INT)
                && switch (phase) {
                    case SEATED -> physical() != Position.UNKNOWN && remaining == 0;
                    case UNLOCKING -> physical() != Position.UNKNOWN && remaining > 0 && remaining <= UNLOCK_TICKS;
                    case CHECKING -> physical() != Position.UNKNOWN && remaining > 0 && remaining <= LOCK_TICKS;
                    case TRAVELLING -> remaining == 0;
                    case STOPPED, DAMAGED -> remaining >= 0 && remaining <= Math.max(LOCK_TICKS, UNLOCK_TICKS);
                };
        if (!valid) {
            if (phase != Phase.DAMAGED) phase = Phase.STOPPED;
            remaining = 0;
        }
        routeLock = t.getBoolean("RouteLock");
        reversing = t.getBoolean("Reverse");
        crank = t.getBoolean("Crank");
        singleLock = t.getBoolean("Single");
        command = hand = 0;
    }
}
