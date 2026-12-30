package cn.kycraft.kuayue.content.creative_tab.client;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Persistent client-side list of favorite train pages shown in the creative tab catalog's
 * sidebar. Favorites are stored as {@code packId<TAB>parcelId} lines below
 * {@code kuayue/creative_tab_favorites.txt} in the game directory and are capped to the number
 * of slots available in the catalog sidebar.
 */
final class CatalogFavorites {

    /** Maximum number of favorites that fit in the catalog sidebar. */
    static final int MAX_FAVORITES = 8;

    private static final Logger LOGGER = LoggerFactory.getLogger(CatalogFavorites.class);
    private static final LinkedHashSet<Key> FAVORITES = new LinkedHashSet<>();
    private static boolean loaded;

    private CatalogFavorites() {
    }

    /**
     * One favorited page, identified by its owning pack and parcel.
     *
     * @param packId   pack ID of the page's section
     * @param parcelId parcel ID of the page
     */
    record Key(String packId, String parcelId) {
    }

    /** Returns a snapshot of the favorited pages in favorite order. */
    static List<Key> favorites() {
        load();
        return List.copyOf(FAVORITES);
    }

    /** Returns whether the given page is currently favorited. */
    static boolean isFavorite(String packId, String parcelId) {
        load();
        return FAVORITES.contains(new Key(packId, parcelId));
    }

    /**
     * Toggles the favorite state of the given page and persists the change. Adding a page when
     * all sidebar slots are already used is ignored.
     */
    static void toggle(String packId, String parcelId) {
        load();
        Key key = new Key(packId, parcelId);
        if (!FAVORITES.remove(key)) {
            if (FAVORITES.size() >= MAX_FAVORITES) {
                return;
            }
            FAVORITES.add(key);
        }
        save();
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path file = file();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int tab = line.indexOf('\t');
                if (tab <= 0 || tab >= line.length() - 1) {
                    continue;
                }
                String packId = line.substring(0, tab);
                String parcelId = line.substring(tab + 1);
                if (FAVORITES.size() >= MAX_FAVORITES) {
                    break;
                }
                FAVORITES.add(new Key(packId, parcelId));
            }
        } catch (IOException failure) {
            LOGGER.warn("Unable to read creative tab favorites from {}", file, failure);
        }
    }

    private static void save() {
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            StringBuilder content = new StringBuilder();
            for (Key key : FAVORITES) {
                content.append(key.packId())
                        .append('\t')
                        .append(key.parcelId())
                        .append('\n');
            }
            Files.writeString(file, content, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            LOGGER.warn("Unable to save creative tab favorites to {}", file, failure);
        }
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath()
                .resolve("kuayue")
                .resolve("creative_tab_favorites.txt");
    }
}
