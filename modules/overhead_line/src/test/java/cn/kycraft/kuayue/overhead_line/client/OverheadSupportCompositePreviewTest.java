package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustments;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportCompositePreviewTest {
    @Test
    void armPlacementsFollowEachHangerEditAndLateralOffset() {
        var point = new Vector3f(.3f, .4f, -.2f);
        var leftEdit = new OverheadSupportAdjustment(.1f, .2f, .03f, -.04f, .25f, -.1f, .2f, 30f);
        var rightEdit = new OverheadSupportAdjustment(-.1f, .1f, .02f, .05f, -.2f, .15f, -.1f, -20f);
        var pair = new OverheadSupportAdjustments(leftEdit, rightEdit);
        var zero = new OverheadSupportAdjustments(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.ZERO);
        for (var type : OverheadSupportType.compositeTypes()) {
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
                var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, facing);
                int stateYaw = block.modelYaw(state);
                try (var leftSource = new OverheadSupportPreviewSource(type, state, 0);
                     var rightSource = new OverheadSupportPreviewSource(type, state, 1)) {
                    assertEquals(2, type.armCount());
                    leftSource.setAdjustments(pair);
                    rightSource.setAdjustments(pair);
                    assertEquals(leftSource.initialYaw(1f + (float) Math.PI),
                            rightSource.initialYaw(1f + (float) Math.PI));
                    for (int arm = 0; arm < 2; arm++) {
                        var expected = new Matrix4f().translation(-.5f, 0, -.5f)
                                .mul(OverheadSupportPose.placement(stateYaw, pair.arm(arm),
                                        type.arm(arm).lateralOffset()));
                        var actual = (arm == 0 ? leftSource : rightSource).armPlacement(arm);
                        var expectedPoint = expected.transformPosition(new Vector3f(point));
                        var actualPoint = actual.transformPosition(new Vector3f(point));
                        assertEquals(0, expectedPoint.distance(actualPoint), 1e-6f,
                                type + " " + facing + " arm " + arm + " placement");
                    }
                    assertEquals(leftSource.armPlacement(0).transformPosition(new Vector3f(point)),
                            leftSource.previewPlacement().transformPosition(new Vector3f(point)));
                    assertEquals(rightSource.armPlacement(1).transformPosition(new Vector3f(point)),
                            rightSource.previewPlacement().transformPosition(new Vector3f(point)));

                    // Editing only the left arm moves the left preview root and leaves the right root fixed.
                    var rightBefore = rightSource.armPlacement(1).transformPosition(new Vector3f(point));
                    var leftBefore = leftSource.armPlacement(0).transformPosition(new Vector3f(point));
                    var leftOnly = new OverheadSupportAdjustments(
                            new OverheadSupportAdjustment(.1f, .2f, .03f, -.04f, .5f, -.1f, .2f, 30f),
                            OverheadSupportAdjustment.ZERO);
                    leftSource.setAdjustments(leftOnly);
                    assertTrue(leftSource.armPlacement(0).transformPosition(new Vector3f(point))
                            .distance(leftBefore) > .1f);
                    assertEquals(rightBefore, rightSource.armPlacement(1).transformPosition(new Vector3f(point)));

                    // Zero defaults still place the two hangers symmetrically around the block center.
                    leftSource.setAdjustments(zero);
                    var leftZero = leftSource.armPlacement(0).transformPosition(new Vector3f(0, 0, 0));
                    var rightZero = rightSource.armPlacement(1).transformPosition(new Vector3f(0, 0, 0));
                    assertTrue(leftZero.distance(rightZero) > .5f);
                }
            }
        }
    }

    @Test
    void previewOverlayAndCompositeQuadsEmitVisibleVertexAlpha() {
        // The panel quad must emit full white base colors; integer setColor(1, 1, 1, 1) means 1/255 alpha
        // and the position_tex_color fragment shader discards the whole panel below alpha 0.1.
        byte[] overlay = buildQuadBytes(DefaultVertexFormat.POSITION_TEX_COLOR,
                buffer -> CompositeSupportPreview.addOverlayQuad(buffer, new Matrix4f(), 4f, 12f, 120f, 90f));
        assertVertexColorBytes(overlay, DefaultVertexFormat.POSITION_TEX_COLOR, 1f);

        float inactiveOpacity = CompositeSupportPreview.layers(0, .35f).get(1).opacity();
        byte[] composite = buildQuadBytes(DefaultVertexFormat.POSITION_TEX_COLOR,
                buffer -> CompositeSupportPreview.addCompositeQuad(buffer, new Matrix4f(), inactiveOpacity));
        assertVertexColorBytes(composite, DefaultVertexFormat.POSITION_TEX_COLOR, inactiveOpacity);
    }

    private static byte[] buildQuadBytes(com.mojang.blaze3d.vertex.VertexFormat format,
                                         java.util.function.Consumer<BufferBuilder> emit) {
        try (var backing = new ByteBufferBuilder(256)) {
            var builder = new BufferBuilder(backing, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, format);
            emit.accept(builder);
            try (MeshData mesh = builder.buildOrThrow()) {
                var source = mesh.vertexBuffer().duplicate();
                byte[] bytes = new byte[source.remaining()];
                source.get(bytes);
                assertEquals(4, mesh.drawState().vertexCount());
                assertEquals(4 * format.getVertexSize(), bytes.length);
                return bytes;
            }
        }
    }

    private static void assertVertexColorBytes(byte[] mesh, com.mojang.blaze3d.vertex.VertexFormat format,
                                               float expectedAlpha) {
        int stride = format.getVertexSize();
        int colorOffset = format.getOffset(VertexFormatElement.COLOR);
        assertTrue(colorOffset >= 0, "mesh format must carry vertex color");
        int expected = (int) (expectedAlpha * 255f);
        for (int vertex = 0; vertex < 4; vertex++) {
            int base = vertex * stride + colorOffset;
            for (int channel = 0; channel < 4; channel++) {
                assertEquals(expected, mesh[base + channel] & 255,
                        "vertex " + vertex + " color channel " + channel);
            }
        }
    }

    @Test
    void compositePassesDrawOpaqueActiveBeforeSharedDepthFadedInactive() {
        assertEquals(List.of(
                        new CompositeSupportPreview.Layer(0, false, 1f),
                        new CompositeSupportPreview.Layer(1, true, .35f)),
                CompositeSupportPreview.layers(0, .35f));
        assertEquals(List.of(
                        new CompositeSupportPreview.Layer(1, false, 1f),
                        new CompositeSupportPreview.Layer(0, true, .35f)),
                CompositeSupportPreview.layers(1, .35f));
        assertThrows(IllegalArgumentException.class, () -> CompositeSupportPreview.layers(2, .35f));
        assertThrows(IllegalArgumentException.class, () -> CompositeSupportPreview.layers(0, 0f));
        assertThrows(IllegalArgumentException.class, () -> CompositeSupportPreview.layers(0, 1.1f));
        assertEquals(0x68C586, WirePlacementBoxRenderer.GREEN_COLOR,
                "world connectable marker reuses the editor glue-box green");
        assertNotEquals(WirePlacementBoxRenderer.GREEN_COLOR, WirePlacementBoxRenderer.RED_COLOR);
        assertNotEquals(WirePlacementBoxRenderer.YELLOW_COLOR, WirePlacementBoxRenderer.RED_COLOR);
    }

    @Test
    void filteredSourceAcceptsOnlyKnownHangers() {
        var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var state = block.defaultBlockState();
        assertThrows(IllegalArgumentException.class,
                () -> new OverheadSupportPreviewSource(OverheadSupportType.C, state, 2));
        try (var source = new OverheadSupportPreviewSource(OverheadSupportType.A1, state, 1)) {
            assertNotNull(source);
        }
    }

    @Test
    void previewBlitShaderIsRegisteredContinuousAlphaWithoutDiscard() throws Exception {
        String json;
        String fragment;
        try (var stream = getClass().getClassLoader().getResourceAsStream(
                "assets/kuayue/shaders/core/overhead_preview_alpha.json");
             var fsh = getClass().getClassLoader().getResourceAsStream(
                     "assets/kuayue/shaders/core/overhead_preview_alpha.fsh");
             var vsh = getClass().getClassLoader().getResourceAsStream(
                     "assets/kuayue/shaders/core/overhead_preview_alpha.vsh")) {
            assertNotNull(stream, "preview shader json");
            assertNotNull(fsh, "preview fragment shader");
            assertNotNull(vsh, "preview vertex shader");
            json = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            fragment = new String(fsh.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        var parsed = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        assertEquals(PreviewAlphaShader.ID.toString(), parsed.get("vertex").getAsString());
        assertEquals(PreviewAlphaShader.ID.toString(), parsed.get("fragment").getAsString());
        assertTrue(fragment.contains("texture(Sampler0, texCoord0) * vertexColor"));
        assertFalse(fragment.contains("discard"), "faded alpha below 0.1 must not be clipped");
    }
}
