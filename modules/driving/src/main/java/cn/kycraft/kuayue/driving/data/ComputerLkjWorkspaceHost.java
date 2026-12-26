package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.driving.card.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.storage.*;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.util.*;

public final class ComputerLkjWorkspaceHost implements LkjWorkspaceHost {
    private final net.minecraft.server.MinecraftServer server;
    private final Workstation computer;
    private Workstation.Reader reader;
    private long revision;
    private BoundItemSlot card;

    public ComputerLkjWorkspaceHost(ServerPlayer player, Workstation computer, boolean cardMode) {
        this.server = player.server;
        this.computer = computer;
        if (cardMode) refresh();
    }

    /** Every menu checks its own operator even when another player created the workspace. */
    public boolean valid(ServerPlayer player) { return computer.valid(player); }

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
        card.validate(server);
        return card;
    }

    public void validateCard() { media(); }
    public List<WorkFiles.Entry> cardFiles() throws IOException { return LkjCardService.open(server, media()).list(); }
    public Optional<WorkFiles.Entry> readCard(String name) throws IOException { return LkjCardService.open(server, media()).read(name); }
    public void writeCard(WorkFiles.Entry file) throws IOException { LkjCardService.writeFile(server, media(), file); }
    public void deleteCard(String name) throws IOException { LkjCardService.deleteFile(server, media(), name); }

    @Override
    public void deleteCardFiles(Set<String> names) throws IOException {
        LkjCardService.deleteFiles(server, media(), names);
    }

    public DutyCard readDuty() throws IOException {
        return LkjCardService.readDuty(server, media());
    }

    public void writeDuty(DutyCard duty) throws IOException {
        LkjCardService.writeDuty(server, media(), duty);
    }

    public void eraseCard() throws IOException { LkjCardService.erase(server, media()); }
    public long cardSize() throws IOException { return LkjCardService.containerSize(server, media()); }
}
