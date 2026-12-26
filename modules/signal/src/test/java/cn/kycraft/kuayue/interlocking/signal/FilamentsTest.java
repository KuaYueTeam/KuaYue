package cn.kycraft.kuayue.interlocking.signal;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.Filaments.Fault;

import org.junit.jupiter.api.Test;

class FilamentsTest {
    @Test
    void saveReloadAndRefit() {
        var original = new Filaments();
        original.set("U2", Fault.MAIN);
        original.set("H", Fault.SPARE);
        original.set("B", Fault.BOTH);
        var restored = new Filaments();
        restored.load(original.save());
        assertTrue(restored.get("U2").mainBroken());
        assertTrue(restored.get("U2").available());
        assertFalse(restored.get("H").mainBroken());
        assertTrue(restored.get("H").available());
        assertFalse(restored.get("B").available());
        restored.retain(SignalConfiguration.Preset.EXIT.configuration());
        assertEquals(Fault.NORMAL, restored.get("U2"));
        assertEquals(Fault.SPARE, restored.get("H"));
        restored.set("H", Fault.NORMAL);
        assertTrue(restored.save().isEmpty());
    }

    @Test
    void corruptFaultIsUnavailableUntilRepaired() {
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("U2", "NOT_A_FAULT");
        tag.putString("H", "MAIN");
        var filaments = new Filaments();
        assertDoesNotThrow(() -> filaments.load(tag));
        assertFalse(filaments.get("U2").available());
        assertEquals(tag, filaments.save());
        filaments.set("U2", Fault.NORMAL);
        assertFalse(filaments.save().contains("U2"));
        assertEquals(Fault.MAIN, filaments.get("H"));
    }
}
