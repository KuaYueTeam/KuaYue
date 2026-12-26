package cn.kycraft.kuayue.overhead_line.pantograph.client;

final class BowAnimation {
    private double previous, current, speed;

    BowAnimation(double height) {
        previous = current = height;
    }

    void advance(double target, double limit, double acceleration) {
        previous = current;
        double distance = target - current;
        double desired = Math.copySign(Math.min(limit, Math.sqrt(2 * acceleration * Math.abs(distance))), distance);
        speed += Math.clamp(desired - speed, -acceleration, acceleration);
        if (distance == 0 || (Math.signum(distance) == Math.signum(speed) && Math.abs(speed) >= Math.abs(distance))) {
            current = target;
            speed = 0;
        } else current += speed;
    }

    double sample(float partial) {
        return previous + (current - previous) * partial;
    }

    boolean arrived(double target) {
        return previous == target && current == target;
    }
}
