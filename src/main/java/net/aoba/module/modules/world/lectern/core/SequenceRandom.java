package net.aoba.module.modules.world.lectern.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Xoroshiro128++ generator seeded the way the game seeds a named random sequence
 * (world seed + sequence name). Pure Java, no Minecraft dependency.
 */
public final class SequenceRandom {
    private static final long K1 = 0x6A09E667F3BCC909L;   // 7640891576956012809
    private static final long K2 = 0x9E3779B97F4A7C15L;   // -7046029254386353131

    private long lo;
    private long hi;

    private SequenceRandom(long lo, long hi) {
        if ((lo | hi) == 0L) { lo = K2; hi = K1; }
        this.lo = lo;
        this.hi = hi;
    }

    /** Generator in the state the game has for a freshly created sequence. */
    public static SequenceRandom forSequence(long worldSeed, String sequenceId) {
        long a = worldSeed ^ K1;
        long b = a + K2;
        long[] h = md5Halves(sequenceId);
        return new SequenceRandom(mix(a ^ h[0]), mix(b ^ h[1]));
    }

    public SequenceRandom copy() { return new SequenceRandom(lo, hi); }

    public long nextLong() {
        long l = lo, h = hi;
        long out = Long.rotateLeft(l + h, 17) + l;
        h ^= l;
        lo = Long.rotateLeft(l, 49) ^ h ^ (h << 21);
        hi = Long.rotateLeft(h, 28);
        return out;
    }

    /** Uniform in [0, bound), same rejection scheme as the game. */
    public int nextInt(int bound) {
        if (bound <= 0) throw new IllegalArgumentException("bound");
        long x = (int) nextLong() & 0xFFFFFFFFL;
        long m = x * bound;
        long low = m & 0xFFFFFFFFL;
        if (low < bound) {
            int threshold = Integer.remainderUnsigned(~bound + 1, bound);
            while (low < threshold) {
                x = (int) nextLong() & 0xFFFFFFFFL;
                m = x * bound;
                low = m & 0xFFFFFFFFL;
            }
        }
        return (int) (m >> 32);
    }

    /** min if min >= max (no draw), otherwise min + nextInt(max - min + 1). */
    public int levelBetween(int min, int max) {
        return min >= max ? min : min + nextInt(max - min + 1);
    }

    private static long mix(long v) {
        v = (v ^ (v >>> 30)) * 0xBF58476D1CE4E5B9L;
        v = (v ^ (v >>> 27)) * 0x94D049BB133111EBL;
        return v ^ (v >>> 31);
    }

    private static long[] md5Halves(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
            long a = 0, b = 0;
            for (int i = 0; i < 8; i++) { a = (a << 8) | (d[i] & 0xFF); b = (b << 8) | (d[8 + i] & 0xFF); }
            return new long[]{a, b};
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
