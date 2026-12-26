package cn.kycraft.kuayue.driving;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.TrainConsist;
import com.lycoris.loconautics.trainphysics.state.SableTrainRegistry;
import com.lycoris.loconautics.trainphysics.drive.TrainPropulsion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.gametest.framework.GameTestHelper;

/** Assertions run on the installed devices of the physical collector GameTest. */
public final class LkjPerformanceProbe {
    private LkjPerformanceProbe() {}

    static final class Operator extends net.neoforged.neoforge.common.util.FakePlayer {
        final java.util.List<net.minecraft.network.chat.Component> messages = new java.util.ArrayList<>();

        Operator(net.minecraft.server.level.ServerLevel level) {
            super(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "scale-test"));
            setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, MonitorModule.CARRIAGE_SCALE.toStack());
        }

        @Override
        public void sendSystemMessage(net.minecraft.network.chat.Component message) {
            messages.add(message);
        }
    }

    /** Measure the actual assembled body before the fixture derails it. */
    public static void weigh(GameTestHelper helper, ServerSubLevel body, net.minecraft.core.BlockPos pos) {
        var player = new Operator(body.getLevel());
        player.setPos(body.logicalPose().transformPosition(pos.getCenter()).add(0, -1, 2));
        var event = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock(
                player, net.minecraft.world.InteractionHand.MAIN_HAND, pos,
                new net.minecraft.world.phys.BlockHitResult(pos.getCenter(), net.minecraft.core.Direction.SOUTH, pos, false));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
        helper.assertTrue(event.isCanceled() && player.messages.size() == 1, "Scale click was not handled");
        var masses = LkjLoconautics.weigh(body.getLevel(), body.getUniqueId());
        helper.assertTrue(masses.size() == 1 && masses.getFirst() > 0
                && masses.getFirst() == TrainConsist.subLevelMass(body), "Incorrect carriage scale reading");
        var message = player.messages.getFirst().getContents();
        helper.assertTrue(message instanceof net.minecraft.network.chat.contents.TranslatableContents text
                && text.getKey().endsWith(".sable")
                && text.getArgs()[1].equals(String.format(java.util.Locale.ROOT, "%.2f", masses.getFirst())),
                "Scale output disagrees with body mass");
        System.out.println("LKJ_SCALE right click mass=" + masses.getFirst());
        checkTraction(helper, SableTrainRegistry.bySubLevel(body.getUniqueId()));
    }

    /** Exercise the two acceleration channels on detached test carts, without moving the fixture. */
    private static void checkTraction(GameTestHelper helper, SableTrain vehicle) {
        for (boolean physics : new boolean[] {false, true}) {
            var cart = new SableTrain(java.util.UUID.randomUUID(), vehicle.level(), vehicle.car(), physics);
            cart.setPowered(true);
            cart.setTargetSpeed(1);
            cart.setAccel(1.25 * TrainPropulsion.MPS2_TO_BPT2);
            var rates = LkjLoconautics.ratings(cart, .75);
            helper.assertTrue(Math.abs(rates.acceleration() - (physics ? .75 : 1.25)) < 1e-8
                            && rates.braking() == TrainPropulsion.brakeDecelLimit(),
                    "Wrong source or units for traction: " + rates);
            cart.setBrakeHold(true);
            cart.setAccel(60 * TrainPropulsion.MPS2_TO_BPT2);
            helper.assertTrue(LkjLoconautics.ratings(cart, .75).source().equals("航空学 基准"),
                    "Holding brake incorrectly reported as traction");
            System.out.println("LKJ_TRACTION controlled input " + rates);
        }
    }

    /** Check the host's selected source after the acquisition phase. */
    public static void verify(GameTestHelper helper, LkjMonitorHost host) {
        var fields = host.maintenanceFields();
        helper.assertTrue(fields.getLast().startsWith("航空学")
                && Long.parseLong(fields.get(LkjPerformance.BRAKE))
                        == Math.round(TrainPropulsion.brakeDecelLimit() * 100),
                "Host did not use Loconautics performance: " + fields);
        System.out.println("LKJ_PERFORMANCE " + fields);
    }
}
