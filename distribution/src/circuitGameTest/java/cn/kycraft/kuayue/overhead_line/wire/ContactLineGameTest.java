package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.GameTestPlayers;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.OverheadLineContactWireSource;
import cn.kycraft.lattice.content.line.Line;
import cn.kycraft.lattice.content.line.LineNetwork;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Registered supports, multiple line types and survival inventory on a dedicated server. */
public final class ContactLineGameTest {
    /** Builds two fixed contact types on adjacent spans and dismantles each complete assembly. */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 200)
    public static void contactRun(GameTestHelper h) {
        var level = h.getLevel();
        var a = h.absolutePos(new BlockPos(2, 5, 2));
        var b = a.east(6);
        var c = b.east(6);
        var player = GameTestPlayers.player(h, "WireInstaller", a);
        var support = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:overhead_line_support_a1"));
        var net = LineNetwork.get(level);
        var existing = net.lines();
        int baseline = existing.size();
        for (var pos : new BlockPos[]{a, b, c}) level.setBlockAndUpdate(pos, support.defaultBlockState());
        var wire = item("electronic_wire", 1);
        var fe = item("fe_contact_wire", 1);
        h.assertTrue(!fe.isEmpty(), "Missing FE registration");
        player.setItemInHand(InteractionHand.MAIN_HAND, wire);
        use(player, a);
        use(player, b);
        player.setItemInHand(InteractionHand.MAIN_HAND, fe);
        use(player, b);
        use(player, c);
        h.assertTrue(wire.isEmpty() && fe.isEmpty() && net.lines().size() == baseline + 4,
                "Both contact types must install one carrier and one fixed line");
        var source = new OverheadLineContactWireSource(level.dimension());
        var refs = net.lines().stream().filter(l -> l.type().equals(ContactLines.CARRIER) && !existing.contains(l))
                .map(l -> ContactLines.reference(l.id())).toList();
        var wires = source.snapshot().wires().stream().filter(w -> refs.contains(w.wireRef())).toList();
        var types = new java.util.HashSet<ResourceLocation>();
        for (var contact : wires) {
            var insert = ContactLines.conductor(net, contact.wireRef(), contact.samples().getFirst()).orElseThrow();
            var pass = (cn.kycraft.lattice.content.line.Section.Pass) insert.route().getFirst();
            var carrier = net.line(pass.carrier());
            h.assertTrue(carrier.slots() == 1 && carrier.hideContents() && pass.slot() == 0 && insert.fixed(),
                    "Expected one hidden fixed slot");
            h.assertTrue(net.mate(insert.a().port()).isEmpty() && net.mate(insert.b().port()).isEmpty(),
                    "Incompatible contact systems spliced");
            h.assertTrue(contact.samples().equals(net.path(carrier.id()).points()), "Stale pantograph geometry");
            types.add(insert.type());
        }
        h.assertTrue(types.equals(java.util.Set.of(ContactLines.TRACTION, ResourceLocation.parse("kuayue:fe"))),
                "Wrong conductor types " + types);
        var removed = OverheadLineSync.removeOldestAt(level, c).orElseThrow();
        h.assertTrue(removed.refundStack().is(item("fe_contact_wire", 1).getItem()), "Expected the FE item back");
        h.assertTrue(net.lines().size() == baseline + 2, "Removing a span left a conductor behind");
        for (var pos : new BlockPos[]{a, b, c}) level.removeBlock(pos, false);
        h.assertTrue(net.lines().size() == baseline, "Dangling carrier");
        h.succeed();
    }

    /** Places two runners across three spans, then removes one by wrench and the other with its carrier. */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 200)
    public static void phaseInsulators(GameTestHelper h) {
        var level = h.getLevel();
        var net = LineNetwork.get(level);
        var original = net.lines();
        var support = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:overhead_line_support_a1"));
        var a = h.absolutePos(new BlockPos(2, 5, 2));
        var player = GameTestPlayers.player(h, "Insulator", a);
        var supports = new BlockPos[]{a, a.east(8), a.east(16), a.east(24)};
        for (var pos : supports) level.setBlockAndUpdate(pos, support.defaultBlockState());
        player.setItemInHand(InteractionHand.MAIN_HAND, item("electronic_wire", 3));
        for (int i = 1; i < supports.length; i++) {
            use(player, supports[i - 1]);
            use(player, supports[i]);
        }
        var spans = net.lines().stream().filter(line -> line.type().equals(ContactLines.CARRIER)
                && !original.contains(line)).toList();
        h.assertTrue(spans.size() == 3, "Expected three contact spans");
        var stack = item("phase_insulator", 3);
        h.assertTrue(!stack.isEmpty(), "Missing phase insulator item");
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var first = spans.getFirst();
        var last = spans.getLast();
        var mid = net.fixedInsert(spans.get(1).id(), 0).orElseThrow();
        var aimPoint = aim(net, player, first);
        var barrier = BlockPos.containing(aimPoint.add(0, 0, 1));
        var previous = level.getBlockState(barrier);
        level.setBlockAndUpdate(barrier, Blocks.STONE.defaultBlockState());
        h.assertTrue(!PhaseInsulator.use(player, InteractionHand.MAIN_HAND) && stack.getCount() == 3,
                "Installed through an obstruction");
        level.setBlockAndUpdate(barrier, previous);
        clickWire(h, net, player, first);
        clickWire(h, net, player, first);
        h.assertTrue(stack.getCount() == 2, "Overlapping placement consumed a second item");
        clickWire(h, net, player, last);
        h.assertTrue(stack.getCount() == 1, "Survival must consume one item per insulator");
        var source = new OverheadLineContactWireSource(level.dimension());
        var snapshot = source.snapshot();
        for (var span : new Line[]{first, last}) {
            var path = net.path(span.id());
            var point = path.at(path.length() / 2);
            var ref = ContactLines.reference(span.id());
            var surface = snapshot.wires().stream().filter(w -> w.wireRef().equals(ref)).findFirst().orElseThrow();
            h.assertTrue(source.insulated(surface, point) && ContactLines.conductor(net, ref, point).isEmpty(),
                    "The bow should ride the runner without finding a conductor");
            h.assertTrue(net.line(span.id()).attachments().size() == 1, "Expected a single fitting");
            var left = net.fixedInsertAt(span.id(), 0, 0).orElseThrow();
            var right = net.fixedInsertAt(span.id(), 0, path.length()).orElseThrow();
            h.assertTrue(!left.id().equals(right.id()), "Conductor was not split");
        }
        h.assertTrue(net.mate(mid.a().port()).isPresent() && net.mate(mid.b().port()).isPresent(),
                "Middle span lost a through joint");
        var part = stack.getItem();
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        int before = player.getInventory().countItem(part);
        clickWire(h, net, player, first);
        h.assertTrue(player.getInventory().countItem(part) == before + 1 && net.fixedInsert(first.id(), 0).isPresent(),
                "Wrench must reclaim the fitting and rejoin the pieces");
        var pole = supports[3];
        player.setPos(Vec3.atCenterOf(pole).add(0, 0, 2));
        player.setShiftKeyDown(true);
        var hit = new BlockHitResult(Vec3.atCenterOf(pole), Direction.SOUTH, pole, false);
        ((IWrenchable) support).onSneakWrenched(level.getBlockState(pole),
                new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pole).inflate(2));
        h.assertTrue(drops.stream().filter(drop -> drop.getItem().is(part))
                .mapToInt(drop -> drop.getItem().getCount()).sum() == 1, "Missing or duplicated insulator drop");
        h.assertTrue(net.find(last.id()).isEmpty() && net.members(last.id()).isEmpty(), "Orphaned fitting or piece");
        for (var pos : supports) level.removeBlock(pos, false);
        h.assertTrue(net.lines().equals(original), "Span teardown left line records");
        h.succeed();
    }

    private static Vec3 aim(LineNetwork net, ServerPlayer player, Line carrier) {
        var path = net.path(carrier.id());
        var point = path.at(path.length() / 2);
        player.setPos(point.add(0, -player.getEyeHeight(), 2));
        player.setXRot(0);
        player.setYRot(180);
        player.setYHeadRot(180);
        return point;
    }

    private static void clickWire(GameTestHelper h, LineNetwork net, ServerPlayer player, Line carrier) {
        var point = aim(net, player, carrier);
        var click = NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
        if (!click.isCanceled()) {
            var eye = player.getEyePosition();
            var hit = player.pick(player.blockInteractionRange(), 1, false);
            h.fail("Missed " + point + " holding " + player.getMainHandItem() + " eye " + eye + " hit "
                    + hit.getLocation() + " type " + hit.getType() + " build " + player.mayBuild() + " interact "
                    + player.serverLevel().mayInteract(player, BlockPos.containing(point)) + " sweep "
                    + net.sweep(eye, hit.getLocation(), .15));
        }
    }

    private static ItemStack item(String path, int count) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("kuayue", path)), count);
    }

    private static void use(ServerPlayer player, BlockPos pos) {
        player.setPos(Vec3.atCenterOf(pos).add(0, 0, 2));
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false);
        player.getMainHandItem().getItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
    }
}
