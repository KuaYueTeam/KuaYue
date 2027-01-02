package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.EndWeight;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EndWeightOverlayHandlerTest {
    @Test
    void hoverItemsAreWrenchCounterweightsAndBothWires() {
        assertTrue(EndWeightOverlayHandler.isWeightUnitItem(ResourceLocation.parse("kuayue:weight_unit")));
        assertTrue(EndWeightOverlayHandler.isWeightUnitItem(ResourceLocation.parse("kuayue:weight_unit_steel")));
        assertFalse(EndWeightOverlayHandler.isWeightUnitItem(ResourceLocation.parse("kuayue:overhead_line_end_weight")));
        assertFalse(EndWeightOverlayHandler.isWeightUnitItem(ResourceLocation.parse("create:weight_unit")));
        assertFalse(EndWeightOverlayHandler.isWeightUnitItem(null));

        assertTrue(EndWeightOverlayHandler.isWireItem(ResourceLocation.parse("kuayue:overhead_line_wire")));
        assertTrue(EndWeightOverlayHandler.isWireItem(ResourceLocation.parse("kuayue:electronic_wire")));
        assertTrue(EndWeightOverlayHandler.isWireItem(ResourceLocation.parse("kuayue:steel_string")));
        assertFalse(EndWeightOverlayHandler.isWireItem(ResourceLocation.parse("kuayue:overhead_line_end_weight")));
        assertFalse(EndWeightOverlayHandler.isWireItem(ResourceLocation.parse("create:electronic_wire")));
        assertFalse(EndWeightOverlayHandler.isWireItem(null));

        assertTrue(EndWeightOverlayHandler.isHudItemId(ResourceLocation.parse("kuayue:weight_unit")));
        assertTrue(EndWeightOverlayHandler.isHudItemId(ResourceLocation.parse("kuayue:weight_unit_steel")));
        assertTrue(EndWeightOverlayHandler.isHudItemId(ResourceLocation.parse("kuayue:overhead_line_wire")));
        assertTrue(EndWeightOverlayHandler.isHudItemId(ResourceLocation.parse("kuayue:electronic_wire")));
        assertTrue(EndWeightOverlayHandler.isHudItemId(ResourceLocation.parse("kuayue:steel_string")));
        assertFalse(EndWeightOverlayHandler.isHudItemId(ResourceLocation.parse("kuayue:overhead_line_end_weight")));
        assertFalse(EndWeightOverlayHandler.isHudItemId(ResourceLocation.parse("minecraft:stick")));
        assertFalse(EndWeightOverlayHandler.isHudItemId(null));
    }

    @Test
    void triggersAcceptWrenchBothCounterweightsAndBothWireItems() {
        assertTrue(EndWeightOverlayHandler.triggers(com.simibubi.create.AllItems.WRENCH.asStack()));
        for (String id : List.of("kuayue:weight_unit", "kuayue:weight_unit_steel",
                "kuayue:overhead_line_wire", "kuayue:electronic_wire", "kuayue:steel_string")) {
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            assertTrue(EndWeightOverlayHandler.triggers(new net.minecraft.world.item.ItemStack(item)), id);
        }
        for (String id : List.of("minecraft:stick", "kuayue:overhead_line_end_weight",
                "kuayue:overhead_line_support_a1")) {
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            assertFalse(EndWeightOverlayHandler.triggers(new net.minecraft.world.item.ItemStack(item)), id);
        }
        assertFalse(EndWeightOverlayHandler.triggers(net.minecraft.world.item.ItemStack.EMPTY));
    }

    @Test
    void rowOneUsesContactWireAndRowTwoUsesMessengerWire() {
        assertEquals(ResourceLocation.parse("kuayue:electronic_wire"),
                EndWeightOverlayHandler.wireIconId(0));
        assertEquals(ResourceLocation.parse("kuayue:overhead_line_wire"),
                EndWeightOverlayHandler.wireIconId(1));
        assertEquals(ResourceLocation.parse("kuayue:electronic_wire"),
                EndWeightOverlayHandler.wireIconId(0, OverheadLineWireKind.ELECTRONIC_WIRE));
        assertEquals(ResourceLocation.parse("kuayue:overhead_line_wire"),
                EndWeightOverlayHandler.wireIconId(1, OverheadLineWireKind.OVERHEAD_LINE_WIRE));
        assertEquals(ResourceLocation.parse("kuayue:steel_string"),
                EndWeightOverlayHandler.wireIconId(0, OverheadLineWireKind.STEEL_STRING));
        assertEquals(ResourceLocation.parse("kuayue:steel_string"),
                EndWeightOverlayHandler.wireIconId(1, OverheadLineWireKind.STEEL_STRING));
    }

    @Test
    void weightIconUsesActualMaterialAndDefaultsToStoneWhenEmpty() {
        assertEquals(ResourceLocation.parse("kuayue:weight_unit"),
                EndWeightOverlayHandler.weightIconId(false, 4));
        assertEquals(ResourceLocation.parse("kuayue:weight_unit_steel"),
                EndWeightOverlayHandler.weightIconId(true, 4));
        assertEquals(ResourceLocation.parse("kuayue:weight_unit"),
                EndWeightOverlayHandler.weightIconId(true, 0));
        assertEquals(ResourceLocation.parse("kuayue:weight_unit"),
                EndWeightOverlayHandler.weightIconId(false, 0));
    }

    @Test
    void disconnectedRowShowsOnlyNotConnected() {
        var row = new EndWeightOverlayHandler.Row(0, false, false, 0);
        assertEquals("    ", EndWeightOverlayHandler.indent(row));
        var contents = (TranslatableContents) EndWeightOverlayHandler.rowText(row).getContents();
        assertEquals("gui.kuayue.end_weight_overlay.disconnected", contents.getKey());
        assertEquals(0, contents.getArgs().length);
    }

    @Test
    void connectedRowShowsCountIncludingZero() {
        var zero = new EndWeightOverlayHandler.Row(1, true, false, 0);
        assertEquals("        ", EndWeightOverlayHandler.indent(zero));
        var contents = (TranslatableContents) EndWeightOverlayHandler.rowText(zero).getContents();
        assertEquals("gui.kuayue.end_weight_overlay.count", contents.getKey());
        assertEquals(1, contents.getArgs().length);
        assertEquals("0", String.valueOf(contents.getArgs()[0]));

        var steel = new EndWeightOverlayHandler.Row(0, true, true, 7);
        contents = (TranslatableContents) EndWeightOverlayHandler.rowText(steel).getContents();
        assertEquals("7", String.valueOf(contents.getArgs()[0]));
        assertTrue(EndWeightOverlayHandler.line(steel).getString().startsWith("        "));
        assertTrue(EndWeightOverlayHandler.line(zero).getString().startsWith("        "));
    }

    @Test
    void rowsMirrorBothSyncedGroups() {
        EndWeight weight = new EndWeight();
        weight.groups[0].connected = true;
        weight.groups[0].steel = true;
        weight.groups[0].count = 3;
        weight.groups[1].connected = false;
        weight.groups[1].count = 2;
        List<EndWeightOverlayHandler.Row> rows = EndWeightOverlayHandler.rows(weight);
        assertEquals(new EndWeightOverlayHandler.Row(0, true, true, 3), rows.get(0));
        assertEquals(new EndWeightOverlayHandler.Row(1, false, false, 2), rows.get(1));
    }

    @Test
    void aimScaleTargetsOnlyThePointedSide() {
        assertEquals(1f, EndWeightOverlayHandler.aimScaleTarget(0, -1));
        assertEquals(1f, EndWeightOverlayHandler.aimScaleTarget(1, -1));
        assertEquals(EndWeightOverlayHandler.AIM_SCALE, EndWeightOverlayHandler.aimScaleTarget(0, 0));
        assertEquals(1f, EndWeightOverlayHandler.aimScaleTarget(1, 0));
        assertEquals(1f, EndWeightOverlayHandler.aimScaleTarget(0, 1));
        assertEquals(EndWeightOverlayHandler.AIM_SCALE, EndWeightOverlayHandler.aimScaleTarget(1, 1));
        assertTrue(EndWeightOverlayHandler.AIM_SCALE >= 1.25f && EndWeightOverlayHandler.AIM_SCALE <= 1.5f);
    }

    @Test
    void aimResolutionFallsBackToNearestOutletAndIgnoresTies() {
        Vec3 contact = new Vec3(0, 0, -0.375);
        Vec3 messenger = new Vec3(0, 0, 0.375);
        assertEquals(0, EndWeightOverlayHandler.resolveAimedGroup(new Vec3(0.1, 0.2, -0.35), contact, messenger));
        assertEquals(1, EndWeightOverlayHandler.resolveAimedGroup(new Vec3(0.1, 0.2, 0.35), contact, messenger));
        assertEquals(-1, EndWeightOverlayHandler.resolveAimedGroup(new Vec3(0, 0, 0), contact, messenger));
        assertEquals(-1, EndWeightOverlayHandler.resolveAimedGroup(new Vec3(0, 3, 0), contact, messenger));
    }

    @Test
    void animatedScaleApproachesTargetAndReturnsToRest() {
        assertEquals(1f, EndWeightOverlayHandler.approachScale(1f, 1.35f, 0f), 1e-6f);
        float value = 1f;
        float previous = value;
        for (int i = 0; i < 120; i++) {
            value = EndWeightOverlayHandler.approachScale(value, 1.35f, 0.5f);
            assertTrue(value >= previous && value <= 1.35f);
            previous = value;
        }
        assertEquals(1.35f, value, 0.01f);
        value = EndWeightOverlayHandler.approachScale(value, 1f, 0.5f);
        assertTrue(value < 1.35f && value > 1f);
        value = 1f;
        for (int i = 0; i < 200; i++) value = EndWeightOverlayHandler.approachScale(value, 1f, 0.5f);
        assertEquals(1f, value, 0.01f);
    }

    @Test
    void centeredScalingKeepsIconCenterFixed() {
        assertEquals(10f, EndWeightOverlayHandler.centered(10f, 1f, 16f), 1e-6f);
        assertEquals(10f - 2.8f, EndWeightOverlayHandler.centered(10f, 1.35f, 16f), 1e-4f);
    }

    @Test
    void extremeOverlayVerticalOffsetsShareOneClampedLayoutOrigin() {
        int height = 240;
        int center = height / 2;
        assertEquals(center + 20, EndWeightOverlayHandler.layoutOriginY(center + 20, height, 2),
                "an in-screen offset stays unchanged");
        int top = EndWeightOverlayHandler.layoutOriginY(center - 1000, height, 2);
        assertEquals(18, top, "top icon envelope starts at y=0");
        int bottom = EndWeightOverlayHandler.layoutOriginY(center + 1000, height, 2);
        assertEquals(height - 26 + 12, bottom, "bottom icon envelope stops at the screen edge");
        assertTrue(top >= 18 && top <= bottom);
    }
}
