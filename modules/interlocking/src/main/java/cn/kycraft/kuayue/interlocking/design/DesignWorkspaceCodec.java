package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.DesignApplication.Snapshot;

import net.minecraft.nbt.*;

/** Menu view encoding is separate from application state and authoring files. */
final class DesignWorkspaceCodec {
    static Snapshot read(CompoundTag tag) {
        return new Snapshot(
                tag.getString("Name"),
                tag.getString("Message"),
                tag.getList("Files", Tag.TAG_STRING).stream().map(Tag::getAsString).toList(),
                tag.contains("Project") ? DesignFiles.decode(tag.getCompound("Project")) : null,
                tag.getBoolean("Imported"),
                tag.getBoolean("Error"),
                tag.getBoolean("Update"),
                tag.getBoolean("Saved"),
                tag.getBoolean("Applied"),
                tag.getBoolean("Cancelled"),
                tag.contains("Library")
                        ? TemplateLibrary.decode(
                                tag.getByteArray("Library"), TemplateLibrary.Catalog.class)
                        : null,
                tag.getBoolean("Stored"));
    }

    static CompoundTag write(Snapshot view) {
        var tag = new CompoundTag();
        tag.putString("Name", view.name());
        tag.putString("Message", view.message());
        var files = new ListTag();
        view.files().forEach(name -> files.add(StringTag.valueOf(name)));
        tag.put("Files", files);
        if (view.project() != null) tag.put("Project", DesignFiles.encode(view.project()));
        if (view.catalog() != null)
            tag.putByteArray("Library", TemplateLibrary.encode(view.catalog()));
        tag.putBoolean("Imported", view.imported());
        tag.putBoolean("Error", view.error());
        tag.putBoolean("Update", view.update());
        tag.putBoolean("Saved", view.saved());
        tag.putBoolean("Applied", view.applied());
        tag.putBoolean("Cancelled", view.cancelled());
        tag.putBoolean("Stored", view.stored());
        return tag;
    }
}
