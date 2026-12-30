package cn.kycraft.kuayue.overhead_line.pantograph.client;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ArcSoundTest {
    private static float[] samples(int seed, int batch) {
        var voice = new ArcSound(seed);
        var part = new float[batch];
        var all = new float[ArcSound.SAMPLE_RATE / 4];
        int used = 0, count;
        while ((count = voice.render(part, batch)) > 0) {
            assertTrue(count <= batch);
            System.arraycopy(part, 0, all, used, count);
            used += count;
        }
        assertEquals(0, voice.render(part, batch));
        return Arrays.copyOf(all, used);
    }

    @Test void finiteOneShotHasNaturalDecayAndNoBufferSeams() {
        var pcm = samples(1234, 1536);
        assertArrayEquals(pcm, samples(1234, 127));
        assertFalse(Arrays.equals(pcm, samples(537, 1536)));
        assertTrue(pcm.length > 4800);
        double attack = 0, tail = 0;
        for (int i = 0; i < pcm.length; i++) {
            assertTrue(Math.abs(pcm[i]) < 1);
            if (i < 600) attack += Math.abs(pcm[i]);
            if (i >= pcm.length - 600) tail += Math.abs(pcm[i]);
        }
        assertTrue(attack > 10 && attack > 20 * tail);
        assertEquals(0, pcm[0], .0001);
        assertEquals(0, pcm[pcm.length - 1], .0001);
    }
}
