package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.storage.WorkFiles;

import cn.kycraft.kuayue.storage.WorkVolume;

import cn.kycraft.kuayue.driving.card.*;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.io.IOException;
import java.util.*;

/** Server-owned editing and file transactions. Wire data is decoded at this boundary. */
@EventBusSubscriber(modid = "kuayue")
public final class LkjWorkspacePackets {
    public enum Operation {
        OPEN_EDITOR,
        OPEN_CARD,
        NEW,
        OPEN,
        SAVE,
        CHECK,
        COMPILE,
        IMPORT_OPTIONS,
        IMPORT,
        JOIN,
        OUTPUT,
        RANGE,
        EDIT,
        BRANCH,
        DELETE,
        UNDO,
        DISK,
        WRITE_CARD,
        READ_CARD,
        DELETE_CARD,
        DELETE_DISK,
        ERASE_CARD,
        CANCEL,
        CLOSE
    }

    public record Request(
            UUID session, long sequence, Operation operation, UUID route, List<String> values)
            implements CustomPacketPayload {
        public static final Type<Request> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:lkj_workspace_action"));

        public Request {
            values = List.copyOf(values);
        }

        public Type<Request> type() {
            return TYPE;
        }
    }

    public record FileInfo(String name, int size, long modified) {}

    public record Snapshot(
            UUID session,
            boolean card,
            boolean open,
            long sequence,
            byte[] project,
            String projectPath,
            String directory,
            List<FileInfo> disk,
            List<FileInfo> files,
            String status,
            int completed,
            int total,
            String current,
            boolean busy,
            long cardContainerBytes,
            List<LkjSurveyImport.ImportOption> importOptions)
            implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:lkj_workspace_view"));

        public Type<Snapshot> type() {
            return TYPE;
        }
    }

    private static final Map<MinecraftServer, Map<UUID, Session>> SESSIONS = new WeakHashMap<>();

    private static Map<UUID, Session> sessions(MinecraftServer server) {
        return SESSIONS.computeIfAbsent(server, s -> new HashMap<>());
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(
                Request.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeUUID(p.session());
                            b.writeLong(p.sequence());
                            b.writeEnum(p.operation());
                            b.writeBoolean(p.route() != null);
                            if (p.route() != null) b.writeUUID(p.route());
                            strings(b, p.values());
                        },
                        b ->
                                new Request(
                                        b.readUUID(),
                                        b.readLong(),
                                        b.readEnum(Operation.class),
                                        b.readBoolean() ? b.readUUID() : null,
                                        strings(b))),
                (p, c) ->
                        c.enqueueWork(
                                () -> {
                                    if (c.player() instanceof ServerPlayer player)
                                        handle(player, p);
                                }));
        registrar.playToClient(
                Snapshot.TYPE,
                StreamCodec.of(LkjWorkspacePackets::write, LkjWorkspacePackets::read),
                (p, c) ->
                        c.enqueueWork(
                                () ->
                                        cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient.accept(
                                                p)));
    }

    private static void strings(RegistryFriendlyByteBuf b, List<String> values) {
        b.writeVarInt(values.size());
        for (var s : values) b.writeUtf(s, 2048);
    }

    private static List<String> strings(RegistryFriendlyByteBuf b) {
        int count = b.readVarInt();
        if (count < 0 || count > 1024) throw new IllegalArgumentException("字段数量过多");
        var out = new ArrayList<String>();
        for (int i = 0; i < count; i++) out.add(b.readUtf(2048));
        return out;
    }

    private static void files(RegistryFriendlyByteBuf b, List<FileInfo> files) {
        b.writeVarInt(files.size());
        for (var f : files) {
            b.writeUtf(f.name(), 255);
            b.writeVarInt(f.size());
            b.writeLong(f.modified());
        }
    }

    private static List<FileInfo> files(RegistryFriendlyByteBuf b) {
        int count = b.readVarInt();
        if (count < 0 || count > 4096) throw new IllegalArgumentException("文件过多");
        var result = new ArrayList<FileInfo>();
        for (int i = 0; i < count; i++)
            result.add(new FileInfo(b.readUtf(255), b.readVarInt(), b.readLong()));
        return result;
    }

    private static void write(RegistryFriendlyByteBuf b, Snapshot p) {
        b.writeUUID(p.session());
        b.writeBoolean(p.card());
        b.writeBoolean(p.open());
        b.writeLong(p.sequence());
        b.writeByteArray(p.project());
        b.writeUtf(p.projectPath());
        b.writeUtf(p.directory());
        files(b, p.disk());
        files(b, p.files());
        b.writeUtf(p.status(), 32767);
        b.writeVarInt(p.completed());
        b.writeVarInt(p.total());
        b.writeUtf(p.current());
        b.writeBoolean(p.busy());
        b.writeLong(p.cardContainerBytes());
        b.writeVarInt(p.importOptions().size());
        for (var option : p.importOptions()) {
            b.writeUUID(option.id()); b.writeUUID(option.lineId()); b.writeUtf(option.lineName());
            b.writeEnum(option.direction()); b.writeUUID(option.startStationId());
            b.writeUtf(option.startStationName()); b.writeUUID(option.endStationId());
            b.writeUtf(option.endStationName()); b.writeUtf(option.pathName()); b.writeDouble(option.length());
        }
    }

    private static Snapshot read(RegistryFriendlyByteBuf b) {
        return new Snapshot(
                b.readUUID(),
                b.readBoolean(),
                b.readBoolean(),
                b.readLong(),
                b.readByteArray(8 * 1024 * 1024),
                b.readUtf(),
                b.readUtf(),
                files(b),
                files(b),
                b.readUtf(32767),
                b.readVarInt(),
                b.readVarInt(),
                b.readUtf(),
                b.readBoolean(),
                b.readLong(), readImportOptions(b));
    }

    private static List<LkjSurveyImport.ImportOption> readImportOptions(RegistryFriendlyByteBuf b) {
        int count = b.readVarInt();
        if (count < 0 || count > 1024) throw new IllegalArgumentException("路线候选过多");
        var result = new ArrayList<LkjSurveyImport.ImportOption>();
        for (int i = 0; i < count; i++) result.add(new LkjSurveyImport.ImportOption(
                b.readUUID(), b.readUUID(), b.readUtf(), b.readEnum(LkjData.LineDirection.class),
                b.readUUID(), b.readUtf(), b.readUUID(), b.readUtf(), b.readUtf(), b.readDouble()));
        return List.copyOf(result);
    }

    private static void handle(ServerPlayer player, Request request) {
        var map = sessions(player.getServer());
        var s = map.get(player.getUUID());
        if (request.operation() == Operation.OPEN_EDITOR
                || request.operation() == Operation.OPEN_CARD) {
            try {
                s = new Session(player, request.operation() == Operation.OPEN_CARD);
                map.put(player.getUUID(), s);
                s.send(player, true);
            } catch (Exception failure) {
                player.sendSystemMessage(
                        net.minecraft.network.chat.Component.literal(
                                Objects.toString(failure.getMessage(), "打开失败")));
            }
            return;
        }
        if (s == null || !s.id.equals(request.session()) || request.sequence() <= s.sequence)
            return;
        s.sequence = request.sequence();
        if (request.operation() == Operation.CLOSE) {
            map.remove(player.getUUID());
            return;
        }
        try {
            s.act(player, request);
        } catch (Exception failure) {
            s.status =
                    "操作失败："
                            + Objects.toString(
                                    failure.getMessage(), failure.getClass().getSimpleName());
        }
        s.send(player, false);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var map = sessions(event.getServer());
        for (var entry : List.copyOf(map.entrySet())) {
            var player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                map.remove(entry.getKey());
                continue;
            }
            var s = entry.getValue();
            if (!s.queue.isEmpty()) {
                s.step(player);
                s.send(player, false);
            }
        }
    }

    private static final class Session {
        final UUID id = UUID.randomUUID();
        final boolean card;
        final WorkVolume volume;
        final LkjProjectService projects;
        final BoundItemSlot slot;
        final LkjSurveyImport.Slot survey;
        LkjData.Project project = LkjData.Project.empty("新建工程");
        String projectPath = "lkj/default/project.nbt",
                directory = "lkj/default/output",
                status = "";
        long sequence;
        int completed, total;
        String current = "";
        boolean writing;
        List<cn.kycraft.kuayue.interlocking.survey.SurveyDocument> surveySnapshot = List.of();
        List<LkjSurveyImport.ImportOption> importOptions = List.of();
        final Deque<String> queue = new ArrayDeque<>();
        final Deque<LkjData.Project> undo = new ArrayDeque<>();

        Session(ServerPlayer p, boolean card) {
            this.card = card;
            //@TODO: Replacing with computer block
            volume = LkjCardService.playerVolume(p.getServer(), p.getUUID());
            projects = new LkjProjectService(volume);
            slot = card ? BoundItemSlot.bind(p) : null;
            survey = card ? null : LkjSurveyImport.Slot.bind(p);
            project =
                    new LkjData.Project(
                            project.id(),
                            project.name(),
                            directory,
                            project.stations(),
                            project.routes(),
                            project.journeys());
        }

        void act(ServerPlayer p, Request q) throws IOException {
            if (!queue.isEmpty() && q.operation() != Operation.CANCEL)
                throw new IllegalStateException("传输进行中，请等待或取消");
            var v = q.values();
            var previousProject = project;
            switch (q.operation()) {
                case NEW -> {
                    project = LkjData.Project.empty(v.get(0));
                    projectPath = v.get(1);
                    project =
                            new LkjData.Project(
                                    project.id(),
                                    project.name(),
                                    directory,
                                    project.stations(),
                                    project.routes(),
                                    project.journeys());
                    status = "已新建；请导入或添加资料";
                }
                case OPEN -> {
                    project = projects.open(v.get(0));
                    projectPath = v.get(0);
                    directory = project.outputDirectory();
                    status = "已打开工程";
                }
                case SAVE -> {
                    projectPath = v.isEmpty() ? projectPath : v.get(0);
                    projects.save(projectPath, project);
                    status = "工程已保存";
                }
                case CHECK -> status = issues(LkjValidator.check(LkjCompileScope.prepare(project)));
                case COMPILE -> {
                    var result = projects.compile(projectPath, project);
                    status =
                            (result.published() ? "三文件编译完成\n" : "编译失败，旧输出保留\n")
                                    + issues(result.issues());
                    directory = project.outputDirectory();
                }
                case IMPORT_OPTIONS -> {
                    surveySnapshot = survey.read(p).stream().map(d -> d.copy()).toList();
                    importOptions = LkjSurveyImport.options(surveySnapshot);
                    status = importOptions.isEmpty() ? "缺少连接起止站的已保存上下行走向" : "请选择线路、起止站和实际路线";
                }
                case IMPORT -> {
                    if (v.size() != 3 || surveySnapshot.isEmpty())
                        throw new IllegalArgumentException("请先读取测绘路线候选");
                    survey.read(p); // The original item slot must still be bound.
                    project = LkjSurveyImport.append(project, surveySnapshot,
                            UUID.fromString(v.get(0)), UUID.fromString(v.get(1)), v.get(2));
                    status = "已新增一个含上下行资料的交路；已有交路保留";
                }
                case JOIN -> throw new IllegalArgumentException("请在导入中选择实际路线，无需手工拼片段");
                case OUTPUT -> {
                    directory = v.get(0);
                    project =
                            new LkjData.Project(
                                    project.id(),
                                    project.name(),
                                    directory,
                                    project.stations(),
                                    project.routes(),
                                    project.journeys());
                    status = "已设置盘内输出目录";
                }
                case RANGE -> {
                    project =
                            LkjProjectEdits.range(
                                    project,
                                    q.route(),
                                    v.get(0),
                                    v.get(1),
                                    Boolean.parseBoolean(v.get(2)));
                    status = "已设置人工选择的起止站及编译范围";
                }
                case EDIT -> {
                    project =
                            LkjProjectEdits.edit(
                                    project,
                                    q.route(),
                                    LkjProjectEdits.Kind.valueOf(v.get(0)),
                                    Integer.parseInt(v.get(1)),
                                    v.subList(2, v.size()));
                    status = "记录已更新（未保存）";
                }
                case BRANCH -> {
                    // One request configures every selected stock; a conflict on any of them
                    // refuses the whole batch instead of leaving a partially edited project.
                    var action = v.get(0);
                    String choiceId = v.size() > 2 ? v.get(2) : "";
                    List<UUID> tracks = new ArrayList<>();
                    for (String id : v.get(1).split(","))
                        if (!id.isBlank()) tracks.add(UUID.fromString(id.strip()));
                    var draft =
                            new LkjBranchEdits.Draft(
                                    v.size() > 3 ? v.get(3) : "",
                                    v.size() > 4 ? v.get(4) : "",
                                    v.size() > 5 ? v.get(5) : "",
                                    v.size() > 6 && !v.get(6).isBlank()
                                            ? UUID.fromString(v.get(6))
                                            : null);
                    var result =
                            switch (action) {
                                case "apply" -> LkjBranchEdits.apply(project, q.route(), tracks, draft);
                                case "update" -> LkjBranchEdits.update(
                                        project, q.route(), tracks.getFirst(),
                                        UUID.fromString(choiceId), draft);
                                case "delete" -> LkjBranchEdits.delete(
                                        project, q.route(), tracks.getFirst(),
                                        UUID.fromString(choiceId));
                                default -> throw new IllegalArgumentException("支线操作无效");
                            };
                    if (!result.accepted()) throw new IllegalArgumentException(result.problem());
                    project = result.project();
                    status = "支线记录已更新（未保存）";
                }
                case DELETE -> {
                    project =
                            LkjProjectEdits.delete(
                                    project,
                                    q.route(),
                                    LkjProjectEdits.Kind.valueOf(v.get(0)),
                                    Integer.parseInt(v.get(1)));
                    status = "记录已删除（未保存）";
                }
                case UNDO -> {
                    if (undo.isEmpty()) throw new IllegalStateException("没有可撤销的编辑");
                    project = undo.pop();
                    status = "已撤销编辑（未保存）";
                }
                case DISK -> {
                    directory = v.get(0);
                    volume.list(directory);
                    status = "已读取工作盘";
                }
                case WRITE_CARD, READ_CARD -> {
                    if (slot == null) throw new IllegalStateException("请打开卡片管理软件");
                    slot.validate(p.getServer());
                    for (var name : v) {
                        WorkFiles.validName(name);
                        queue.add(name);
                    }
                    if (queue.isEmpty()) throw new IllegalArgumentException("请选择文件");
                    writing = q.operation() == Operation.WRITE_CARD;
                    completed = 0;
                    total = queue.size();
                    current = queue.peek();
                    status = writing ? "工作盘 → IC卡" : "IC卡 → 工作盘";
                }
                case DELETE_CARD -> {
                    for (var name : v) LkjCardService.deleteFile(p.getServer(), slot, name);
                    status = "已删除所选卡内文件";
                }
                case DELETE_DISK -> {
                    for (var name : v) {
                        WorkFiles.validName(name);
                        volume.delete(directory + "/" + name);
                    }
                    status = "已删除所选工作盘文件";
                }
                case ERASE_CARD -> {
                    LkjCardService.erase(p.getServer(), slot);
                    status = "IC卡已擦除，卡片身份保留";
                }
                case CANCEL -> {
                    queue.clear();
                    status = "传输已取消；已完成 " + completed + "/" + total + " 文件保留";
                }
                default -> throw new IllegalArgumentException("操作不支持");
            }
            if (q.operation() == Operation.NEW || q.operation() == Operation.OPEN) undo.clear();
            else if (project != previousProject && q.operation() != Operation.UNDO) {
                undo.push(previousProject);
                while (undo.size() > 50) undo.removeLast();
            }
        }

        void step(ServerPlayer p) {
            current = queue.peek();
            try {
                slot.validate(p.getServer());
                if (writing) {
                    var bytes = volume.read(directory + "/" + current);
                    LkjCardService.writeFile(
                            p.getServer(),
                            slot,
                            new WorkFiles.Entry(current, bytes, System.currentTimeMillis()));
                } else {
                    var file =
                            LkjCardService.open(p.getServer(), slot)
                                    .read(current)
                                    .orElseThrow(() -> new IOException("卡内文件已不存在"));
                    volume.write(directory + "/" + current, file.bytes());
                }
                completed++;
                queue.removeFirst();
                status =
                        queue.isEmpty()
                                ? "传输完成：" + completed + "/" + total
                                : "已完成 " + current + "（" + completed + "/" + total + "）";
            } catch (Exception failure) {
                queue.clear();
                status =
                        "部分完成 "
                                + completed
                                + "/"
                                + total
                                + "；失败文件 "
                                + current
                                + "："
                                + Objects.toString(failure.getMessage(), "传输失败");
            }
        }

        void send(ServerPlayer p, boolean open) {
            try {
                List<FileInfo> disk = List.of(), files = List.of();
                long cardContainerBytes = 0;
                String viewStatus = status;
                if (card) {
                    try {
                        disk = info(volume.list(directory));
                    } catch (Exception e) {
                        viewStatus += "\n工作盘读取失败：" + e.getMessage();
                    }
                    try {
                        files = info(LkjCardService.open(p.getServer(), slot).list());
                        cardContainerBytes = LkjCardService.containerSize(p.getServer(), slot);
                    } catch (Exception e) {
                        viewStatus += "\n读卡错误！" + e.getMessage();
                    }
                }
                PacketDistributor.sendToPlayer(
                        p,
                        new Snapshot(
                                id,
                                card,
                                open,
                                sequence,
                                LkjDataCodec.encodeProject(project),
                                projectPath,
                                directory,
                                disk,
                                files,
                                viewStatus,
                                completed,
                                total,
                                current,
                                !queue.isEmpty(),
                                cardContainerBytes, importOptions));
            } catch (IOException e) {
                p.sendSystemMessage(
                        net.minecraft.network.chat.Component.literal("状态发送失败：" + e.getMessage()));
            }
        }
    }

    private static List<FileInfo> info(List<WorkFiles.Entry> list) {
        return list.stream().map(e -> new FileInfo(e.name(), e.size(), e.modified())).toList();
    }

    private static String issues(List<LkjData.Issue> issues) {
        return issues.isEmpty()
                ? "检查通过"
                : issues.stream()
                        .limit(50)
                        .map(
                                i ->
                                        (i.severity() == LkjData.Severity.ERROR ? "错误 " : "提示 ")
                                                + i.location().replaceAll("\\([0-9a-f-]{36}\\)", "")
                                                + "："
                                                + i.message())
                        .collect(java.util.stream.Collectors.joining("\n"));
    }
}
