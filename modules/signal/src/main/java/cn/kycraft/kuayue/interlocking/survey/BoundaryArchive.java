package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.interlocking.survey.BoundaryLinks.Link;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Only the level store deals with NBT. Rail addresses share the printed drawing codec. */
public final class BoundaryArchive extends SavedData {
    BoundaryArchive() {}

    abstract static class StoredCut extends TrackEdgePoint {
        BoundaryOwner owner;

        @Override
        public void write(CompoundTag tag, HolderLookup.Provider registries, DimensionPalette dimensions) {
            super.write(tag, registries, dimensions);
            writeOwner(tag, owner);
        }

        @Override
        public void read(CompoundTag tag, HolderLookup.Provider registries, boolean migration, DimensionPalette dimensions) {
            super.read(tag, registries, migration, dimensions);
            owner = readOwner(tag);
        }
    }

    /** Save the attachment with the point so it follows graph migration. */
    public static void writeOwner(CompoundTag tag, BoundaryOwner owner) {
        if (owner == null) return;
        tag.putLong("BoundarySign", owner.sign().asLong());
        tag.putUUID("BoundaryBinding", owner.binding());
    }

    /** Older points acquire their ownership from the level index on the first server tick. */
    public static BoundaryOwner readOwner(CompoundTag tag) {
        return tag.contains("BoundarySign", Tag.TAG_LONG) && tag.hasUUID("BoundaryBinding")
                ? new BoundaryOwner(BlockPos.of(tag.getLong("BoundarySign")), tag.getUUID("BoundaryBinding"))
                : null;
    }

    private final ListTag rejected = new ListTag();
    final BoundaryLinks links = new BoundaryLinks(this::setDirty);

    static BoundaryArchive get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(
                        new Factory<>(BoundaryArchive::new, BoundaryArchive::load),
                        "kuayue_signal_boundaries");
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        RailwayNbt.stamp(tag);
        var list = new ListTag();
        for (var owner : links.index.owners())
            for (var link : links.index.targets(owner)) {
                var t = new CompoundTag();
                t.putLong("Owner", owner.asLong());
                t.putUUID("Binding", link.bindingId());
                t.putUUID("Point", link.pointId());
                t.put("Rail", SurveyDocumentCodec.reference(link.rail()));
                t.put("Location", SurveyDocumentCodec.point(link.at()));
                if (!link.owned()) {
                    t.putUUID("Signal", link.installation());
                    if (link.device() != null) t.putLong("Block", link.device().asLong());
                    t.putBoolean("Forward", link.forward());
                    t.putString("Name", link.label());
                }
                list.add(t);
            }
        tag.put("Bindings", list);
        if (!rejected.isEmpty()) tag.put("RejectedBindings", rejected.copy());
        return tag;
    }

    static BoundaryArchive load(CompoundTag tag, HolderLookup.Provider provider) {
        RailwayNbt.check(tag);
        var archive = new BoundaryArchive();
        archive.rejected.addAll(tag.getList("RejectedBindings", Tag.TAG_COMPOUND));
        if (!(tag.get("Bindings") instanceof ListTag bindings)
                || (!bindings.isEmpty() && bindings.getElementType() != Tag.TAG_COMPOUND)) {
            var invalid = new CompoundTag();
            if (tag.contains("Bindings")) invalid.put("Bindings", tag.get("Bindings").copy());
            archive.rejected.add(invalid);
        } else {
            for (var entry : bindings) {
                var t = (CompoundTag) entry;
                try {
                    if (!t.contains("Owner", Tag.TAG_LONG) || !t.hasUUID("Point") || !t.hasUUID("Binding")
                            || !t.contains("Rail", Tag.TAG_COMPOUND) || !t.contains("Location", Tag.TAG_COMPOUND)
                            || t.contains("Signal") && !t.hasUUID("Signal")
                            || !archive.links.index.bind(BlockPos.of(t.getLong("Owner")), readLink(t)))
                        archive.rejected.add(t.copy());
                } catch (RuntimeException badEntry) {
                    archive.rejected.add(t.copy());
                }
            }
        }
        archive.links.damaged = !archive.rejected.isEmpty();
        if (archive.links.damaged)
            org.slf4j.LoggerFactory.getLogger(BoundaryArchive.class)
                    .warn("Invalid survey boundary records retained: {}", archive.rejected.size());
        archive.setDirty(false);
        return archive;
    }

    private static Link readLink(CompoundTag t) {
        boolean signal = t.hasUUID("Signal");
        return new Link(
                t.getUUID("Binding"),
                SurveyDocumentCodec.reference(t.getCompound("Rail")),
                SurveyDocumentCodec.point(t.getCompound("Location")),
                t.getUUID("Point"),
                signal ? t.getUUID("Signal") : null,
                signal && t.contains("Block", Tag.TAG_LONG) ? BlockPos.of(t.getLong("Block")) : null,
                t.getBoolean("Forward"),
                t.getString("Name"));
    }
}
