package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.GameTestPlayers;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.OverheadLineContactWireSource;
import cn.kycraft.lattice.content.line.LineNetwork;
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
        int baseline = net.lines().size();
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
        var wires = source.snapshot().wires().stream().filter(w -> w.wireRef().startsWith("line:")).toList();
        var types = new java.util.HashSet<ResourceLocation>();
        for (var contact : wires) {
            var insert = ContactLines.conductor(net, contact.wireRef()).orElseThrow();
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

    private static ItemStack item(String path, int count) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("kuayue", path)), count);
    }

    private static void use(ServerPlayer player, BlockPos pos) {
        player.setPos(Vec3.atCenterOf(pos).add(0, 0, 2));
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false);
        player.getMainHandItem().getItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
    }
}
