package cn.kycraft.kuayue.interlocking.signal.turnout;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.*;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

public final class LogicalTurnoutBlockEntity extends SmartBlockEntity {
    public static final SoundEvent MOTOR =
            SoundEvent.createVariableRangeEvent(ResourceLocation.parse("kuayue:turnout_motor"));
    TurnoutItem.Selection selection;
    BlockPos parent;
    boolean connected;
    boolean follower, slip;
    int stroke, previous;
    boolean cranked, powered, reverse, root;
    PointMachine.Phase phase = PointMachine.Phase.SEATED;
    private int manualTicks;
    private long turnAt = Long.MIN_VALUE;
    private CompoundTag savedMotor;
    private CompoundTag savedGroup;
    private UUID groupId;
    private long changedAt;
    private boolean refreshTrack = true;
    private TrackTargetingBehaviour<LogicalTurnout> edgeTarget;

    @Override
    public void invalidate() {
        TurnoutTrackEvent.send(this, false);
        super.invalidate();
    }

    public LogicalTurnoutBlockEntity(BlockPos pos, BlockState state) {
        super(SignalModule.LOGICAL_TURNOUT.getBlockEntity().getEntry(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        edgeTarget =
                new TrackTargetingBehaviour<>(this, LogicalTurnout.type()) {
                    @Override
                    public LogicalTurnout getEdgePoint() {
                        var d = turnout();
                        return d == null ? null : d.group();
                    }

                    @Override
                    public void tick() {}

                    @Override
                    public void invalidateEdgePoint(CompoundTag migrationData) {
                        if (migrationData != null) {
                            savedGroup = migrationData.copy();
                            setChanged();
                        }
                    }
                };
        behaviours.add(edgeTarget);
    }

    public String role() {
        if (slip) return follower ? "心轨机" : "尖轨机";
        return follower ? "从机" : root ? "首台主机" : "主机";
    }

    /** The local movable frog or switch actuator. Ordinary followers mirror the master. */
    public PointMachine actuator(LogicalTurnout.Drive drive) {
        return drive.actuator(follower);
    }

    private TrackGraph graph() {
        return selection == null || level == null || level.isClientSide
                ? null
                : Create.RAILWAYS.getGraph(level, selection.site());
    }

    private LogicalTurnout group(TrackGraph g) {
        return g == null || selection == null ? null : LogicalTurnout.at(g, selection.site());
    }

    public LogicalTurnout.Drive turnout() {
        var group = group(graph());
        if (group == null || parent == null) return null;
        var motor = group.drive(selection.slot());
        if (motor == null) return null;
        return follower
                ? (parent.equals(motor.pos) ? motor : null)
                : (motor.pos.equals(worldPosition) && parent.equals(group.blockEntityPos)
                        ? motor
                        : null);
    }

    static String check(
            net.minecraft.world.level.Level level,
            TrackGraph graph,
            SwitchGeometry shape,
            int slot,
            BlockPos pos) {
        var group = LogicalTurnout.at(graph, shape.site());
        if (group == null) return "";
        if (group.geometry(graph) == null) return "道岔已变化，请检查首台主机";
        String error = group.check(slot, pos);
        if (!error.isEmpty()) return error;
        if (group.blockEntityPos.equals(pos)) return "";
        var unit = group.drive(slot);
        var target = unit == null ? group.blockEntityPos : unit.pos;
        if (!level.hasChunkAt(target)
                || !(level.getBlockEntity(target) instanceof LogicalTurnoutBlockEntity host)
                || host.follower
                || host.turnout() != (unit == null ? group.rootDrive() : unit))
            return "请检查主机 " + target.toShortString();
        return "";
    }

    private LogicalTurnout.Drive registerChild(TrackGraph g, LogicalTurnoutBlockEntity child) {
        var m = turnout();
        if (m == null
                || !m.group().active()
                || follower
                || !child.parent.equals(worldPosition)
                || !selection.site().equals(child.selection.site())) return null;
        int index = child.selection.slot();
        if (child.follower ? index != m.slot : !root || m.group().drive(index) != null) return null;
        if (!m.group().check(index, child.worldPosition).isEmpty()) return null;
        return m.group().register(g, index, child.worldPosition);
    }

    void attach(TrackGraph g, SwitchGeometry shape, int slot) {
        selection = TurnoutItem.Selection.of(shape, g, slot);
        var point = group(g);
        root = point == null || point.blockEntityPos.equals(worldPosition);
        var old = point == null ? null : point.drive(slot);
        follower = !root && old != null;
        parent = root ? worldPosition : follower ? old.pos : point.blockEntityPos;
        LogicalTurnout.Drive machine;
        if (root) {
            if (groupId == null) groupId = UUID.randomUUID();
            machine =
                    point == null
                            ? LogicalTurnout.install(
                                            g, shape, slot, worldPosition, groupId)
                                    .rootDrive()
                            : point.register(g, slot, worldPosition);
        } else {
            machine =
                    ((LogicalTurnoutBlockEntity) level.getBlockEntity(parent))
                            .registerChild(g, this);
        }
        groupId = machine.group().getId();
        sync(Objects.requireNonNull(machine));
    }

    @Override
    public void lazyTick() {
        var g = graph();
        if (parent == null || g == null) return;
        var point = group(g);
        var m = turnout();
        if (m == null) {
            var shape = SwitchGeometry.find(g, selection.site());
            if (shape == null
                    || shape.count() != selection.count()
                    || shape.normal() != selection.normal()
                    || shape.axis().dot(selection.axis()) < .999) return;
            boolean restoredGroup = false;
            if (root) {
                if (point != null) return;
                UUID id = groupId != null ? groupId : UUID.randomUUID();
                var installed = LogicalTurnout.install(g, shape, selection.slot(), worldPosition, id);
                if (savedGroup != null && level != null) {
                    installed.read(savedGroup, level.registryAccess(), true, DimensionPalette.read(savedGroup));
                    savedGroup = null;
                    restoredGroup = true;
                }
                groupId = installed.getId();
                m = installed.rootDrive();
                if (m == null) return;
            } else {
                if (!level.hasChunkAt(parent)
                        || !(level.getBlockEntity(parent)
                                instanceof LogicalTurnoutBlockEntity host)) return;
                m = host.registerChild(g, this);
                if (m == null) return;
            }
            if (!restoredGroup && (!follower || m.group().doubleSlip()) && savedMotor != null)
                actuator(m).load(savedMotor);
            if (restoredGroup) sync(m);
        }
        if (follower && !m.followers.contains(worldPosition)) {
            if (!m.group().check(m.slot, worldPosition).isEmpty()) return;
            m.group().register(g, m.slot, worldPosition);
            if (m.group().doubleSlip() && savedMotor != null) actuator(m).load(savedMotor);
        }
        var local = actuator(m);
        if (savedMotor == null || slip != m.group().doubleSlip()
                || local.stroke() != stroke
                || connected != m.active()
                || phase != local.phase()
                || cranked != local.cranked()) sync(m);
    }

    void detach() {
        var g = graph();
        var group = group(g);
        if (group == null || parent == null) return;
        var m = turnout();
        if ((!follower || slip) && m != null && actuator(m).cranked())
            net.minecraft.world.level.block.Block.popResource(
                    level, worldPosition, SignalModule.CRANK.getEntry().getDefaultInstance());
        group.detach(g, selection.slot(), worldPosition);
        parent = null;
    }

    private UUID pendingPlayer;
    private int pendingExit;
    private long confirmUntil;

    /** Wrench use: the first click names the new normal exit, the second within 5 s confirms. */
    String wrench(UUID player) {
        var g = graph();
        var t = turnout();
        var group = group(g);
        if (t == null || group == null || follower) return "请在本方向主机上操作";
        var shape = group.geometry(g);
        if (shape == null) return "道岔已变化，请检查首台主机";
        int next = (group.normalExit() + 1) % (shape.count() + 1);
        long now = level.getGameTime();
        if (!player.equals(pendingPlayer) || pendingExit != next || now > confirmUntil) {
            pendingPlayer = player;
            pendingExit = next;
            confirmUntil = now + 100;
            return "再次右键扳手确认：定位改为第 " + (next + 1) + " 口";
        }
        pendingPlayer = null;
        var error = group.setNormalExit(g, next);
        return error.isEmpty() ? "定位已改为第 " + (next + 1) + " 口" : error;
    }

    void turn() {
        var t = turnout();
        if (t == null || follower && !slip) return;
        var local = actuator(t);
        if (!local.cranked() || local.damaged()) return;
        boolean continuing = turnAt != Long.MIN_VALUE && level.getGameTime() - turnAt <= 6;
        turnAt = level.getGameTime();
        if (!local.moving() && local.proof() != TurnoutLogic.Position.UNKNOWN) {
            if (continuing) return;
            reverse = local.stroke() == 0;
        }
        manualTicks = 6;
    }

    @Override
    public void tick() {
        super.tick();
        if (level.isClientSide
                && !follower
                && selection != null
                && (refreshTrack || (level.getGameTime() + worldPosition.asLong()) % 10 == 0)) {
            TurnoutTrackEvent.send(this, connected);
            refreshTrack = false;
        }
        if (manualTicks > 0) {
            manualTicks--;
            var t = turnout();
            if (t != null && actuator(t).cranked()) actuator(t).turnHandle(reverse);
            else manualTicks = 0;
        }
        if (powered
                && !level.isClientSide
                && level.getGameTime() > changedAt
                && (level.getGameTime() - changedAt) % 8 == 0
                && turnout() != null)
            level.playSound(
                    null, worldPosition, MOTOR, SoundSource.BLOCKS, .62f, reverse ? 1f : .94f);
    }

    void sync(LogicalTurnout.Drive t) {
        if (parent == null
                || selection == null
                || t.slot != selection.slot()
                || !t.group().site.equals(selection.site())
                || !(follower ? parent : worldPosition).equals(t.pos)) return;
        connected = t.active();
        slip = t.group().doubleSlip();
        int logical = t.group().normalExit();
        if (logical >= 0 && logical != selection.normal()) selection = selection.withNormal(logical);
        var m = actuator(t);
        if (savedMotor != null
                && phase != m.phase()
                && (m.phase() == PointMachine.Phase.UNLOCKING
                        || m.phase() == PointMachine.Phase.SEATED)) {
            level.playSound(
                    null,
                    worldPosition,
                    m.moving() ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.IRON_TRAPDOOR_CLOSE,
                    SoundSource.BLOCKS,
                    .68f,
                    .7f);
        }
        if (powered != m.motor()) {
            changedAt = level.getGameTime();
            if (m.motor() && savedMotor != null)
                level.playSound(
                        null,
                        worldPosition,
                        MOTOR,
                        SoundSource.BLOCKS,
                        .62f,
                        m.reversing() ? 1f : .94f);
        }
        root = !follower && t.isRoot();
        stroke = m.stroke();
        phase = m.phase();
        cranked = m.cranked();
        powered = m.motor();
        reverse = m.reversing();
        savedMotor = m.save();
        setChanged();
        sendData();
    }

    @Override
    protected void write(CompoundTag n, HolderLookup.Provider r, boolean client) {
        super.write(n, r, client);
        if (parent == null || selection == null) return;
        n.putLong("Parent", parent.asLong());
        n.putBoolean("Connected", connected);
        selection.write(n);
        n.putBoolean("Follower", follower);
        if (slip) n.putBoolean("DoubleSlip", true);
        n.putBoolean("RootMachine", root);
        if (groupId != null) n.putUUID("GroupId", groupId);
        if (savedMotor != null) n.put("Machine", savedMotor.copy());
        if (!client && savedGroup != null) n.put("SavedGroup", savedGroup.copy());
    }

    @Override
    protected void read(CompoundTag n, HolderLookup.Provider r, boolean client) {
        super.read(n, r, client);
        if (!n.contains("Parent")) return;
        boolean update = client && parent != null;
        parent = BlockPos.of(n.getLong("Parent"));
        if (!update || connected != n.getBoolean("Connected")) refreshTrack = true;
        connected = n.getBoolean("Connected");
        selection = TurnoutItem.Selection.read(n);
        follower = n.getBoolean("Follower");
        slip = n.getBoolean("DoubleSlip");
        root = n.getBoolean("RootMachine");
        groupId = n.hasUUID("GroupId") ? n.getUUID("GroupId") : null;
        savedGroup = !client && n.contains("SavedGroup") ? n.getCompound("SavedGroup").copy() : null;
        if (n.contains("Machine")) {
            savedMotor = n.getCompound("Machine").copy();
            var m = new PointMachine();
            m.load(savedMotor);
            previous = update ? stroke : m.stroke();
            stroke = m.stroke();
            cranked = m.cranked();
            powered = m.motor();
            phase = m.phase();
            reverse = m.reversing();
            changedAt = level == null ? 0 : level.getGameTime();
        }
    }

    void previewStroke(int next, boolean crank) {
        previous = stroke;
        stroke = next;
        cranked = crank && next > 0 && next < PointMachine.END;
        changedAt = level.getGameTime();
    }

    float position(float partial) {
        return (level.getGameTime() == changedAt
                        ? previous + (stroke - previous) * partial
                        : stroke)
                / PointMachine.END;
    }
}
