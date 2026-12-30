package cn.kycraft.kuayue.overhead_line.pantograph.client;

import cn.kycraft.lattice.audio.PcmSource;

import java.util.SplittableRandom;

/** A short discharge. Each instance lives on one Lattice PCM voice. */
final class ArcSound implements PcmSource {
    private static final double RAD = Math.TAU / SAMPLE_RATE;
    private final SplittableRandom random;
    private final int duration;
    private final double tone;
    private int frame;
    private double phase, low, high, burst, pulse;

    ArcSound(long seed) {
        random = new SplittableRandom(seed);
        duration = (int) (SAMPLE_RATE * random.nextDouble(.13, .23));
        tone = random.nextDouble(710, 1150);
    }

    @Override
    public int render(float[] samples, int frames) {
        int count = Math.min(frames, duration - frame);
        for (int i = 0; i < count; i++, frame++) {
            double t = frame * RAD;
            double age = (double) frame / duration;
            double noise = random.nextDouble(-1, 1);
            low += .09 * (noise - low);
            high += .68 * (noise - high);
            // Irregular re-ignitions on successive half cycles of a 50 Hz supply.
            if (frame % (SAMPLE_RATE / 100) == 0) pulse = frame == 0 ? 1 : random.nextDouble(.15, 1);
            pulse *= .996;
            if (frame == 0 || random.nextDouble() < .0014) burst = 1;
            burst *= .986;
            double envelope = Math.min(1, frame / 12.0) * (1 - age) * (1 - age);
            double pressure = .23 + pulse + burst * .75;
            // Broadband crackle, a rough frequency-modulated buzz and the initial low snap.
            phase += RAD * (tone * (1.3 - age) + 1100 * low);
            double buzz = Math.sin(phase + 3.8 * Math.sin(t * 415 + low * 3));
            double snap = Math.sin(t * 245) * Math.exp(-t * 14);
            samples[i] = (float) (envelope * .88 * Math.tanh(
                    pressure * (1.25 * (high - low) + .22 * buzz) + .65 * snap));
        }
        return count;
    }
}
