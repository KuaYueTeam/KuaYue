package cn.kycraft.kuayue.parts.locomotives;

import cn.kycraft.kuayue.parts.core.panel.SingleArmPantographBlock;
import cn.kycraft.kuayue.parts.core.panel.company.CompanyTrainPanel;
import cn.kycraft.kuayue.parts.core.panel.door.TrainDoorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LocomotiveSchematicTest {
    @Test
    void bundledDoorsUseRegisteredEntitiesAndPanelsGenerateTheirOwnCompanions() throws IOException {
        checkDoors("df", "df11", "df11", 4);
        checkDoors("df", "df11g", "df11g", 6);
        checkDoors("df", "df21", "df21_early", 6);
        checkDoors("df", "df21", "df21_modern", 4);
        checkDoors("hxd", "hxd3d", "hxd3d", 4);
        checkDoors("ss", "ss3", "ss3", 4);
        checkDoors("ss", "ss8", "ss8", 4);
    }

    private static void checkDoors(String pack, String parcel, String name, int expected) throws IOException {
        String path = "/kuayue-packs/kuayue-preset-" + pack + "/parcels/" + parcel
                + "/assets/kuayue/schematic/" + name + ".nbt";
        CompoundTag schematic;
        try (InputStream input = LocomotiveSchematicTest.class.getResourceAsStream(path)) {
            assertNotNull(input, path);
            schematic = NbtIo.readCompressed(input, NbtAccounter.create(4L << 20));
        }
        Set<BlockPos> occupied = new HashSet<>();
        Set<BlockPos> doors = new HashSet<>();
        // Previews reject unavailable blocks, even for unused entries in the palette.
        ListTag palette = schematic.getList("palette", Tag.TAG_COMPOUND);
        BlockState[] states = new BlockState[palette.size()];
        for (int index = 0; index < palette.size(); index++) {
            CompoundTag variant = palette.getCompound(index);
            ResourceLocation id = ResourceLocation.parse(variant.getString("Name"));
            assertTrue(BuiltInRegistries.BLOCK.containsKey(id), name + " " + id);
            states[index] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), variant);
        }
        for (Tag tag : schematic.getList("blocks", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) tag;
            ListTag xyz = entry.getList("pos", Tag.TAG_INT);
            BlockPos pos = new BlockPos(xyz.getInt(0), xyz.getInt(1), xyz.getInt(2));
            occupied.add(pos);
            BlockState state = states[entry.getInt("state")];
            if (state.getBlock() instanceof SingleArmPantographBlock) {
                assertFalse(entry.contains("nbt"), name + " obsolete pantograph entity at " + pos);
            }
            // Replacing an auto-generated companion during structure placement removes its parent.
            assertFalse(state.getBlock() instanceof CompanyTrainPanel, name + " " + pos);
            if (!(state.getBlock() instanceof TrainDoorBlock door)) continue;
            doors.add(pos);
            BlockEntity entity = door.newBlockEntity(pos, state);
            assertNotNull(entity, name + " " + pos);
            assertEquals(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType()).toString(),
                    entry.getCompound("nbt").getString("id"), name + " " + pos);
        }
        assertEquals(expected, doors.size(), name);
        // Even a recorded air block can overwrite the generated upper half.
        for (BlockPos door : doors) {
            assertFalse(occupied.contains(door.above()), name + " " + door);
        }
    }
}
