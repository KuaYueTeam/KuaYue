package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.driving.card.*;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.storage.*;

import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.util.*;

/** Temporary player-hosted workspace. Bound slots remain fixed until the menu closes. */
public final class PlayerLkjWorkspaceHost implements LkjWorkspaceHost {
    private final ServerPlayer player;
    private final WorkVolume volume;
    private final BoundItemSlot card;
    private final LkjSurveyImport.Slot survey;

    public PlayerLkjWorkspaceHost(ServerPlayer player, boolean cardMode) {
        this.player = player;
        volume = LkjCardService.playerVolume(player.getServer(), player.getUUID());
        card = cardMode ? BoundItemSlot.bind(player) : null;
        survey = cardMode ? null : LkjSurveyImport.Slot.bind(player);
    }

    public WorkVolume volume() {
        return volume;
    }

    public List<SurveyDocument> survey() {
        return Objects.requireNonNull(survey).read(player);
    }

    public void validateCard() {
        Objects.requireNonNull(card).validate(player.getServer());
    }

    public List<WorkFiles.Entry> cardFiles() throws IOException {
        return LkjCardService.open(player.getServer(), card).list();
    }

    public Optional<WorkFiles.Entry> readCard(String name) throws IOException {
        return LkjCardService.open(player.getServer(), card).read(name);
    }

    public void writeCard(WorkFiles.Entry file) throws IOException {
        LkjCardService.writeFile(player.getServer(), card, file);
    }

    public void deleteCard(String name) throws IOException {
        LkjCardService.deleteFile(player.getServer(), card, name);
    }

    public void eraseCard() throws IOException {
        LkjCardService.erase(player.getServer(), card);
    }

    public long cardSize() throws IOException {
        return LkjCardService.containerSize(player.getServer(), card);
    }
}
