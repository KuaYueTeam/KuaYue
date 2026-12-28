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
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Network payloads for the creative tab's quick-acquire Create schematic item.
 *
 * <p>The client sends a blueprint identifier and never sends blueprint bytes or file paths.
 * The server checks that the requesting player is in creative mode, resolves the blueprint from
 * its own pack snapshot, writes the packed schematic to Create's uploaded schematic directory
 * for that player, creates the schematic item stack server-side, and returns that stack to the
 * client. The client then only keeps the carried stack and a local client-side schematic copy
 * for rendering, while normal creative inventory packets synchronize the item when it is placed
 * or dropped.</p>
 */
public final class CreativeTabNetwork {

    public static final String PROTOCOL_VERSION = "1";
    private static final Logger LOGGER = LoggerFactory.getLogger(CreativeTabNetwork.class);
    private static final StreamCodec<RegistryFriendlyByteBuf, ItemStack> ITEM_STACK_STREAM_CODEC =
            ItemStack.OPTIONAL_STREAM_CODEC.cast();
    private static volatile Consumer<Response> clientResponseHandler = ignored -> {};

    private CreativeTabNetwork() {
    }

    /**
     * Client-to-server request asking the server to prepare a Create schematic item for one
     * blueprint of a creative tab page.
     *
     * @param packId        pack ID declared in {@code pack.json}
     * @param parcelId      parcel ID declared in {@code parcel.json}
     * @param schematicPath relative blueprint path below the parcel's blueprint directory
     */
    public record Request(String packId, String parcelId, String schematicPath)
            implements CustomPacketPayload {

        public static final Type<Request> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("kuayue", "creative_tab_quick_schematic_request")
        );

        public static final StreamCodec<RegistryFriendlyByteBuf, Request> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(256), Request::packId,
                        ByteBufCodecs.stringUtf8(256), Request::parcelId,
                        ByteBufCodecs.stringUtf8(256), Request::schematicPath,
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
     * @param stack         server-created schematic item stack, or an empty stack on failure
     */
    public record Response(String packId, String parcelId, String schematicPath, ItemStack stack)
            implements CustomPacketPayload {

        public static final Type<Response> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("kuayue", "creative_tab_quick_schematic_response")
        );

        public static final StreamCodec<RegistryFriendlyByteBuf, Response> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(256), Response::packId,
                        ByteBufCodecs.stringUtf8(256), Response::parcelId,
                        ByteBufCodecs.stringUtf8(256), Response::schematicPath,
                        ITEM_STACK_STREAM_CODEC, Response::stack,
                        Response::new
                );

        @Override
        public Type<Response> type() {
            return TYPE;
        }
    }

    /** Registers both payloads on the mod event bus. */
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
        registrar.playToClient(
                Response.TYPE,
                Response.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> clientResponseHandler.accept(payload)
                )
        );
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

    private static void handleRequest(ServerPlayer player, Request request) {
        if (!player.isCreative()) {
            return;
        }
        String requestedPath = request.schematicPath();
        String fileName = CreativeSchematicFiles.normalizeFileName(requestedPath);
        if (fileName == null || !fileName.endsWith(".nbt")) {
            return;
        }
        KuayueCreativeTab.Page page = KuayueCreativeTab.findPage(
                request.packId(),
                request.parcelId()
        ).orElse(null);
        if (page == null) {
            return;
        }
        Optional<byte[]> blueprintBytes = page.getSchematicBytes(requestedPath);
        if (blueprintBytes.isEmpty() && !fileName.equals(requestedPath)) {
            blueprintBytes = page.getSchematicBytes(fileName);
        }
        if (blueprintBytes.isEmpty()) {
            return;
        }

        String owner = CreativeSchematicFiles.sanitizeOwner(player.getGameProfile().getName());
        Path base = CreatePaths.UPLOADED_SCHEMATICS_DIR.toAbsolutePath().normalize();
        Path target = base.resolve(owner).resolve(fileName).normalize();
        if (!CreativeSchematicFiles.writeIfNeeded(base, target, blueprintBytes.get())) {
            return;
        }

        ItemStack stack;
        try {
            stack = SchematicItem.create(player.serverLevel(), fileName, owner);
        } catch (RuntimeException failure) {
            LOGGER.warn("Unable to create quick schematic item for {}", fileName, failure);
            return;
        }
        if (stack.isEmpty()) {
            return;
        }
        PacketDistributor.sendToPlayer(
                player,
                new Response(request.packId(), request.parcelId(), requestedPath, stack)
        );
    }
}
