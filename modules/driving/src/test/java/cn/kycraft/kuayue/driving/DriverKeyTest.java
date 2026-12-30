package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class DriverKeyTest {
    @Test void duplicateClicksAndSecondCabCannotConsumeAKey() {
        var desk = new CabState();
        assertTrue(desk.acceptsKey(true, false));
        assertFalse(desk.acceptsKey(true, true));
        assertFalse(desk.acceptsKey(false, false));
        desk.key = new CompoundTag();
        desk.key.putString("id", "kuayue:driver_key");
        desk.key.putInt("count", 1);
        assertFalse(desk.acceptsKey(true, false));
        assertTrue(desk.acceptsKey(false, false));
        var state = CabPersistence.read(CabPersistence.write(desk));
        assertEquals(desk.key, state.key);
        assertNotSame(desk.key, state.key);
        state.key = null;
        assertFalse(CabPersistence.read(CabPersistence.write(state)).keyed());
    }

    @Test void theFaultLampDoesNotDiscardTheUnderlyingSignalOrPosition() {
        var route = LkjRouteView.empty();
        var fault = route.withFault("机车控制器故障！");
        assertEquals("FAULT", fault.status());
        assertEquals("机车控制器故障！", fault.inputError());
        assertEquals(route.signalType(), fault.signalType());
        assertEquals(route.kilometre(), fault.kilometre());
        assertTrue(route.inputError().isEmpty());
    }
}
