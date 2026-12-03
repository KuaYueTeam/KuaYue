package cn.kycraft.kuayue.overhead_line.block.support;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Bind-pose origins from Bedrock models or OBJ anchor files using the same pivot convention. */
public final class OverheadModelBoneOrigins {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_MODEL_BYTES = 4 * 1024 * 1024;
    private static final int MAX_BONES = 1024;
    private static final int MAX_NAME_LENGTH = 256;
    private static final float MAX_COMPONENT = 1_000_000;
    private static final Map<ResourceLocation, Map<String, Vec3>> CACHE = new ConcurrentHashMap<>();

    private OverheadModelBoneOrigins() {}

    public static Optional<Vec3> origin(ResourceLocation model, String name) {
        String path = model.getPath();
        if (!validName(name) || !(path.endsWith(".geo.json") || path.endsWith(".obj"))) return Optional.empty();
        return Optional.ofNullable(CACHE.computeIfAbsent(model, OverheadModelBoneOrigins::load).get(name));
    }

    private static Map<String, Vec3> load(ResourceLocation model) {
        boolean obj = model.getPath().endsWith(".obj");
        ResourceLocation source = obj ? model.withSuffix(".anchors.json") : model;
        try (InputStream stream = openPackagedAsset(source)) {
            if (stream == null) {
                if (obj) return Map.of();
                throw new IOException("packaged asset not found");
            }
            return parse(stream, obj);
        } catch (IOException | JsonParseException | IllegalArgumentException exception) {
            LOGGER.warn("Cannot read overhead wire bone anchors from {}: {}", source, exception.getMessage());
            return Map.of();
        }
    }

    private static @Nullable InputStream openPackagedAsset(ResourceLocation model) throws IOException {
        String path = model.getPath();
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IOException("invalid asset path");
            }
        }
        ModList mods = ModList.get();
        var owner = mods == null ? null : mods.getModFileById(model.getNamespace());
        if (owner != null) {
            var file = owner.getFile().findResource("assets", model.getNamespace(), path);
            if (Files.isRegularFile(file)) return Files.newInputStream(file);
        }
        // Also allow assets supplied on the common classpath, e.g. split development outputs.
        return OverheadModelBoneOrigins.class.getResourceAsStream("/assets/" + model.getNamespace() + '/' + path);
    }

    static Map<String, Vec3> parse(InputStream stream) throws IOException {
        return parse(stream, false);
    }

    private static Map<String, Vec3> parse(InputStream stream, boolean objAnchors) throws IOException {
        byte[] bytes = stream.readNBytes(MAX_MODEL_BYTES + 1);
        if (bytes.length > MAX_MODEL_BYTES) throw invalid("file is too large");
        JsonObject model;
        try (JsonReader reader = new JsonReader(new StringReader(new String(bytes, StandardCharsets.UTF_8)))) {
            model = object(JsonParser.parseReader(reader), "model");
            if (reader.peek() != JsonToken.END_DOCUMENT) throw invalid("trailing JSON content");
        }
        JsonObject geometry;
        if (objAnchors) {
            geometry = model;
        } else if (model.has("minecraft:geometry")) {
            JsonArray geometries = array(model.get("minecraft:geometry"), "minecraft:geometry");
            if (geometries.size() != 1) throw invalid("expected one minecraft:geometry entry");
            geometry = object(geometries.get(0), "minecraft:geometry[0]");
        } else {
            geometry = object(model.get("geometry.model"), "geometry.model");
        }
        JsonArray bones = array(geometry.get("bones"), "bones");
        if (bones.size() == 0 || bones.size() > MAX_BONES) throw invalid("invalid bone count");
        Map<String, Bone> hierarchy = new HashMap<>();
        Map<String, Vec3> origins = new HashMap<>();
        boolean allowMultipleRoots = objAnchors
                || (geometry.has("kasuga_lib") && !geometry.get("kasuga_lib").isJsonNull());
        int rootCount = 0;
        for (JsonElement element : bones) {
            JsonObject bone = object(element, "bone");
            String name = name(bone.get("name"), "bone.name");
            if (hierarchy.containsKey(name)) throw invalid("duplicate bone " + name);
            Bone parent = null;
            JsonElement parentElement = bone.get("parent");
            if (parentElement != null && !parentElement.isJsonNull()) {
                String parentName = name(parentElement, "bone.parent");
                parent = hierarchy.get(parentName);
                if (parent == null) throw invalid("parent " + parentName + " must precede bone " + name);
            } else if (++rootCount > 1 && !allowMultipleRoots) {
                throw invalid("multiple root bones require a Next component root");
            }
            Vector3f pivot = vector(bone.get("pivot"), "pivot of " + name)
                    .mul(-1 / 16f, 1 / 16f, 1 / 16f);
            Vector3f displacement = parent == null ? pivot : new Vector3f(pivot).sub(parent.pivot());
            JsonElement rotation = bone.get("rotation");
            Vector3f angles = rotation == null || rotation.isJsonNull() ? new Vector3f()
                    : vector(rotation, "rotation of " + name);
            // Next BEBoneLayer and RotHelper: parent * T(pivot - parentPivot) * Rz(z) * Ry(-y) * Rx(-x).
            Matrix4f absolute = (parent == null ? new Matrix4f() : new Matrix4f(parent.transform()))
                    .translate(displacement)
                    .rotateZ(radians(angles.z)).rotateY(radians(-angles.y)).rotateX(radians(-angles.x));
            hierarchy.put(name, new Bone(pivot, absolute));
            origins.put(name, new Vec3(absolute.m30(), absolute.m31(), absolute.m32()));
        }
        if (objAnchors && geometry.has("aliases")) {
            JsonObject aliases = object(geometry.get("aliases"), "aliases");
            if (aliases.size() > MAX_BONES - bones.size()) throw invalid("too many anchor names");
            for (var entry : aliases.entrySet()) {
                String alias = entry.getKey();
                if (!validName(alias) || origins.containsKey(alias)) {
                    throw invalid("invalid or duplicate anchor alias " + alias);
                }
                String target = name(entry.getValue(), "target of " + alias);
                if (!hierarchy.containsKey(target)) throw invalid("unknown bone " + target + " for alias " + alias);
                origins.put(alias, origins.get(target));
            }
        }
        return Map.copyOf(origins);
    }

    private static float radians(float degrees) {
        return (float) Math.toRadians(degrees);
    }

    private static Vector3f vector(JsonElement element, String field) {
        JsonArray values = array(element, field);
        if (values.size() != 3) throw invalid(field + " must contain three numbers");
        return new Vector3f(component(values.get(0), field), component(values.get(1), field), component(values.get(2), field));
    }

    private static float component(JsonElement element, String field) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw invalid(field + " must contain numbers");
        }
        float value = element.getAsFloat();
        if (!Float.isFinite(value) || Math.abs(value) > MAX_COMPONENT) throw invalid(field + " is out of range");
        return value;
    }

    private static String name(JsonElement element, String field) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw invalid(field + " must be a string");
        }
        String value = element.getAsString();
        if (!validName(value)) throw invalid("invalid " + field);
        return value;
    }

    private static boolean validName(String name) {
        return name != null && !name.isBlank() && name.length() <= MAX_NAME_LENGTH;
    }

    private static JsonObject object(JsonElement element, String field) {
        if (element == null || !element.isJsonObject()) throw invalid(field + " must be an object");
        return element.getAsJsonObject();
    }

    private static JsonArray array(JsonElement element, String field) {
        if (element == null || !element.isJsonArray()) throw invalid(field + " must be an array");
        return element.getAsJsonArray();
    }

    private static IllegalArgumentException invalid(String reason) {
        return new IllegalArgumentException(reason);
    }

    private record Bone(Vector3f pivot, Matrix4f transform) {}
}
