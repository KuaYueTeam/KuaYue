package cn.kycraft.kuayue.storage;

import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import cn.kycraft.lattice.registration.stages.RegistrationStage;
import cn.kycraft.lattice.registration.stages.RegisterStageContext;
import cn.kycraft.lattice.registration.core.RegisterContext;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.registration.Registry;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class SoftwareRegTest {
    @Test
    void parentSuppliesNamespaceToSoftwareAndItsSingleChildItem() {
        var registry = new Registry("sample");
        var editor = SoftwareReg.of("tools/editor", "Editor", 12, (player, host) -> {})
                .folder("Tools").setParent(registry);
        assertEquals(ResourceLocation.parse("sample:tools/editor"), editor.resolveId());
        assertEquals(ResourceLocation.parse("sample:tools/editor_floppy"), editor.floppy().resolveId());
        assertEquals(1, editor.getChildren().size());
        assertSame(editor, editor.floppy().getParentReg());
        assertNotEquals(SoftwareReg.key(SoftwareReg.builtin("tools/editor")), SoftwareReg.key(editor.resolveId()));
        assertNull(SoftwareReg.find(editor.resolveId()));
    }

    @Test
    void registrationPublishesDescriptorOnlyAtItemStageAndRejectsDuplicateIds() {
        var registry = new Registry("sample");
        var icon = ResourceLocation.parse("sample:icons/trains.png");
        var editor = SoftwareReg.of("trains", "Trains", 7, (player, host) -> {})
                .folder("Tools").icon(icon).retainSession().setParent(registry);
        var id = editor.resolveId();
        editor.register(stage(Registries.BLOCK));
        assertNull(SoftwareReg.find(id));
        editor.register(stage(Registries.ITEM));
        var entry = SoftwareReg.parse(id.toString());
        assertSame(editor.getEntry(), entry);
        assertSame(editor.floppy(), entry.floppy());
        assertEquals(icon, entry.icon());
        assertEquals("Tools", entry.folder());
        assertEquals(7, entry.order());
        assertTrue(entry.retainSession());
        assertTrue(entry.standalone());
        var duplicate = SoftwareReg.suite("trains", "Duplicate").setParent(registry);
        assertThrows(IllegalStateException.class, () -> duplicate.register(stage(Registries.ITEM)));
        assertSame(entry, SoftwareReg.require(id));
    }

    private static RegisterContext<?> stage(ResourceKey<?> registry) {
        return new RegisterContext<>(RegistrationStage.REGISTER_EVENT, new RegisterStageContext(null) {
            @Override public ResourceKey<?> getRegistryKey() { return registry; }
        });
    }

    @Test
    void undeclaredOrUnqualifiedProgramCannotBeLaunched() {
        for (String wire : java.util.List.of("editor", "unknown:editor", "SCANNER", "", "a:b:c"))
            assertThrows(IllegalArgumentException.class, () -> SoftwareReg.parse(wire));
    }
}
