package cn.kycraft.kuayue.content.creative_tab;

import com.simibubi.create.content.schematics.SchematicItem;
import com.simibubi.create.foundation.utility.CreatePaths;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Network payloads for the creative tab's quick-acquire Create schematic item.
 *
 * <p>The client first sends only a blueprint identifier and does not write a local schematic
 * copy before the server answers. If the client already has a local schematic file with the
 * same derived name, it also includes that file's SHA-256 hash in the request. The server
 * checks that the requesting player is in creative mode and looks the blueprint up in its own
 * pack snapshot. When the server has the blueprint and its hash matches the client-provided
 * hash, no blueprint bytes are transferred: both sides use their own local copy, and the client
 * keeps its existing local file. Otherwise, when the server has the blueprint, it writes the
 * packed schematic to Create's uploaded schematic directory for that player, creates the
 * schematic item stack server-side, and sends both the stack and its blueprint bytes back to
 * the client, which stores the server-side blueprint locally. When the server does not have the
 * blueprint, it asks the client to upload its copy; the client then sends its blueprint bytes,
 * and the server writes those bytes, creates the stack, and returns it. The client keeps the
 * server-created stack and a local schematic copy for rendering, while normal creative inventory
 * packets synchronize the item when it is placed or dropped.</p>
 */
public final class CreativeTabNetwork {

    public static final String PROTOCOL_VERSION = "2";
    /** Maximum size in bytes of a blueprint exchanged between client and server. */
    public static final int MAX_BLUEPRINT_BYTES = 512 * 1024;
    private static final byte[] NO_BLUEPRINT = new byte[0];
    private static final Logger LOGGER = LoggerFactory.getLogger(CreativeTabNetwork.class);
    private static final StreamCodec<RegistryFriendlyByteBuf, ItemStack> ITEM_STACK_STREAM_CODEC =
            ItemStack.OPTIONAL_STREAM_CODEC.cast();
    private static final StreamCodec<RegistryFriendlyByteBuf, byte[]> BLUEPRINT_STREAM_CODEC =
            ByteBufCodecs.byteArray(MAX_BLUEPRINT_BYTES).cast();
    private static final Map<UUID, Set<PendingUpload>> PENDING_UPLOADS = new HashMap<>();
    private static volatile Consumer<Response> clientResponseHandler = ignored -> {};
    private static volatile Consumer<UploadRequest> clientUploadRequestHandler = ignored -> {};

    private CreativeTabNetwork() {
    }

    /**
     * Client-to-server request asking the server to prepare a Create schematic item for one
     * blueprint of a creative tab page.
     *
     * @param packId        pack ID declared in {@code pack.json}
     * @param parcelId      parcel ID declared in {@code parcel.json}
     * @param schematicPath relative blueprint path below the parcel's blueprint directory
     * @param hash          SHA-256 hex digest of the client's local schematic file when a
     *                      file with the derived name already exists, or an empty string when
     *                      the client has no local copy to reuse
     */
    public record Request(String packId, String parcelId, String schematicPath, String hash)
            implements CustomPacketPayload {

        public static final Type<Request> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("kuayue", "creative_tab_quick_schematic_request")
        );

        public static final StreamCodec<RegistryFriendlyByteBuf, Request> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(256), Request::packId,
                        ByteBufCodecs.stringUtf8(256), Request::parcelId,
                        ByteBufCodecs.stringUtf8(256), Request::schematicPath,
                        ByteBufCodecs.stringUtf8(256), Request::hash,
                        Request::new
                );

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    /**
     * Server-to-client response carrying the schematic item stack created on the server.
     *
     * @param packId        pack ID of the requested page
     * @param parcelId      parcel ID of the requested page
     * @param schematicPath relative blueprint path of the requested schematic
     * @param blueprint     server-side blueprint bytes the client should store locally, or an
     *                      empty array when no transfer is needed (the blueprint was uploaded by
     *                      the client or the client's local file hash was verified)
     * @param stack         server-created schematic item stack, or an empty stack on failure
     */
    public record Response(
            String packId,
            String parcelId,
            String schematicPath,
            byte[] blueprint,
            ItemStack stack
    ) implements CustomPacketPayload {

        public static final Type<Response> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("kuayue", "creative_tab_quick_schematic_response")
        );

        public static final StreamCodec<RegistryFriendlyByteBuf, Response> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(256), Response::packId,
                        ByteBufCodecs.stringUtf8(256), Response::parcelId,
                        ByteBufCodecs.stringUtf8(256), Response::schematicPath,
                        BLUEPRINT_STREAM_CODEC, Response::blueprint,
                        ITEM_STACK_STREAM_CODEC, Response::stack,
                        Response::new
                );

        @Override
        public Type<Response> type() {
            return TYPE;
        }
    }

    /**
     * Server-to-client notice that the server does not have the requested blueprint and needs
     * the client to upload its own copy.
     *
     * @param packId        pack ID of the requested page
     * @param parcelId      parcel ID of the requested page
     * @param schematicPath relative blueprint path of the requested schematic
     */
    public record UploadRequest(String packId, String parcelId, String schematicPath)
            implements CustomPacketPayload {

        public static final Type<UploadRequest> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(
                        "kuayue",
                        "creative_tab_quick_schematic_upload_request"
                )
        );

        public static final StreamCodec<RegistryFriendlyByteBuf, UploadRequest> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(256), UploadRequest::packId,
                        ByteBufCodecs.stringUtf8(256), UploadRequest::parcelId,
                        ByteBufCodecs.stringUtf8(256), UploadRequest::schematicPath,
                        UploadRequest::new
                );

        @Override
        public Type<UploadRequest> type() {
            return TYPE;
        }
    }

    /**
     * Client-to-server upload of the client's blueprint bytes after an {@link UploadRequest}.
     *
     * @param packId        pack ID of the requested page
     * @param parcelId      parcel ID of the requested page
     * @param schematicPath relative blueprint path of the requested schematic
     * @param blueprint     packed schematic bytes from the client's pack snapshot
     */
    public record Upload(
            String packId,
            String parcelId,
            String schematicPath,
            byte[] blueprint
    ) implements CustomPacketPayload {

        public static final Type<Upload> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("kuayue", "creative_tab_quick_schematic_upload")
        );

        public static final StreamCodec<RegistryFriendlyByteBuf, Upload> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(256), Upload::packId,
                        ByteBufCodecs.stringUtf8(256), Upload::parcelId,
                        ByteBufCodecs.stringUtf8(256), Upload::schematicPath,
                        BLUEPRINT_STREAM_CODEC, Upload::blueprint,
                        Upload::new
                );

        @Override
        public Type<Upload> type() {
            return TYPE;
        }
    }

    private record PendingUpload(String packId, String parcelId, String schematicPath) {
    }

    /** Registers all quick-acquire payloads on the mod event bus. */
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToServer(
                Request.TYPE,
                Request.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        handleRequest(player, payload);
                    }
                })
        );
        registrar.playToServer(
                Upload.TYPE,
                Upload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        handleUpload(player, payload);
                    }
                })
        );
        registrar.playToClient(
                Response.TYPE,
                Response.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> clientResponseHandler.accept(payload)
                )
        );
        registrar.playToClient(
                UploadRequest.TYPE,
                UploadRequest.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> clientUploadRequestHandler.accept(payload)
                )
        );
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent logout) ->
                PENDING_UPLOADS.remove(logout.getEntity().getUUID()));
    }

    /**
     * Registers the client-only handler for schematic responses. Called from the client-side
     * schematic cache so the dedicated server never loads client classes.
     *
     * @param handler response handler, or {@code null} to clear it
     */
    public static void setClientResponseHandler(Consumer<Response> handler) {
        clientResponseHandler = handler == null ? ignored -> {} : handler;
    }

    /**
     * Registers the client-only handler for blueprint upload requests. Called from the
     * client-side schematic cache so the dedicated server never loads client classes.
     *
     * @param handler upload-request handler, or {@code null} to clear it
     */
    public static void setClientUploadRequestHandler(Consumer<UploadRequest> handler) {
        clientUploadRequestHandler = handler == null ? ignored -> {} : handler;
    }

    private static void handleRequest(ServerPlayer player, Request request) {
        if (!player.isCreative()) {
            return;
        }
        String requestedPath = request.schematicPath();
        String normalizedPath = CreativeSchematicFiles.normalizeFileName(requestedPath);
        if (normalizedPath == null || !normalizedPath.endsWith(".nbt")) {
            return;
        }
        String resolvedPath = requestedPath;
        byte[] serverBlueprint = null;
        KuayueCreativeTab.Page page = KuayueCreativeTab.findPage(
                request.packId(),
                request.parcelId()
        ).orElse(null);
        if (page != null) {
            Optional<byte[]> blueprintBytes = page.getSchematicBytes(requestedPath);
            if (blueprintBytes.isEmpty() && !normalizedPath.equals(requestedPath)) {
                resolvedPath = normalizedPath;
                blueprintBytes = page.getSchematicBytes(normalizedPath);
            }
            serverBlueprint = blueprintBytes.orElse(null);
        }
        if (serverBlueprint == null) {
            PENDING_UPLOADS.computeIfAbsent(player.getUUID(), ignored -> new HashSet<>())
                    .add(new PendingUpload(request.packId(), request.parcelId(), requestedPath));
            PacketDistributor.sendToPlayer(
                    player,
                    new UploadRequest(request.packId(), request.parcelId(), requestedPath)
            );
            return;
        }
        if (serverBlueprint.length == 0 || serverBlueprint.length > MAX_BLUEPRINT_BYTES) {
            LOGGER.warn(
                    "Server blueprint for {} has unsupported size {}",
                    requestedPath,
                    serverBlueprint.length
            );
            sendFailure(player, request.packId(), request.parcelId(), requestedPath);
            return;
        }
        String requestedHash = request.hash();
        boolean hashVerified = requestedHash != null
                && !requestedHash.isEmpty()
                && CreativeSchematicFiles.sha256Hex(serverBlueprint)
                        .equalsIgnoreCase(requestedHash);
        deliverSchematic(
                player,
                request.packId(),
                request.parcelId(),
                requestedPath,
                resolvedPath,
                serverBlueprint,
                hashVerified ? NO_BLUEPRINT : serverBlueprint
        );
    }

    private static void handleUpload(ServerPlayer player, Upload upload) {
        if (!player.isCreative()) {
            return;
        }
        Set<PendingUpload> pending = PENDING_UPLOADS.get(player.getUUID());
        PendingUpload entry = new PendingUpload(
                upload.packId(),
                upload.parcelId(),
                upload.schematicPath()
        );
        if (pending == null || !pending.remove(entry)) {
            return;
        }
        if (pending.isEmpty()) {
            PENDING_UPLOADS.remove(player.getUUID());
        }
        String requestedPath = upload.schematicPath();
        String normalizedPath = CreativeSchematicFiles.normalizeFileName(requestedPath);
        if (normalizedPath == null || !normalizedPath.endsWith(".nbt")) {
            sendFailure(player, upload.packId(), upload.parcelId(), requestedPath);
            return;
        }
        byte[] bytes = upload.blueprint();
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BLUEPRINT_BYTES) {
            sendFailure(player, upload.packId(), upload.parcelId(), requestedPath);
            return;
        }
        deliverSchematic(
                player,
                upload.packId(),
                upload.parcelId(),
                requestedPath,
                normalizedPath,
                bytes,
                NO_BLUEPRINT
        );
    }

    private static void deliverSchematic(
            ServerPlayer player,
            String packId,
            String parcelId,
            String requestedPath,
            String resolvedPath,
            byte[] bytes,
            byte[] blueprintForClient
    ) {
        String fileName = CreativeSchematicFiles.quickSchematicFileName(
                packId,
                parcelId,
                resolvedPath,
                bytes
        );
        if (fileName == null) {
            sendFailure(player, packId, parcelId, requestedPath);
            return;
        }

        String owner = CreativeSchematicFiles.sanitizeOwner(player.getGameProfile().getName());
        Path base = CreatePaths.UPLOADED_SCHEMATICS_DIR.toAbsolutePath().normalize();
        Path target = base.resolve(owner).resolve(fileName).normalize();
        if (!CreativeSchematicFiles.writeIfNeeded(base, target, bytes)) {
            sendFailure(player, packId, parcelId, requestedPath);
            return;
        }

        ItemStack stack;
        try {
            stack = SchematicItem.create(player.serverLevel(), fileName, owner);
        } catch (RuntimeException failure) {
            LOGGER.warn("Unable to create quick schematic item for {}", fileName, failure);
            sendFailure(player, packId, parcelId, requestedPath);
            return;
        }
        if (stack.isEmpty()) {
            sendFailure(player, packId, parcelId, requestedPath);
            return;
        }
        PacketDistributor.sendToPlayer(
                player,
                new Response(packId, parcelId, requestedPath, blueprintForClient, stack)
        );
    }

    private static void sendFailure(
            ServerPlayer player,
            String packId,
            String parcelId,
            String requestedPath
    ) {
        PacketDistributor.sendToPlayer(
                player,
                new Response(packId, parcelId, requestedPath, NO_BLUEPRINT, ItemStack.EMPTY)
        );
    }
}
