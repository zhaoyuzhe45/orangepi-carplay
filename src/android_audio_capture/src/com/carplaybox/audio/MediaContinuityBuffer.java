package com.carplaybox.audio;

import java.util.Arrays;

/** Session-local PCM queue. Indices always advance in complete stereo pairs. */
final class MediaContinuityBuffer {
    private final short[] pcm;
    private final int frameSamples, primeSamples, fadePairs;
    private int head, size;
    private short lastLeft, lastRight;
    private boolean ready, smoothNext;
    private long underruns, droppedSamples, waitFrames;
    private long levelSum, compressedPairs, expandedPairs;
    private int levelTicks, rate, credit;
    private static final int WINDOW = 50, UNIT = 2048; // 1 second of 20 ms blocks

    static int reserveFrames(String setting) {
        if ("0".equals(setting)) return 0;
        return "1".equals(setting) ? 1 : 2;
    }

    MediaContinuityBuffer(int frameSamples, int reserveFrames, int fadePairs) {
        if (frameSamples < 2 || (frameSamples & 1) != 0 || frameSamples > Integer.MAX_VALUE / 4
                || reserveFrames < 1 || reserveFrames > 2 || fadePairs < 1 || fadePairs > frameSamples / 2)
            throw new IllegalArgumentException("invalid media queue size");
        this.frameSamples = frameSamples;
        this.primeSamples = frameSamples * (1 + reserveFrames);
        this.fadePairs = fadePairs;
        pcm = new short[frameSamples * (reserveFrames + 2)];
    }

    void append(short[] input, int samples) {
        if (samples < 0 || samples > input.length || samples > pcm.length || (samples & 1) != 0)
            throw new IllegalArgumentException("invalid stereo sample count");
        int excess = samples - (pcm.length - size);
        if (excess > 0) {
            advance(excess);
            droppedSamples += excess;
            smoothNext = true;
            resetDrift();
        }
        int tail = (int)((head + (long)size) % pcm.length);
        int first = Math.min(samples, pcm.length - tail);
        System.arraycopy(input, 0, pcm, tail, first);
        System.arraycopy(input, first, pcm, 0, samples - first);
        size += samples;
    }

    void render(short[] output) {
        if (output.length != frameSamples) throw new IllegalArgumentException("invalid output frame");
        if (!ready && size >= primeSamples) {
            ready = true;
            smoothNext = true;
        }
        if (!ready || size < frameSamples) {
            if (ready) { underruns++; resetDrift(); }
            ready = false;
            waitFrames++;
            Arrays.fill(output, (short)0);
            if (lastLeft != 0 || lastRight != 0) smooth(output);
        } else {
            int adjust = driftAdjustment();
            if (adjust == 0) {
                int first = Math.min(frameSamples, pcm.length - head);
                System.arraycopy(pcm, head, output, 0, first);
                System.arraycopy(pcm, 0, output, first, frameSamples - first);
            } else {
                renderAdjusted(output, adjust);
                if (adjust > 0) compressedPairs++; else expandedPairs++;
            }
            advance(frameSamples + 2 * adjust);
            if (smoothNext) smooth(output);
            smoothNext = false;
        }
        lastLeft = output[frameSamples - 2];
        lastRight = output[frameSamples - 1];
    }

    private void resetDrift() { levelSum = 0; levelTicks = rate = credit = 0; }

    private int driftAdjustment() {
        if (frameSamples < 6) return 0;
        levelSum += (size - primeSamples) / 2;
        if (++levelTicks == WINDOW) {
            int error = (int)(levelSum / WINDOW);
            int deadBand = frameSamples / 32; // about 1.25 ms either side of target
            int outside = error > 0 ? Math.max(0, error - deadBand) : Math.min(0, error + deadBand);
            rate = Math.max(-UNIT/4, Math.min(UNIT/4, outside));
            levelSum = 0;
            levelTicks = 0;
        }
        credit += rate;
        if (credit >= UNIT) { credit -= UNIT; return size >= frameSamples + 2 ? 1 : 0; }
        if (credit <= -UNIT) { credit += UNIT; return -1; }
        return 0;
    }

    // Spread a one-pair correction across this block. Both channels follow the same
    // interpolation phase; its endpoints land exactly on consecutive blocks' samples.
    private void renderAdjusted(short[] out, int adjust) {
        int intervals = out.length / 2 - 1, at = head;
        out[0] = pcm[at]; out[1] = pcm[at + 1];
        for (int i = 1; i <= intervals; i++) {
            at += 2;
            if (at == pcm.length) at = 0;
            int neighbour = at + 2 * adjust;
            if (neighbour == pcm.length) neighbour = 0;
            if (neighbour < 0) neighbour += pcm.length;
            for (int c = 0; c < 2; c++) {
                int a = pcm[at+c], b = pcm[neighbour+c];
                out[2*i+c] = (short)(a + (b-a) * (long)i / intervals);
            }
        }
    }

    private void advance(int samples) {
        head = (int)((head + (long)samples) % pcm.length);
        size -= samples;
    }

    private void smooth(short[] output) {
        for (int i = 0; i < fadePairs; i++) {
            int step = i + 1, index = 2 * i;
            output[index] = blend(lastLeft, output[index], step);
            output[index + 1] = blend(lastRight, output[index + 1], step);
        }
    }

    private short blend(short previous, short next, int step) {
        return (short)(previous + ((next - (long)previous) * step) / fadePairs);
    }

    int queuedSamples() { return size; }
    long underruns() { return underruns; }
    long droppedSamples() { return droppedSamples; }
    long waitFrames() { return waitFrames; }
    long compressedPairs() { return compressedPairs; }
    long expandedPairs() { return expandedPairs; }
}
