package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.*;

/** Native MC glyphs follow the measured curve; no screen-horizontal billboard is involved. */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class SurveyPreviewText {
    private static final Map<Object, Integer> reading = new HashMap<>();
    private static final float FONT_SCALE = .032f;
    private record LabelKey(UUID path, int repetition) {}
    private record Glyph(String text, Vec3 position, SurveyPreviewGeometry.Frame frame) {}
    private SurveyPreviewText() {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var outline = StockOutline.current();
        if (outline == null) { reading.clear(); return; }
        var eye = event.getCamera().getPosition();
        var used = new HashSet<Object>();
        for (var path : outline.paths) {
            if (path.source().label().isBlank() || path.geometry().length < .4) continue;
            double wordWidth = outline.paths.stream().filter(other -> other.source().legs().stream()
                            .anyMatch(a -> path.source().legs().stream().anyMatch(b -> a.edge().equals(b.edge()))))
                    .mapToDouble(other -> Minecraft.getInstance().font.width(other.source().label()) * FONT_SCALE).max().orElse(0);
            var centres = SurveyPreviewGeometry.labelCentres(path.geometry().length, wordWidth, path.source().role());
            for (int i = 0; i < centres.size(); i++) {
                double centre = centres.get(i);
                var key = new LabelKey(path.source().id(), i);
                var sample = path.geometry().at(centre);
                if (sample == null || sample.position().distanceToSqr(eye) > 42 * 42
                        || sample.position().distanceToSqr(eye) < 2.5 * 2.5) continue;
                used.add(key);
                int sign = SurveyPreviewGeometry.readingDirection(sample.tangent(), eye.subtract(sample.position()), reading.getOrDefault(key, 1));
                reading.put(key, sign);
                drawCurve(outline, path, centre, sign, eye);
            }
        }
        for (var drawing : outline.markers) {
            var marker = drawing.source();
            if (marker.anchor().xyz().distanceToSqr(eye) > 60 * 60) continue;
            used.add(marker.id());
            var position = drawing.top().add(0, .05, 0);
            int sign = SurveyPreviewGeometry.readingDirection(marker.tangent(), eye.subtract(position), reading.getOrDefault(marker.id(), 1));
            reading.put(marker.id(), sign);
            var frame = SurveyPreviewGeometry.textFrame(marker.tangent(), eye.subtract(position), sign);
            if (frame.normal().dot(eye.subtract(position)) <= 0) continue;
            draw(marker.label(), position.subtract(frame.right().scale(Minecraft.getInstance().font.width(marker.label()) * FONT_SCALE / 2)),
                    frame, FONT_SCALE, marker.role().color, eye);
        }
        reading.keySet().retainAll(used);
        Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
    }

    private static void drawCurve(StockOutline outline, StockOutline.PathDrawing path, double centre, int sign, Vec3 eye) {
        var font = Minecraft.getInstance().font;
        String text = path.source().label();
        int[] points = text.codePoints().toArray();
        float scale = Math.min(FONT_SCALE, (float) (path.geometry().length * .4 / Math.max(1, font.width(text))));
        var middle = path.geometry().at(centre);
        var word = SurveyPreviewGeometry.textFrame(middle.tangent(), eye.subtract(outline.pathLabelBaseline(path.source(), middle)), sign);
        // Keep the whole word in one facing hemisphere; shrink a label around a tight bend
        // rather than reversing individual characters half way through the name.
        for (int attempt = 0; attempt < 8; attempt++, scale *= .8f) {
            double cursor = -font.width(text) * scale / 2;
            var glyphs = new ArrayList<Glyph>();
            boolean readable = true;
            for (int point : points) {
                String glyph = new String(Character.toChars(point));
                double width = font.width(glyph) * scale;
                var sample = path.geometry().at(centre + sign * (cursor + width / 2));
                var frame = SurveyPreviewGeometry.glyphFrame(sample.tangent(), word, sign);
                var position = outline.pathLabelBaseline(path.source(), sample).subtract(frame.right().scale(width / 2));
                if (frame.normal().dot(eye.subtract(position)) <= 0 || frame.up().dot(SurveyPreviewGeometry.UP) < -.08) {
                    readable = false;
                    break;
                }
                glyphs.add(new Glyph(glyph, position, frame));
                cursor += width;
            }
            if (!readable) continue;
            for (var glyph : glyphs) draw(glyph.text(), glyph.position(), glyph.frame(), scale, path.source().role().color, eye);
            return;
        }
    }

    private static void draw(String text, Vec3 position, SurveyPreviewGeometry.Frame frame, float scale, int color, Vec3 eye) {
        var right = frame.right().scale(scale);
        var down = frame.up().scale(-scale);
        var normal = frame.normal().scale(-scale);
        var offset = position.subtract(eye);
        var local = new Matrix4f()
                .setColumn(0, new Vector4f((float) right.x, (float) right.y, (float) right.z, 0))
                .setColumn(1, new Vector4f((float) down.x, (float) down.y, (float) down.z, 0))
                .setColumn(2, new Vector4f((float) normal.x, (float) normal.y, (float) normal.z, 0))
                .setColumn(3, new Vector4f((float) offset.x, (float) offset.y, (float) offset.z, 1));
        var mc = Minecraft.getInstance();
        // LevelRenderer already installed the camera rotation in RenderSystem's model-view.
        // Font backgrounds use positive local Z, which must point away from the observer.
        mc.font.drawInBatch(text, 0, -8, 0xff000000 | color, false, local,
                mc.renderBuffers().bufferSource(), Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }
}
