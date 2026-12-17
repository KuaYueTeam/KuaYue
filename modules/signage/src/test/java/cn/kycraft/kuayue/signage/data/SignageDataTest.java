package cn.kycraft.kuayue.signage.data;

import cn.kycraft.kuayue.signage.handler.SignagePanelHandler;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SignageDataTest {

    @Test
    void laqueredBoardRoundTripAndMirror() {
        LaqueredBoardData data = LaqueredBoardData.createDefault();
        data.setLeftTop("南京");
        data.setLeftBottom("NANJING");
        data.setRightTop("广州");
        data.setRightBottom("GUANGZHOU");
        data.setTrainNumber("T109/110");
        data.setLeftTrainLevel("特");
        data.setRightTrainLevel("快");
        data.setColor(0x0056CC);
        data.setAlpha(0.85f);
        data.setOffsetX(0.25f);
        data.setOffsetY(-0.15f);

        CompoundTag tag = data.toTag();
        assertTrue(LaqueredBoardData.isValidTag(tag));

        LaqueredBoardData restored = LaqueredBoardData.fromTag(tag);
        assertEquals("南京", restored.getLeftTop());
        assertEquals("NANJING", restored.getLeftBottom());
        assertEquals("广州", restored.getRightTop());
        assertEquals("GUANGZHOU", restored.getRightBottom());
        assertEquals("T109/110", restored.getTrainNumber());
        assertEquals("特", restored.getLeftTrainLevel());
        assertEquals("快", restored.getRightTrainLevel());
        assertEquals(0x0056CC, restored.getColor());
        assertEquals(0.85f, restored.getAlpha(), 1e-5f);
        assertEquals(0.25f, restored.getOffsetX(), 1e-5f);
        assertEquals(-0.15f, restored.getOffsetY(), 1e-5f);

        restored.mirrorEndpoints();
        assertEquals("广州", restored.getLeftTop());
        assertEquals("GUANGZHOU", restored.getLeftBottom());
        assertEquals("南京", restored.getRightTop());
        assertEquals("NANJING", restored.getRightBottom());
    }

    @Test
    void laqueredBoardValidationRejectsMalformedTags() {
        CompoundTag unknownField = LaqueredBoardData.createDefault().toTag();
        unknownField.putString("malicious_key", "nope");
        assertFalse(LaqueredBoardData.isValidTag(unknownField));

        CompoundTag badColor = LaqueredBoardData.createDefault().toTag();
        badColor.putInt("color", 0x1FFFFFF);
        assertFalse(LaqueredBoardData.isValidTag(badColor));

        CompoundTag badOffset = LaqueredBoardData.createDefault().toTag();
        badOffset.putFloat("offset_x", Float.NaN);
        assertFalse(LaqueredBoardData.isValidTag(badOffset));

        CompoundTag badAlpha = LaqueredBoardData.createDefault().toTag();
        badAlpha.putFloat("alpha", 1.5f);
        assertFalse(LaqueredBoardData.isValidTag(badAlpha));

        CompoundTag tooLong = LaqueredBoardData.createDefault().toTag();
        tooLong.putString("left_top", "a".repeat(LaqueredBoardData.MAX_STRING_LENGTH + 1));
        assertFalse(LaqueredBoardData.isValidTag(tooLong));
    }

    @Test
    void carriageTypeSignRoundTripAndValidation() {
        CarriageTypeSignData data = CarriageTypeSignData.createDefault();
        data.setField(0, "软卧车");
        data.setField(1, "RUANWOCHE");
        data.setField(2, "RW");
        data.setField(3, "25T");
        data.setField(4, "551234");
        data.setColor(0x072576);
        data.setRevert(true);
        data.setOffsetX(-0.2f);
        data.setOffsetY(0.1f);

        CompoundTag tag = data.toTag();
        assertTrue(CarriageTypeSignData.isValidTag(tag));

        CarriageTypeSignData restored = CarriageTypeSignData.fromTag(tag);
        assertEquals("软卧车", restored.getField(0));
        assertEquals("RW", restored.getField(2));
        assertTrue(restored.isRevert());
        assertEquals(0x072576, restored.getColor());

        CompoundTag badField = tag.copy();
        badField.putString("extra", "bad");
        assertFalse(CarriageTypeSignData.isValidTag(badField));
    }

    @Test
    void simpleSignSpeedAndNumDefaultsAndValidation() {
        CompoundTag speedTag = SimpleSignData.createDefaultSpeed().toTag();
        assertTrue(SimpleSignData.isValidTag(speedTag));
        assertEquals("120 km/h", SimpleSignData.fromTag(speedTag, SimpleSignData.createDefaultSpeed()).getContent());

        CompoundTag numTag = SimpleSignData.createDefaultNum().toTag();
        assertTrue(SimpleSignData.isValidTag(numTag));
        assertEquals("1", SimpleSignData.fromTag(numTag, SimpleSignData.createDefaultNum()).getContent());

        CompoundTag outOfRange = numTag.copy();
        outOfRange.putFloat("offset_y", 99.0f);
        assertFalse(SimpleSignData.isValidTag(outOfRange));
    }

    @Test
    void signageHandlerDispatchesAllTypesAndDocumentCopiesNbt() {
        for (ResourceLocation typeId : new ResourceLocation[]{
                SignageTypes.LAQUERED_BOARD,
                SignageTypes.CARRIAGE_TYPE,
                SignageTypes.SPEED_SIGN,
                SignageTypes.CARRIAGE_NUMBER
        }) {
            CompoundTag defaults = SignagePanelHandler.createDefaultData(typeId, null);
            assertTrue(SignagePanelHandler.isValidData(typeId, defaults), "Defaults should be valid for " + typeId);
            SignageDocument doc = new SignageDocument(typeId, defaults);
            defaults.putString("mutated", "yes");
            assertFalse(doc.data().contains("mutated"), "SignageDocument must defensively copy NBT");
        }
        assertFalse(SignagePanelHandler.isValidData(ResourceLocation.fromNamespaceAndPath("kuayue", "unknown"), new CompoundTag()));
    }

    @Test
    void panelColorPaletteResolvesSeriesDefaults() {
        PanelColorPalette.SeriesDefaults c25g = PanelColorPalette.resolveByPath("panel_bottom_25g");
        assertEquals(PanelColorPalette.COLOR_25G_RED, c25g.color());
        assertEquals("25G", c25g.modelCode());

        PanelColorPalette.SeriesDefaults c25k = PanelColorPalette.resolveByPath("panel_symbol_marshalled_25k");
        assertEquals(PanelColorPalette.COLOR_25K_BLUE, c25k.color());
        assertEquals("25K", c25k.modelCode());

        PanelColorPalette.SeriesDefaults c25t = PanelColorPalette.resolveByPath("panel_bottom_25t");
        assertEquals(PanelColorPalette.COLOR_25T_BLUE, c25t.color());
        assertEquals("25T", c25t.modelCode());

        PanelColorPalette.SeriesDefaults freight = PanelColorPalette.resolveByPath("panel_bottom_c70");
        assertEquals(PanelColorPalette.COLOR_FREIGHT_WHITE, freight.color());
        assertEquals("C70", freight.modelCode());

        PanelColorPalette.SeriesDefaults fallback = PanelColorPalette.resolveByPath("unknown_panel");
        assertEquals(PanelColorPalette.COLOR_25B_YELLOW, fallback.color());
        assertEquals("25B", fallback.modelCode());
    }

    @Test
    void carriageTypeBoundaryAndRevertValidation() {
        CarriageTypeSignData maxValid = CarriageTypeSignData.createDefault();
        maxValid.setField(0, "车".repeat(CarriageTypeSignData.MAX_STRING_LENGTH));
        maxValid.setField(1, "A".repeat(CarriageTypeSignData.MAX_STRING_LENGTH));
        maxValid.setRevert(true);
        CompoundTag validTag = maxValid.toTag();
        assertTrue(CarriageTypeSignData.isValidTag(validTag));
        assertTrue(CarriageTypeSignData.fromTag(validTag).isRevert());

        CompoundTag tooLong = validTag.copy();
        tooLong.putString("data0", "车".repeat(CarriageTypeSignData.MAX_STRING_LENGTH + 1));
        assertFalse(CarriageTypeSignData.isValidTag(tooLong));

        // Cross-type payload must fail validation for mismatched signage type
        CompoundTag laqueredTag = LaqueredBoardData.createDefault().toTag();
        assertFalse(SignagePanelHandler.isValidData(SignageTypes.CARRIAGE_TYPE, laqueredTag));
    }
}
