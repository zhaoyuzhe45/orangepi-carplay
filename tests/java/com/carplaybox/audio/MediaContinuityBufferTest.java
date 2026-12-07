package com.carplaybox.audio;

import java.util.Arrays;

public final class MediaContinuityBufferTest {
    private static final int FRAME = 8;

    public static void main(String[] args) {
        check(MediaContinuityBuffer.reserveFrames("") == 2, "default 40 ms");
        check(MediaContinuityBuffer.reserveFrames("0") == 0, "bypass");
        check(MediaContinuityBuffer.reserveFrames("1") == 1, "20 ms");
        check(MediaContinuityBuffer.reserveFrames("2") == 2, "40 ms");
        check(MediaContinuityBuffer.reserveFrames("999") == 2, "configuration remains bounded");
        short[] output = new short[FRAME];
        MediaContinuityBuffer fifo = new MediaContinuityBuffer(FRAME, 2, 2);
        fifo.append(frame(1000), FRAME);
        fifo.render(output);
        equal(output, frame(0), "first frame primes");
        fifo.append(frame(2000), FRAME);
        fifo.render(output);
        equal(output, frame(0), "second frame primes");
        short[] navigation = frame(3200), mix = new short[FRAME];
        new NavigationMixer().mix(output, navigation, mix, 0);
        equal(mix, navigation, "independent navigation still plays during media startup");
        fifo.append(frame(3000), FRAME);
        fifo.render(output);
        equal(output, new short[] {500,-500,1000,-1000,1000,-1000,1000,-1000}, "start fade");
        check(fifo.queuedSamples() == 2 * FRAME, "two-frame reserve");

        fifo.append(frame(4000), FRAME / 2);
        fifo.render(output);
        equal(output, frame(2000), "partial arrival has no audible gap");
        short[] catchUp = new short[] {4000,-4000,4000,-4000,5000,-5000,5000,-5000,
                                       5000,-5000,5000,-5000};
        fifo.append(catchUp, catchUp.length);
        fifo.render(output);
        equal(output, frame(3000), "catch-up does not skip or duplicate");
        fifo.render(output);
        equal(output, frame(4000), "partial stereo frames reassembled in order");
        fifo.render(output);
        equal(output, frame(5000), "second late tick still uses available samples");
        check(fifo.underruns() == 0, "no underruns within reserve");
        fifo.render(output);
        equal(output, new short[]{2500,-2500,0,0,0,0,0,0}, "sustained loss fades out");
        fifo.render(output);
        equal(output, frame(0), "silence while rebuffering");
        check(fifo.underruns() == 1, "one count per underrun episode");
        fifo.append(frame(6000), FRAME);
        fifo.append(frame(7000), FRAME);
        fifo.render(output);
        equal(output, frame(0), "rebuffer needs the full reserve");
        fifo.append(frame(8000), FRAME);
        fifo.render(output);
        equal(output, new short[]{3000,-3000,6000,-6000,6000,-6000,6000,-6000}, "resume fades in");

        fifo.append(frame(9000), FRAME);
        fifo.append(frame(10000), FRAME);
        fifo.append(frame(11000), FRAME);
        check(fifo.queuedSamples() == 4 * FRAME && fifo.droppedSamples() == FRAME,
              "hard limit drops only the oldest stereo pairs");
        fifo.render(output);
        equal(output, new short[]{7000,-7000,8000,-8000,8000,-8000,8000,-8000}, "overflow transition");
        fifo.render(output);
        equal(output, frame(9000), "no growing backlog after overflow");
        try {
            fifo.append(frame(99), 3);
            throw new AssertionError("odd input must be rejected");
        } catch (IllegalArgumentException expected) { }
        longPlayback(25, 2, false);
        longPlayback(-50, 2, false);
        longPlayback(100, 1, true);
        longPlayback(-100, 1, true);
        longPlayback(0, 2, false);
        System.out.println("media continuity: reserve, jitter, drift, stereo order, fallback and navigation passed");
    }

    // Accelerated 30-minute replay of 48 kHz stereo on an independent capture clock.
    private static void longPlayback(int ppm, int reserve, boolean jitter) {
        int pairs = 960, pos = 0, last = 0, startup = 0;
        long phase = 0;
        short[] wave = new short[1024], in = new short[3 * pairs], out = new short[2 * pairs];
        for (int i = 0; i < wave.length; i++) wave[i] = (short)(16384 - 64 * Math.abs(i - 512));
        MediaContinuityBuffer b = new MediaContinuityBuffer(2 * pairs, reserve, 240);
        for (int tick = 0; tick < 90000; tick++) {
            phase += (long)pairs * (1000000 + ppm);
            int got = (int)(phase / 1000000);
            phase %= 1000000;
            // Brief late/early deliveries with no change in average input rate.
            if (jitter && tick > 10) got += tick % 20 == 0 ? -200 : tick % 20 == 1 ? 200 : 0;
            for (int i = 0; i < got; i++) {
                short s = wave[pos++ & 1023];
                in[2*i] = s;
                in[2*i+1] = (short)-s;
            }
            b.append(in, 2 * got);
            b.render(out);
            if (b.droppedSamples() != 0 || b.underruns() != 0)
                throw new AssertionError("buffer discontinuity at " + tick * 20 + "ms, ppm=" + ppm);
            if (tick <= reserve + 2) { startup = tick + 1; last = out[out.length-2]; continue; }
            for (int i = 0; i < pairs; i++) {
                int s = out[2*i];
                if (out[2*i+1] != -s || Math.abs(last - s) > 66)
                    throw new AssertionError("stereo or waveform discontinuity, ppm=" + ppm + " tick=" + tick);
                if (ppm == 0 && s != wave[((tick - reserve) * pairs + i) & 1023])
                    throw new AssertionError("aligned clocks must remain bit-exact");
                last = s;
            }
        }
        check(b.waitFrames() < startup, "unexpected silence after startup");
        long net = b.compressedPairs() - b.expandedPairs();
        check(ppm == 0 ? b.compressedPairs() + b.expandedPairs() == 0
                : (ppm > 0 ? net > 0 : net < 0), "drift accounting, ppm=" + ppm);
    }

    private static short[] frame(int value) {
        return new short[]{(short)value,(short)-value,(short)value,(short)-value,
                           (short)value,(short)-value,(short)value,(short)-value};
    }

    private static void equal(short[] actual, short[] expected, String message) {
        check(Arrays.equals(actual, expected), message + ": " + Arrays.toString(actual));
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
