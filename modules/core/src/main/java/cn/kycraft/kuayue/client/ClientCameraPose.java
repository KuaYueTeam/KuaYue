package cn.kycraft.kuayue.client;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.function.Function;

/** Optional client camera pose supplied by the active world UI. */
public record ClientCameraPose(Vec3 position, float yaw, float pitch) {
    private static Function<Camera, ClientCameraPose> provider;

    public static void setProvider(Function<Camera, ClientCameraPose> cameraProvider) {
        provider = cameraProvider;
    }

    @Nullable
    public static ClientCameraPose resolve(Camera camera) {
        return provider == null ? null : provider.apply(camera);
    }
}
