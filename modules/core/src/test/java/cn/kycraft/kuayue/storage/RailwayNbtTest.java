package cn.kycraft.kuayue.storage;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

class RailwayNbtTest {
    @Test
    void schemaRequiresAnExactIntegerEvenForNumericallyEqualTags() {
        var tag = new net.minecraft.nbt.CompoundTag();
        assertFalse(RailwayNbt.isVersion(tag, 0));
        for (var value : List.of(net.minecraft.nbt.DoubleTag.valueOf(9.5),
                net.minecraft.nbt.DoubleTag.valueOf(9), net.minecraft.nbt.LongTag.valueOf(9),
                net.minecraft.nbt.StringTag.valueOf("9"), net.minecraft.nbt.IntTag.valueOf(8))) {
            tag.put("SchemaVersion", value);
            assertFalse(RailwayNbt.isVersion(tag, 9));
        }
        tag.putInt("SchemaVersion", 9);
        assertTrue(RailwayNbt.isVersion(tag, 9));
    }

    record Contact(String name, boolean state, long tick, double value) {}
    record Drawing(Map<Integer, Contact> ports, Map<UUID,String> owners, List<String> notes) {}

    @Test
    void preservesOrderedContactsIdentityAndExactFieldTypesAcrossBinaryRoundTrip() {
        var ports = new LinkedHashMap<Integer,Contact>();
        for (int i : List.of(17,2,11,1)) ports.put(i,new Contact("接点" + i, i == 11, Long.MAX_VALUE - i, i + .125));
        var source = new Drawing(ports,Map.of(UUID.randomUUID(),"清河"),List.of("短", "字".repeat(24000)));
        var bytes = RailwayNbt.encode("drawing",source);
        var tag = RailwayNbt.read(bytes);
        assertEquals(1,tag.getInt("SchemaVersion"));
        var first = tag.getCompound("Data").getList("ports",Tag.TAG_COMPOUND).getCompound(0).getCompound("value");
        assertTrue(first.contains("state",Tag.TAG_BYTE));
        assertTrue(first.contains("tick",Tag.TAG_LONG));
        assertTrue(first.contains("value",Tag.TAG_DOUBLE));
        var restored = RailwayNbt.decode(bytes,"drawing",Drawing.class);
        assertEquals(source,restored);
        assertEquals(List.of(17,2,11,1),List.copyOf(restored.ports().keySet()));
        assertArrayEquals(bytes,RailwayNbt.encode("drawing",restored));
        assertThrows(IllegalArgumentException.class,() -> RailwayNbt.decode(bytes,"other",Drawing.class));
        assertThrows(IllegalArgumentException.class,() -> RailwayNbt.read(Arrays.copyOf(bytes,bytes.length - 1)));
        assertThrows(IllegalArgumentException.class,() -> RailwayNbt.read(Arrays.copyOf(bytes,bytes.length + 1)));
        tag.remove("SchemaVersion");
        assertThrows(IllegalArgumentException.class,() -> RailwayNbt.decode(tag,"drawing",Drawing.class));
        tag.putInt("SchemaVersion",2);
        assertThrows(IllegalArgumentException.class,() -> RailwayNbt.decode(tag,"drawing",Drawing.class));
    }
}
