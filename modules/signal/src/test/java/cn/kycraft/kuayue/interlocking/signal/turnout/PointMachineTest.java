package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.signal.turnout.TurnoutLogic.Position.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class PointMachineTest {
    private static PointMachine[] group(int count) {
        var machines = new PointMachine[count];
        Arrays.setAll(machines, i -> new PointMachine());
        return machines;
    }

    private static void tick(PointMachine m, int count) {
        for (int i = 0; i < count; i++) m.tick();
    }

    @Test
    void noFalseProofAndNoReplay() {
        var m = new PointMachine();
        m.command(10);
        assertEquals(NORMAL, m.proof());
        for (int i = 1; i < 50; i++) {
            m.tick();
            assertEquals(UNKNOWN, m.proof());
            var inputs = new HashMap<String, Boolean>();
            m.feedback(inputs::put);
            assertEquals(15, inputs.size());
            assertTrue(inputs.get("转换中"));
            assertFalse(inputs.get("失表示"));
            assertTrue(inputs.get("反馈有效"));
            if (i <= 5) assertEquals(0, m.stroke());
            if (i == 23) {
                var reloaded = new PointMachine();
                reloaded.load(m.save());
                reloaded.tick();
                assertEquals(PointMachine.Phase.STOPPED, reloaded.phase());
                assertEquals(m.stroke(), reloaded.stroke());
                reloaded.feedback(inputs::put);
                assertTrue(inputs.get("失表示"));
                reloaded.command(10);
                tick(reloaded, 30);
                assertEquals(REVERSE, reloaded.proof());
            }
        }
        m.tick();
        assertEquals(REVERSE, m.proof());
        assertFalse(m.locked());
        m.command(4);
        m.tick();
        assertTrue(m.locked());
        m.command(1);
        tick(m, 60);
        assertEquals(REVERSE, m.proof());
        m.command(8);
        m.tick();
        assertFalse(m.locked());
        assertEquals(REVERSE, m.proof());
        m.command(3);
        m.tick();
        assertFalse(m.moving());
        m.singleLock(true);
        m.command(9);
        tick(m, 60);
        assertEquals(REVERSE, m.proof());
    }

    @Test
    void interruptionAtEndDoesNotSkipUnlock() {
        var m = new PointMachine();
        m.command(10);
        tick(m, 2);
        m.disconnect();
        assertFalse(m.motor());
        assertEquals(UNKNOWN, m.proof());
        m.command(10);
        tick(m, PointMachine.UNLOCK_TICKS);
        assertEquals(0, m.stroke());
        m.tick();
        assertEquals(2, m.stroke());
    }

    @Test
    void handOnlyAndDamage() {
        var m = new PointMachine();
        m.command(4);
        m.tick();
        m.crank(true);
        m.command(6);
        for (int i = 0; i < 90; i++) {
            m.turnHandle(true);
            m.tick();
            assertFalse(m.motor());
            if (i == 35) {
                var inputs = new HashMap<String, Boolean>();
                m.feedback(inputs::put);
                assertFalse(inputs.get("转换中"));
                assertTrue(inputs.get("失表示"));
                assertFalse(inputs.get("静止"));
            }
        }
        assertTrue(m.locked());
        assertEquals(REVERSE, m.proof());
        m.crank(false);
        m.runThrough(false);
        m.command(10);
        tick(m, 80);
        assertEquals(UNKNOWN, m.proof());
        assertEquals(NORMAL, m.physical());
        m.repair();
        assertTrue(m.damaged());
        m.crank(true);
        m.repair();
        assertFalse(m.damaged());
        assertEquals(UNKNOWN, m.proof());
    }

    @Test
    void uniqueRouteForEveryEndCombination() {
        for (int count = 1; count <= 4; count++)
            for (int normal = 0; normal <= count; normal++) {
                var exits = new HashSet<Integer>();
                for (int bits = 0; bits < (1 << count); bits++) {
                    var g = group(count);
                    for (int i = 0; i < count; i++) {
                        g[i].command((bits & (1 << i)) == 0 ? 9 : 10);
                        tick(g[i], 60);
                    }
                    int k = SwitchGeometry.open(g, normal);
                    if (k >= 0) assertTrue(exits.add(k));
                }
                assertEquals(count + 1, exits.size());
            }
        assertEquals(-1, SwitchGeometry.open(new PointMachine[] {new PointMachine(), null}, 1));
    }

    @Test
    void offsetNormalAndUnequalChains() {
        for (int count = 1; count <= 4; count++)
            for (int normal = 0; normal <= count; normal++) {
                var g = group(count);
                assertEquals(normal, SwitchGeometry.open(g, normal));
                for (int exit : new int[] {0, count, normal, count, 0, normal}) {
                    for (int i = 0; i < count; i++)
                        g[i].command(
                                (i >= Math.min(normal, exit) && i < Math.max(normal, exit))
                                        ? 10
                                        : 9);
                    for (int tick = 0; tick < 120; tick++) {
                        SwitchGeometry.move(g, normal);
                        for (int j = 0; j < count; j++) {
                            int k = j < normal ? j + 1 : j - 1;
                            if (j == normal || j == normal - 1) continue;
                            int a = g[j].stroke(), b = g[k].stroke();
                            assertTrue(
                                    a < b || (a == b && (a == 0 || a == PointMachine.END)),
                                    count + "/" + normal + " via " + exit + " " + a + "/" + b);
                        }
                    }
                    assertEquals(exit, SwitchGeometry.open(g, normal));
                }
            }
    }

    @Test
    void fourWayOuterCannotBypassInner() {
        for (int normal : new int[] {1, 2}) {
            var g = group(3);
            int outer = normal == 1 ? 2 : 0;
            g[outer].command(10);
            for (int i = 0; i < 70; i++) SwitchGeometry.move(g, normal);
            assertEquals(0, g[outer].stroke());
            g[1].command(10);
            for (int i = 0; i < 65; i++) SwitchGeometry.move(g, normal);
            assertEquals(outer == 0 ? 0 : 3, SwitchGeometry.open(g, normal));
            g[1].command(9);
            for (int i = 0; i < 65; i++) SwitchGeometry.move(g, normal);
            assertEquals(PointMachine.END, g[1].stroke());
        }
    }

    @Test
    void bothSidesAndBlockedInner() {
        for (int outer : new int[] {0, 3}) {
            int inner = outer == 0 ? 1 : 2;
            var g = group(4);
            var a = g[outer];
            var b = g[inner];
            a.command(10);
            b.command(10);
            for (int i = 0; i < 125; i++) {
                if (i == 25) b.command(0);
                if (i == 45) b.command(10);
                if (i == 75) {
                    a.command(9);
                    b.command(9);
                }
                SwitchGeometry.move(g, 2);
                int x = a.stroke(), y = b.stroke();
                assertTrue(x < y || x == y && (x == 0 || x == 80), x + " " + y);
                if (i == 5) {
                    assertEquals(1, x);
                    assertEquals(2, y);
                }
                if (i == 44) {
                    assertEquals(39, x);
                    assertEquals(40, y);
                }
                if (i == 74) assertEquals(outer == 0 ? 0 : 4, SwitchGeometry.open(g, 2));
            }
            assertEquals(2, SwitchGeometry.open(g, 2));
        }
        var g = group(2);
        g[0].command(10);
        g[1].command(10);
        for (int t = 0; t < 55; t++) SwitchGeometry.move(g, 1);
        assertEquals(1, SwitchGeometry.open(g, 1));
        assertEquals(UNKNOWN, g[0].proof());
        assertEquals(UNKNOWN, g[1].proof());
    }

    @Test
    void corruptPhaseInNbtDefaultsSafely() {
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("Phase", "CORRUPT_PHASE");
        tag.putInt("Stroke", 12);
        var m = new PointMachine();
        assertDoesNotThrow(() -> m.load(tag));
        assertEquals(PointMachine.Phase.STOPPED, m.phase());
        assertEquals(12, m.stroke());
    }

    @Test
    void corruptMotorCannotInventEndProof() {
        var m = new PointMachine();
        var tag = m.save();
        m.load(new net.minecraft.nbt.CompoundTag());
        assertEquals(UNKNOWN, m.proof());
        assertEquals(UNKNOWN, m.physical());
        for (int invalid : new int[]{-1, 12, 999}) {
            tag.putInt("Stroke", invalid);
            m.load(tag);
            assertEquals(UNKNOWN, m.proof());
        }
        tag.putInt("Stroke", 0);
        tag.remove("Phase");
        m.load(tag);
        assertEquals(NORMAL, m.physical());
        assertEquals(UNKNOWN, m.proof());
    }

    @Test
    void feedbackReportsTheInstalledPositionAndCommandUnderLock() {
        var machine = new PointMachine();
        machine.reseat(true);
        machine.command(6);
        machine.tick();
        var reversed = machine.contacts();
        assertEquals(REVERSE, reversed.position());
        assertEquals(6, reversed.request());
        assertTrue(reversed.locked());
        var pins = new java.util.HashMap<String, Boolean>();
        reversed.feedback(pins::put);
        assertTrue(pins.get("反位请求"));
        assertTrue(pins.get("反位表示"));
        assertTrue(pins.get("锁闭表示"));
    }
}
