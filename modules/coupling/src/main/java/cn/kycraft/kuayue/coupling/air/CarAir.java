package cn.kycraft.kuayue.coupling.air;

import net.minecraft.nbt.CompoundTag;

/**
 * One car at 20 Hz. Gauge pressures in kPa, volumes in litres. Transfers exchange pV at fixed
 * temperature. A valve cannot create air and a check valve cannot back-feed its source. Effective
 * volumes and orifices are gameplay values, not a drawing of a particular valve.
 */
public final class CarAir {
    public static final class Chamber {
        private final double litres;
        private double pressure;
        private double exchange;

        Chamber(double litres) {
            this.litres = litres;
        }

        public double kPa() {
            return pressure;
        }

        void exhaust(double target, double rate) {
            if (pressure > target) pressure = Math.max(target, pressure - rate / 20);
        }

        void charge(Chamber source, double target, double rate) {
            if (pressure >= target || pressure >= source.pressure) return;
            double limit = (source.pressure - pressure) / (1 / litres + 1 / source.litres);
            double pv = Math.min(limit, litres * Math.min(target - pressure, rate / 20));
            source.pressure -= pv / source.litres;
            pressure += pv / litres;
        }

        // Read frozen pressures. The peer performs the reciprocal calculation on its own CDS.
        double connect(Chamber peer, int branches) {
            return transfer(
                    (peer.pressure - pressure) * Math.min(litres, peer.litres) * .42 / branches);
        }

        double vent(int branches) {
            return transfer(-pressure * litres * .22 / branches);
        }

        // Return this connection's signed pV, even if another port cancels it out.
        private double transfer(double received) {
            exchange += received;
            return received;
        }

        void commit() {
            pressure = Math.max(0, pressure + exchange / litres);
            exchange = 0;
        }
    }

    public record Control(
            int compressors,
            boolean distributor,
            boolean master,
            double governor,
            double nominal,
            double automatic,
            double independent,
            boolean emergency) {
        public Control {
            governor = Math.clamp(governor, 650, 1000);
            nominal = Math.clamp(nominal, 500, 600);
            automatic = Math.clamp(automatic, 0, 1);
            independent = Math.clamp(independent, 0, 1);
        }

        double reduction() {
            return 140 + .3 * (nominal - 500);
        }
    }

    final Chamber tank = new Chamber(600);
    final Chamber main = new Chamber(20);
    final Chamber pipe = new Chamber(16);
    final Chamber equalizing = new Chamber(9);
    final Chamber auxiliary = new Chamber(80);
    final Chamber reference = new Chamber(3);
    final Chamber reserve = new Chamber(45);
    final Chamber cylinder = new Chamber(24);
    private boolean pumping;
    private boolean emergency;
    private int dump;
    private double rapidDrop;
    private double force;

    public double mainPipe() {
        return main.pressure;
    }

    public double mainTank() {
        return tank.pressure;
    }

    public double trainPipe() {
        return pipe.pressure;
    }

    public double cylinder() {
        return cylinder.pressure;
    }

    public double auxiliary() {
        return auxiliary.pressure;
    }

    public double equalizing() {
        return equalizing.pressure;
    }

    public boolean pumping() {
        return pumping;
    }

    public boolean emergency() {
        return emergency;
    }

    public double force() {
        return force;
    }

    public void tick(Control control) {
        double before = pipe.pressure;
        main.commit();
        pipe.commit();
        compressor(control);
        boolean draining = dump > 0;
        if (draining) dump--;
        if (!control.distributor()) {
            cylinder.exhaust(0, 100);
            force = cylinder.pressure / 450;
            rapidDrop = 0;
            emergency = false;
            dump = 0;
            return;
        }
        driverValve(control, draining);
        // A charged distributor responds to a rapid fall even with no control jumper.
        double loss = before - pipe.pressure;
        rapidDrop = loss > 4 ? rapidDrop + loss : 0;
        if (!emergency && (control.emergency() || rapidDrop >= 45 && reference.pressure >= 200)) {
            emergency = true;
            dump = 25;
        }
        if (emergency
                && !control.emergency()
                && dump == 0
                && pipe.pressure >= Math.max(50, reference.pressure - 10)) emergency = false;
        if (dump > 0 || control.emergency()) pipe.exhaust(0, 450);
        distribute(control);
    }

    private void compressor(Control control) {
        if (control.compressors() == 0 || tank.pressure >= control.governor()) pumping = false;
        else if (tank.pressure <= control.governor() - 150) pumping = true;
        if (pumping) {
            // Effective free air delivery of 3 m^3/min per running machine.
            tank.pressure =
                    Math.min(
                            control.governor(),
                            tank.pressure + 5000 * control.compressors() / 20 / tank.litres);
        }
        main.charge(tank, control.governor(), 650);
    }

    private void driverValve(Control control, boolean draining) {
        double target = control.nominal() - control.reduction() * control.automatic();
        if (control.emergency()) {
            equalizing.exhaust(0, 500);
            return;
        }
        if (draining) return;
        if (control.master()) {
            // A trailing brake valve remains cut out, even if the main hose is charged.
            equalizing.charge(main, target, 65);
            equalizing.exhaust(target, 22);
            pipe.charge(main, equalizing.pressure, 110);
            if (pipe.pressure > target) pipe.exhaust(Math.max(target, equalizing.pressure), 55);
        } else if (control.automatic() > 0) {
            // Local protection may reduce pressure but cannot recharge the train from the rear.
            pipe.exhaust(target, 22);
        }
    }

    private void distribute(Control c) {
        double reduction = Math.max(0, reference.pressure - pipe.pressure);
        if (!emergency && reduction < 4) {
            reference.charge(pipe, pipe.pressure, 90);
            // The charging choke must not itself lower the local pipe far enough to move
            // the distributor back into application. Split the available pV, not pressure.
            double budget = Math.max(0, pipe.pressure - reference.pressure + 2) * pipe.litres * 20;
            auxiliary.charge(pipe, pipe.pressure, Math.min(18, budget * .7 / auxiliary.litres));
            reserve.charge(pipe, pipe.pressure, Math.min(12, budget * .3 / reserve.litres));
        }
        // On a two-pipe car the regulated main supply can replenish the auxiliary reservoir.
        auxiliary.charge(main, c.nominal(), 22);
        double fullService = 350 + (c.nominal() - 500) * .7;
        double automatic =
                emergency ? 450 : reduction < 4 ? 0 : Math.min(fullService, 2.5 * reduction);
        double independent = c.independent() * 300;
        double target = Math.max(automatic, independent);
        if (cylinder.pressure > target) cylinder.exhaust(target, 85);
        else {
            cylinder.charge(auxiliary, automatic, emergency ? 240 : 85);
            if (emergency) cylinder.charge(reserve, automatic, 140);
            if (independent > automatic) cylinder.charge(main, independent, 120);
        }
        force = Math.clamp(cylinder.pressure / 450, 0, 1);
    }

    public void write(CompoundTag tag) {
        tag.putDouble("Tank", tank.pressure);
        tag.putDouble("Main", main.pressure);
        tag.putDouble("Pipe", pipe.pressure);
        tag.putDouble("Equalizing", equalizing.pressure);
        tag.putDouble("Auxiliary", auxiliary.pressure);
        tag.putDouble("Reference", reference.pressure);
        tag.putDouble("Reserve", reserve.pressure);
        tag.putDouble("Cylinder", cylinder.pressure);
        tag.putDouble("RapidDrop", rapidDrop);
        tag.putDouble("Force", force);
        tag.putBoolean("Pumping", pumping);
        tag.putBoolean("Emergency", emergency);
        tag.putInt("Dump", dump);
    }

    public void read(CompoundTag tag) {
        tank.pressure = tag.getDouble("Tank");
        main.pressure = tag.getDouble("Main");
        pipe.pressure = tag.getDouble("Pipe");
        equalizing.pressure = tag.getDouble("Equalizing");
        auxiliary.pressure = tag.getDouble("Auxiliary");
        reference.pressure = tag.getDouble("Reference");
        reserve.pressure = tag.getDouble("Reserve");
        cylinder.pressure = tag.getDouble("Cylinder");
        rapidDrop = tag.getDouble("RapidDrop");
        force = tag.getDouble("Force");
        pumping = tag.getBoolean("Pumping");
        emergency = tag.getBoolean("Emergency");
        dump = tag.getInt("Dump");
    }
}
