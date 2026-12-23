package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.survey.BoundaryLinks.Link;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Only the level store deals with NBT. Rail addresses share the printed drawing codec. */
final class BoundaryArchive extends SavedData {
    final BoundaryLinks links = new BoundaryLinks(this::setDirty);

    static BoundaryArchive get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(
                        new Factory<>(BoundaryArchive::new, BoundaryArchive::load),
                        "kuayue_signal_boundaries");
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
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
        return tag;
    }

    static BoundaryArchive load(CompoundTag tag, HolderLookup.Provider provider) {
        var archive = new BoundaryArchive();
        for (var entry : tag.getList("Bindings", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) entry;
            boolean signal = t.hasUUID("Signal");
            BlockPos device =
                    signal && t.contains("Block", Tag.TAG_LONG)
                            ? BlockPos.of(t.getLong("Block"))
                            : null;
            archive.links.index.bind(
                    BlockPos.of(t.getLong("Owner")),
                    new Link(
                            t.getUUID("Binding"),
                            SurveyDocumentCodec.reference(t.getCompound("Rail")),
                            SurveyDocumentCodec.point(t.getCompound("Location")),
                            t.getUUID("Point"),
                            signal ? t.getUUID("Signal") : null,
                            device,
                            t.getBoolean("Forward"),
                            t.getString("Name")));
        }
        archive.setDirty(false);
        return archive;
    }
}
