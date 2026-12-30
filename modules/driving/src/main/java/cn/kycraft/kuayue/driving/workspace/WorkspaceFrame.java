package cn.kycraft.kuayue.driving.workspace;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.UUID;

/** LDLib's initial sync carries only the attachment. Parts are routed before decoding any workspace. */
record WorkspaceFrame(int menu, UUID view, CompoundTag part) implements CustomPacketPayload {
    private static final Type<WorkspaceFrame> TYPE = new Type<>(ResourceLocation.parse("kuayue:workspace_frame"));

    @Override public Type<WorkspaceFrame> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, StreamCodec.of((buffer, message) -> {
            buffer.writeVarInt(message.menu);
            buffer.writeUUID(message.view);
            buffer.writeNbt(message.part);
        }, buffer -> new WorkspaceFrame(buffer.readVarInt(), buffer.readUUID(),
                buffer.readNbt())), (packet, context) -> {
            if (context.player().containerMenu instanceof ModularUIContainerMenu open
                    && open.containerId == packet.menu && open.uiHolder instanceof LkjWorkspaceMenu viewer)
                viewer.receive(packet);
        });
    }
}
