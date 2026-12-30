package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;
import net.minecraft.nbt.*;

/** Inspect actual NBT values, including UUID int arrays, independently of wire encoding. */
final class DrawingFields {
    static String definition(CompoundTag print) {
        return values(RelayPlanCodec.readDefinitionTag(print.getByteArray("Definition")));
    }

    static String edits(byte[] bytes) { return values(RailwayNbt.read(bytes)); }

    static String values(Tag root) {
        var result = new StringBuilder();
        visit(root, result);
        return result.toString();
    }

    private static void visit(Tag tag, StringBuilder result) {
        if (tag instanceof CompoundTag record) {
            for (String key : record.getAllKeys()) {
                result.append(StringTag.quoteAndEscape(key)).append(' ');
                visit(record.get(key),result);
            }
        } else if (tag instanceof ListTag list) {
            for (var item : list) visit(item,result);
        } else if (tag instanceof IntArrayTag ints && ints.size() == 4) {
            result.append(NbtUtils.loadUUID(ints)).append(' ');
        } else if (tag instanceof StringTag text) {
            result.append(text).append(' ');
        }
    }
}
