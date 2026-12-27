package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.DesignApplication.Snapshot;

import net.minecraft.nbt.*;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocumentCodec;

/** Menu view encoding is separate from application state and authoring files. */
final class DesignWorkspaceCodec {
    static Snapshot read(CompoundTag tag) {
        var project =
                tag.contains("Project") ? DesignFiles.workspace(tag.getCompound("Project")) : null;
        if (project != null && tag.contains("Imports")) {
            var sheets =
                    tag.getList("Imports", Tag.TAG_COMPOUND).stream()
                            .map(x -> SurveyDocumentCodec.decode((CompoundTag) x))
                            .toList();
            project = new InterlockingProject(sheets, project.edits);
        }
        return new Snapshot(
                tag.getString("Name"),
                tag.getString("Message"),
                tag.getList("Files", Tag.TAG_STRING).stream().map(Tag::getAsString).toList(),
                project,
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
        if (view.project() != null) tag.put("Project", DesignFiles.encodeProject(view.project()));
        // Candidate pages are ephemeral menu data. Never embed them in the project or a drawing.
        if (view.project() != null
                && view.project().available.size() > view.project().sheets.size()) {
            var imports = new ListTag();
            view.project().available.forEach(s -> imports.add(SurveyDocumentCodec.encode(s)));
            tag.put("Imports", imports);
        }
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
