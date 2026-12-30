package cn.kycraft.kuayue.overhead_line.pantograph.entity;

import cn.kycraft.kuayue.overhead_line.pantograph.config.PantographConfig;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.ContactQuery;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.ContactSpatialIndex;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.ContactQueryResult;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.OverheadLineContactWireSource;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.PantographLocalFrame;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.ContactInput;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.MechanismSolution;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographController;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMappingCache;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMechanism;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographEvent;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMechanicalState;
import cn.kycraft.kuayue.overhead_line.pantograph.power.PantographPowerController;
import cn.kycraft.kuayue.overhead_line.pantograph.power.PowerSource;
import cn.kycraft.kuayue.overhead_line.pantograph.power.PantographConnection;
import cn.kycraft.kuayue.overhead_line.pantograph.network.PantographArcPayload;
import cn.kycraft.kuayue.overhead_line.wire.ContactLines;
import cn.kycraft.kuayue.overhead_line.wire.ContactIce;
import cn.kycraft.lattice.content.line.LineNetwork;
import net.minecraft.resources.ResourceKey;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Live server runtime of one pantograph (placed block or contraption actor):
 * mechanical controller, contact query and the electrical port, driven exactly once per server
 * tick by its owner.
 *
 * <p>Every runtime starts from a clean contact/power state: only mechanical state is restored from
 * the snapshot, so a reload, chunk unload or re-tracking never reuses stale wire contact or stale
 * available power; both are re-queried on the next tick.</p>
 */
public final class PantographServerState {
    /** Ticks the controller keeps its state while the contact query is unavailable. */
    public static final int DEFAULT_UNAVAILABLE_HOLD_TICKS = 20;

    private final PantographConfig config;
    private final PantographIdentity identity;
    private final ResourceKey<Level> dimension;
    private final PantographController controller;
    // Server thread only. The index holds the world weakly and the source only stores its key.
    private static final java.util.Map<ServerLevel, ContactSpatialIndex> INDICES = new java.util.WeakHashMap<>();
    private ContactQuery contactQuery;
    private long lastTick = Long.MIN_VALUE;
    private final ContactQuery.Parameters queryParameters;
    private final PantographPowerController power;
    private final ContactArcing arcing = new ContactArcing();
    private final PantographConnection connection = new PantographConnection();
    @Nullable
    private PantographMechanism mechanism;
    @Nullable
    private Vec3 previousHeadWorld;
    @Nullable
    private ContactQueryResult lastResult;
    @Nullable
    private String wireRef;

    public PantographServerState(PantographConfig config, PantographIdentity identity,
                                 ResourceKey<Level> dimension,
                                 @Nullable PantographControllerSnapshot restored) {
        if (config == null || identity == null || dimension == null) {
            throw new IllegalArgumentException("config, identity and dimension are required");
        }
        this.config = config;
        this.identity = identity;
        this.dimension = dimension;
        this.controller = PantographController.restore(
                config.motion(),
                config.limits().minHeight(),
                config.limits().maxHeight(),
                config.bowContact().contactTolerance(),
                config.bowContact().detachTolerance(),
                DEFAULT_UNAVAILABLE_HOLD_TICKS,
                restored == null ? null : restored.detached());
        this.queryParameters = ContactQuery.Parameters.of(
                config.bowContact().slidingPlateWidth(),
                config.bowContact().bowAngleWidth(),
                config.bowContact().contactTolerance(),
                config.bowContact().detachTolerance(), config.bowContact().stripSpacing());
        this.power = new PantographPowerController(identity, PowerSource.NONE);
    }

    public PantographConfig config() {
        return config;
    }

    public PantographIdentity identity() {
        return identity;
    }

    public ResourceKey<Level> dimension() {
        return dimension;
    }

    public PantographController controller() {
        return controller;
    }

    public PantographPowerController power() {
        return power;
    }

    public PantographControllerSnapshot snapshot() {
        return controller.snapshot();
    }

    @Nullable
    public String wireRef() {
        return wireRef;
    }

    @Nullable
    public ContactQueryResult lastResult() {
        return lastResult;
    }

    /** Current raise command. */
    public boolean isRaisedCommand() {
        return controller.isRaisedCommand();
    }

    /** Changes the raise command; the command itself does not tick the mechanism. */
    public void setRaised(boolean raised) {
        if (raised != controller.isRaisedCommand()) {
            connection.reset();
            if (!raised) power.updateContact(controller.isInContact(), false);
        }
        controller.setRaised(raised);
    }

    /**
     * Advances the mechanical controller by exactly one tick using a fresh contact query.
     *
     * @param level server level used as the query world identity and clock source
     * @param frame world frame of this pantograph for the current tick
     * @return the mechanical events produced by this tick
     */
    public List<PantographEvent> tick(ServerLevel level, PantographLocalFrame frame) {
        if (lastTick == level.getGameTime()) return List.of();
        lastTick = level.getGameTime();
        if (contactQuery == null) {
            var index = INDICES.computeIfAbsent(level,
                    world -> new ContactSpatialIndex(new OverheadLineContactWireSource(world.dimension())));
            contactQuery = new ContactQuery(index);
        }
        double queryHeight = controller.getCurrentHeight();
        Vec3 headLocal = headLocal(queryHeight);
        var centered = frame.withOrigin(frame.origin().add(frame.right().scale(headLocal.x)));
        ContactQueryResult result = contactQuery.query(level,
                new ContactQuery.Pose(centered, queryHeight, headLocal.z, previousHeadWorld),
                queryParameters, level.getGameTime());
        previousHeadWorld = frame.toWorld(headLocal);
        lastResult = result;
        boolean ready = connection.tick(level, identity, previousHeadWorld, controller.isRaisedCommand(),
                controller.isInContact() && result.currentCollecting()
                        && Math.abs(queryHeight - result.targetHeight()) <= config.bowContact().contactTolerance());
        ContactInput input = switch (result.kind()) {
            case FOUND -> ContactInput.found(result.targetHeight(), ready && result.currentCollecting() && result.isEnergized());
            case ABSENT -> ContactInput.absent();
            case UNAVAILABLE -> ContactInput.unavailable();
        };
        List<PantographEvent> events = controller.tick(input);
        wireRef = result.wireRef();
        if (identity.isTrain() && arcing.tick(lastTick, frame.origin(), controller.isRaisedCommand(),
                controller.isInContact(), result,
                () -> ContactLines.nearInsulator(LineNetwork.get(level), result.wireRef(), result.contactPoint(), .35),
                () -> sweepIce(level), level.random::nextDouble)) {
            Vec3 point = result.contactPoint();
            PacketDistributor.sendToPlayersNear(level, null, point.x, point.y, point.z, 64,
                    new PantographArcPayload(dimension.location(), point, arcing.travelDirection(), lastTick ^ identity.pos().asLong()));
        }
        // Electrical values follow the mechanical result; without a supply the port stays unavailable
        // with zero available power.
        power.updateContact(controller.isInContact(), controller.isEnergized());
        return events;
    }

    private int sweepIce(ServerLevel level) {
        var network = LineNetwork.get(level);
        int severity = 0;
        for (var slide : contactQuery.slides())
            severity += ContactIce.sweep(network, slide.wireRef(), slide.from(), slide.to());
        return severity;
    }

    /**
     * Local position of the bow head centre used for querying: x lateral, y height (the
     * controller's contact reference height), z longitudinal. The longitudinal offset is the
     * mechanism's actual E point at this height plus the configured
     * {@code bowContact.bowHeadOffset.z}, never a hardcoded zero.
     */
    private Vec3 headLocal(double height) {
        MechanismSolution solution = mechanism().poseForHeight(height).solution();
        return new Vec3(solution.contactPoint().x(), height, solution.contactPoint().z());
    }

    private PantographMechanism mechanism() {
        if (mechanism == null) {
            mechanism = PantographMappingCache.shared().get(config.toMechanismParameters());
        }
        return mechanism;
    }

    /** Interaction/contact facts for diagnostics and tests. */
    public PantographMechanicalState mechanicalState() {
        return controller.getMechanicalState();
    }

    public boolean isInContact() {
        return controller.isInContact();
    }

    public boolean isEnergized() {
        return controller.isEnergized();
    }
}
