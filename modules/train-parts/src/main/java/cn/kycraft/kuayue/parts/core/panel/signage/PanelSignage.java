package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.spi.signage.HostSnapshot;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/** The document and edit revision shared by ordinary panels and panels with a proxy model. */
public final class PanelSignage {
    /** Implemented by the block entity that owns the panel, including its original proxy. */
    public interface Holder {
        /** Returns this entity's persistent signage. */
        PanelSignage signage();
    }

    /** Resource ID of the current document type. */
    public static final String TAG_SIGNAGE_TYPE = "signage_type";
    /** Type-specific document payload shared by world saves and Create. */
    public static final String TAG_DATA = "data";
    private static final String TAG_REVISION = "signage_revision";
    private static final HostSnapshot EMPTY = new HostSnapshot(null, 0L);
    private static Function<CompoundTag, SignageDocument> legacyReader = tag -> null;

    private final BlockEntity owner;
    private HostSnapshot snapshot = EMPTY;

    /** Binds changes to the owning block entity's save and client update lifecycle. */
    public PanelSignage(BlockEntity owner) {
        this.owner = owner;
    }

    /**
     * Installs the update module's reader during common setup. It returns null for blank
     * or unrecognized tags and leaves the caller's NBT untouched.
     */
    public static void registerLegacyReader(Function<CompoundTag, SignageDocument> reader) {
        legacyReader = reader;
    }

    /** Returns the immutable document and the revision used by the editor. */
    public HostSnapshot snapshot() {
        return snapshot;
    }

    /** Sets or clears the document without changing the block state or replacing the host. */
    public void setDocument(@Nullable SignageDocument document) {
        snapshot = new HostSnapshot(document, snapshot.revision() + 1L);
        owner.setChanged();
        if (owner.getLevel() instanceof ServerLevel level) {
            level.getChunkSource().blockChanged(owner.getBlockPos());
        }
    }

    /** Saves only signage fields. A revision also propagates clearing the last document. */
    public void save(CompoundTag tag) {
        SignageDocument document = snapshot.document();
        if (document != null) {
            tag.putString(TAG_SIGNAGE_TYPE, document.typeId().toString());
            tag.put(TAG_DATA, document.data());
        }
        if (snapshot.revision() != 0) {
            tag.putLong(TAG_REVISION, snapshot.revision());
        }
    }

    /** Replaces local data from a saved block entity, a chunk update or a Create update tag. */
    public void load(CompoundTag tag) {
        SignageDocument document = null;
        if (tag.contains(TAG_SIGNAGE_TYPE, CompoundTag.TAG_STRING)) {
            ResourceLocation type = ResourceLocation.tryParse(tag.getString(TAG_SIGNAGE_TYPE));
            if (type != null) {
                document = new SignageDocument(type, tag.getCompound(TAG_DATA));
            }
        } else if (!tag.isEmpty() && !tag.contains(TAG_REVISION)) {
            document = legacyReader.apply(tag);
        }
        long revision = tag.getLong(TAG_REVISION);
        snapshot = document == null && revision == 0 ? EMPTY : new HostSnapshot(document, revision);
    }
}
