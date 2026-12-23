package cn.kycraft.kuayue.content.booking.client;

import java.util.random.RandomGenerator;

enum KuaYueBootMode {
    FAST("快速启动", 10, 96, 0, 0, 0, 38, 126),
    STANDARD("标准启动", 22, 140, 0, 0, 0, 70, 290),
    CLASSIC("经典启动", 90, 200, 80, 488, 112, 140, 840);

    final String label;
    final int seconds;
    final int shutdownTicks;
    final int biosTicks;
    final int memoryTicks;
    final int diskTicks;
    final int consoleTicks;
    final int splashTicks;

    KuaYueBootMode(String label, int seconds, int shutdownTicks, int biosTicks, int memoryTicks, int diskTicks,
                   int consoleTicks, int splashTicks) {
        this.label = label;
        this.seconds = seconds;
        this.shutdownTicks = shutdownTicks;
        this.biosTicks = biosTicks;
        this.memoryTicks = memoryTicks;
        this.diskTicks = diskTicks;
        this.consoleTicks = consoleTicks;
        this.splashTicks = splashTicks;
    }

    int diskStart() { return biosTicks + memoryTicks; }
    int consoleStart() { return diskStart() + diskTicks; }
    int splashStart() { return consoleStart() + consoleTicks; }
    int loadingStart() { return splashStart() + splashTicks; }
    int loadingTicks() { return seconds * 20 - loadingStart(); }

    /** Build progress frames with short pauses inside a fixed time budget. */
    static float[] progressFrames(int duration, RandomGenerator random) {
        int count = random.nextInt(2, 4);
        int maxPause = Math.clamp(duration / 12, 3, 22);
        int[] pauses = new int[count];
        int moving = duration;
        for (int index = 0; index < count; index++) {
            pauses[index] = random.nextInt(Math.max(2, maxPause / 2), maxPause + 1);
            moving -= pauses[index];
        }

        int spacing = moving / (count + 1);
        int jitter = spacing / 4;
        int[] pausesAt = new int[moving];
        for (int index = 0; index < count; index++) {
            int position = (index + 1) * spacing + random.nextInt(-jitter, jitter + 1);
            pausesAt[position] = pauses[index];
        }
        float[] frames = new float[duration];
        int frame = 0;
        for (int position = 0; position < moving; position++) {
            float progress = (float) position / (moving - 1);
            for (int hold = 0; hold <= pausesAt[position]; hold++) frames[frame++] = progress;
        }
        return frames;
    }
}
