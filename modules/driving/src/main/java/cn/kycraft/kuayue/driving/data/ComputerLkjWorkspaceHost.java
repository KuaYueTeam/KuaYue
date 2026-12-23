package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.driving.card.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.storage.*;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.util.*;

public final class ComputerLkjWorkspaceHost implements LkjWorkspaceHost {
    private final ServerPlayer player;
    private final Workstation computer;
    private Workstation.Reader reader;
    private long revision;
    private BoundItemSlot card;

    public ComputerLkjWorkspaceHost(ServerPlayer player, Workstation computer, boolean cardMode) {
        this.player = player;
        this.computer = computer;
        if (cardMode) refresh();
    }

    public boolean valid() { return computer.valid(player); }

    /** Only called between transfers. An active queue must never follow a replacement. */
    public boolean refresh() {
        var current = computer.reader();
        long next = current == null ? 0 : current.revision();
        if (current == reader && next == revision) return false;
        reader = current;
        revision = next;
        card = null;
        if (current != null && current.card().getItem() instanceof LkjCardItem) card = BoundItemSlot.bind(current);
        return true;
    }

    public WorkVolume volume() { return computer.volume(); }

    public List<String> scans() throws IOException { return computer.scans(); }
    public String selectedScan() { return computer.selectedScan(); }
    public void selectScan(String path) throws IOException { computer.selectScan(path); }

    public List<SurveyDocument> survey() {
        try { return SurveyScan.read(computer.scan()); }
        catch (IOException ex) { throw new IllegalArgumentException("读取扫描件失败", ex); }
    }

    private BoundItemSlot media() {
        if (!computer.connected() || reader == null || reader != computer.reader()) throw new IllegalArgumentException("请连接 IC 卡读写器");
        if (card == null) throw new IllegalArgumentException("请插入 LKJ 卡");
        card.validate(player.server);
        return card;
    }

    public void validateCard() { media(); }
    public List<WorkFiles.Entry> cardFiles() throws IOException { return LkjCardService.open(player.server, media()).list(); }
    public Optional<WorkFiles.Entry> readCard(String name) throws IOException { return LkjCardService.open(player.server, media()).read(name); }
    public void writeCard(WorkFiles.Entry file) throws IOException { LkjCardService.writeFile(player.server, media(), file); }
    public void deleteCard(String name) throws IOException { LkjCardService.deleteFile(player.server, media(), name); }

    public DutyCard readDuty() throws IOException {
        return LkjCardService.readDuty(player.server, media());
    }

    public void writeDuty(DutyCard duty) throws IOException {
        LkjCardService.writeDuty(player.server, media(), duty);
    }

    public void eraseCard() throws IOException { LkjCardService.erase(player.server, media()); }
    public long cardSize() throws IOException { return LkjCardService.containerSize(player.server, media()); }
}
