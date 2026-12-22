package cn.kycraft.kuayue.coupling.air;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

class CarAirTest {
    static CarAir.Control drive(
            double nominal, double train, double independent, boolean emergency) {
        return new CarAir.Control(1, true, true, 900, nominal, train, independent, emergency);
    }

    static final CarAir.Control OFF = new CarAir.Control(0, true, false, 900, 500, 0, 0, false);
    static final CarAir.Control RUN = drive(500, 0, 0, false);

    static void run(CarAir air, CarAir.Control c, int ticks) {
        for (int i = 0; i < ticks; i++) air.tick(c);
    }

    static void link(CarAir.Chamber from, CarAir.Chamber to) {
        from.connect(to, 1);
        to.connect(from, 1);
    }

    @Test
    void separateTransfersCanCancelOutInTheSamePipe() {
        var front = new CarAir();
        var middle = new CarAir();
        var rear = new CarAir();
        var saved = new CompoundTag();
        saved.putDouble("Pipe", 500);
        front.read(saved);
        saved.putDouble("Pipe", 400);
        middle.read(saved);
        saved.putDouble("Pipe", 300);
        rear.read(saved);
        double received = middle.pipe.connect(front.pipe, 1);
        double sent = middle.pipe.connect(rear.pipe, 1);
        assertTrue(received > 0);
        assertEquals(-received, sent);
        middle.pipe.commit();
        assertEquals(400, middle.trainPipe());
        assertTrue(middle.pipe.vent(1) < 0);
        assertEquals(0, new CarAir().pipe.vent(1), 1e-10);
    }

    @Test
    void noAirNoForceAndNoSelfCharging() {
        var car = new CarAir();
        run(car, new CarAir.Control(0, true, true, 900, 500, 1, 1, true), 900);
        assertEquals(0, car.force());
        assertEquals(0, car.trainPipe());
        run(car, new CarAir.Control(1, false, false, 900, 500, 0, 0, false), 3600);
        assertEquals(0, car.trainPipe());
        assertEquals(900, car.mainTank(), .1);
        assertFalse(car.pumping());
        run(car, OFF, 500);
        // Isolating the pump still allows the auxiliary reservoir to draw down the tank.
        assertEquals(900 * 620, 620 * car.mainPipe() + 80 * car.auxiliary(), .1);
        for (int i = 0; i < 500; i++) {
            car.main.vent(1);
            car.tick(RUN);
        }
        assertTrue(car.pumping());
    }

    @Test
    void serviceReleaseAndIndependentAreSeparateAtBothNominals() {
        for (double nominal : new double[] {500, 600}) {
            var car = new CarAir();
            var release = drive(nominal, 0, 0, false);
            run(car, release, 4400);
            assertEquals(nominal, car.trainPipe(), .25);
            assertEquals(0, car.cylinder(), .1);
            var application = drive(nominal, 1, 0, false);
            car.tick(application);
            assertTrue(car.force() < .01);
            run(car, application, 220);
            assertEquals(nominal == 500 ? 360 : 430, car.trainPipe(), .25);
            assertEquals(nominal == 500 ? 350 : 420, car.cylinder(), 1);
            assertFalse(car.emergency());
            run(car, release, 260);
            assertEquals(0, car.force(), .01);
            run(car, drive(nominal, 0, 1, false), 150);
            assertEquals(300, car.cylinder(), .25);
            assertEquals(nominal, car.trainPipe(), .1);
            run(car, drive(nominal, 0, 0, true), 80);
            assertTrue(car.emergency());
            assertEquals(0, car.trainPipe());
            assertEquals(450, car.cylinder(), 1);
            run(car, release, 340);
            assertEquals(0, car.force(), .01);
            assertFalse(car.emergency());
        }
    }

    @Test
    void singlePipeChargesAndPropagatesEmergencyWithNoJumper() {
        var loc = new CarAir();
        var coach = new CarAir();
        for (int i = 0; i < 4600; i++) {
            link(loc.pipe, coach.pipe);
            coach.tick(OFF);
            loc.tick(RUN);
        }
        assertEquals(500, coach.trainPipe(), 1);
        assertEquals(500, coach.auxiliary(), 1);
        assertEquals(0, coach.mainPipe());
        assertEquals(0, coach.force());
        coach.pipe.vent(1);
        coach.tick(OFF);
        assertTrue(coach.emergency());
        for (int i = 0; i < 80; i++) {
            link(loc.pipe, coach.pipe);
            coach.tick(OFF);
            loc.tick(RUN);
        }
        assertTrue(loc.emergency());
        assertTrue(coach.force() > .8);
        var tag = new CompoundTag();
        coach.write(tag);
        var restored = new CarAir();
        restored.read(tag);
        for (int i = 0; i < 400; i++) {
            coach.tick(OFF);
            restored.tick(OFF);
            assertEquals(coach.force(), restored.force());
            assertEquals(coach.trainPipe(), restored.trainPipe());
        }
    }

    @Test
    void crossFeedsActualVolumesAndDoesNotRelayBraking() {
        var loc = new CarAir();
        var coach = new CarAir();
        for (int i = 0; i < 5000; i++) {
            link(loc.main, coach.pipe);
            link(loc.pipe, coach.main);
            loc.tick(i < 4700 ? RUN : drive(500, 1, 0, false));
            coach.tick(OFF);
        }
        assertEquals(360, coach.mainPipe(), .2);
        assertTrue(coach.trainPipe() > 750);
        // A high-pressure feed overcharges the coach. The small governor pressure drop
        // can cause an unintended application, but it does not follow the driver.
        assertTrue(coach.force() < .15);
        assertEquals(350, loc.cylinder(), 1);
    }

    @Test
    void exchangeConservesAirAndCannotJumpAnIntermediateCar() {
        var loc = new CarAir();
        var middle = new CarAir();
        var end = new CarAir();
        run(loc, RUN, 4400);
        var isolated = new CarAir.Control(0, false, false, 900, 500, 0, 0, false);
        link(loc.main, middle.pipe);
        link(middle.pipe, end.pipe);
        var start = 20 * loc.mainPipe();
        loc.tick(isolated);
        middle.tick(isolated);
        end.tick(isolated);
        assertEquals(0, end.trainPipe());
        assertEquals(
                start + 600 * (900 - loc.mainTank()),
                20 * loc.mainPipe() + 16 * middle.trainPipe(),
                .1);
    }

    @Test
    void compressorOnlyCarDoesNotProvideAppliedBrakeFeedback() {
        var lines = new cn.kycraft.lattice.create.content.train.circuit.CircuitLines();
        var air = new CarAir();
        var compressor =
                lines.provide(
                        cn.kycraft.lattice.create.content.train.circuit.CircuitLines.COMPRESSOR,
                        () -> 1);
        var feedback = CarriageAir.syncBrakeFeedback(lines, null, air);
        assertNull(feedback);
        assertFalse(
                lines.driven(
                        cn.kycraft.lattice.create.content.train.circuit.CircuitLines.APPLIED_BRAKE));

        var distributor =
                lines.provide(
                        cn.kycraft.lattice.create.content.train.circuit.CircuitLines.DISTRIBUTOR,
                        () -> 1);
        feedback = CarriageAir.syncBrakeFeedback(lines, feedback, air);
        assertNotNull(feedback);
        assertTrue(
                lines.driven(
                        cn.kycraft.lattice.create.content.train.circuit.CircuitLines.APPLIED_BRAKE));

        distributor.close();
        feedback = CarriageAir.syncBrakeFeedback(lines, feedback, air);
        assertNull(feedback);
        assertFalse(
                lines.driven(
                        cn.kycraft.lattice.create.content.train.circuit.CircuitLines.APPLIED_BRAKE));
        compressor.close();
    }
}
