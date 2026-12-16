package cn.kycraft.kuayue.content.tech_tree.data;

import cn.kycraft.kuayue.content.tech_tree.GroupData;
import cn.kycraft.kuayue.content.tech_tree.TechTreeManager;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.data_driven.reload.Decoded;
import cn.kycraft.lattice.registration.data_driven.reload.ReloadHandler;
import cn.kycraft.lattice.registration.data_driven.reload.Reloaded;

import java.util.List;
import java.util.Set;

/**
 * KasugaLibNext {@link ReloadHandler} for tech tree definitions.
 *
 * <p>Registered into {@link cn.kycraft.lattice.registration.data_driven.reload.ReloadHandlerRegistry} so
 * {@link cn.kycraft.lattice.registration.data_driven.reload.ReloadOrchestrator} discovers files under
 * {@code data/<ns>/tech_tree/*.json} (and {@code on_reload} index manifests), deduplicates entries
 * last-wins, registers each surviving {@link GroupData}, and links the graph in {@link #afterReload}.</p>
 */
public final class TechTreeReloadHandler implements ReloadHandler<GroupData> {

    private final TechTreeManager manager;

    public TechTreeReloadHandler(TechTreeManager manager) {
        this.manager = manager;
    }

    @Override
    public String typeName() {
        return TechTreeSchema.FIELD_TECH_TREES;
    }

    @Override
    public String describeFile() {
        return "tech tree file";
    }

    @Override
    public Set<String> globDirectories() {
        return Set.of(TechTreeManager.DIRECTORY);
    }

    @Override
    public void clearBucket() {
        manager.clear();
    }

    @Override
    public Decoded<GroupData> decode(JsonObject root) {
        return TechTreeSchema.decode(root);
    }

    @Override
    public void register(GroupData payload) {
        manager.registerGroup(payload);
    }

    @Override
    public void afterReload(List<Reloaded<GroupData>> registered) {
        manager.rebuildGraph();
    }
}
