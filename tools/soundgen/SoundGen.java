import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Random;

/**
 * Navi's own UI sounds and background music, synthesised (no third-party audio; inspired by, not copied from, the
 * fairy sounds of Ocarina of Time): celesta-like bells (struck-bar partials 1 : 2.756 : 5.404, faster decay for higher
 * partials, a +4 cent shimmer copy), sparkle grains, an air sweep and a voice-like fairy chirp. Schroeder reverb,
 * 20 ms lead-in, peak −3 dBFS. (Background music is the owner's own file, uploaded on the phone page.)
 *
 *   java tools/soundgen/SoundGen.java app/src/main/assets/sounds
 *
 * Writes 48 kHz mono 16-bit WAV files.
 */
public class SoundGen {
    static final int SR = 48000;
    static final Random R = new Random(7);

    // ---- building blocks -------------------------------------------------------------------------------------------

    static float[] buf(double sec) { return new float[(int) (sec * SR)]; }

    /** Celesta/glockenspiel-like note at t0. */
    static void bell(float[] out, double t0, double f0, double amp, double tau0) {
        double[] ratio = {1, 2.756, 5.404};
        double[] a = {1, 0.2, 0.06};
        int start = (int) (t0 * SR);
        for (int k = 0; k < ratio.length; k++) {
            double f = f0 * ratio[k];
            if (f > 16000) continue;
            double f2 = f * Math.pow(2, 4 / 1200.0);
            double tau = tau0 * Math.pow(ratio[k], -0.8);
            for (int i = start; i < out.length; i++) {
                double t = (i - start) / (double) SR;
                double env = (t < 0.0015 ? t / 0.0015 : 1) * Math.exp(-t / tau);
                if (env < 1e-4 && t > 0.01) break;
                out[i] += (float) (amp * a[k] * env * (Math.sin(2 * Math.PI * f * t) + 0.316 * Math.sin(2 * Math.PI * f2 * t)));
            }
        }
    }

    static final double[] SPARKLE = {2093, 2349, 2637, 3136, 3520, 4186, 4699, 5274, 6272, 7040};

    /** [n] tiny bells between t0 and t0+span, pitches rising (or falling) through a high pentatonic scale. */
    static void grains(float[] out, double t0, double span, int n, double amp, boolean up) {
        for (int i = 0; i < n; i++) {
            double p = n == 1 ? 0 : i / (double) (n - 1);
            double t = t0 + span * p + R.nextDouble() * span / (n * 2.0);
            int idx = (int) Math.round((up ? p : 1 - p) * (SPARKLE.length - 1) + (R.nextDouble() - 0.5) * 2);
            idx = Math.max(0, Math.min(SPARKLE.length - 1, idx));
            bell(out, t, SPARKLE[idx], amp * (0.6 + 0.4 * R.nextDouble()), 0.04 + 0.05 * R.nextDouble());
        }
    }

    /** Noise through a band-pass sweeping f1 → f2, with a sine envelope. */
    static void air(float[] out, double t0, double dur, double f1, double f2, double amp) {
        int s = (int) (t0 * SR), n = (int) (dur * SR);
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < n && s + i < out.length; i++) {
            double p = i / (double) n;
            double f = f1 * Math.pow(f2 / f1, p);
            double w = 2 * Math.PI * f / SR, q = 1.5, alpha = Math.sin(w) / (2 * q), cos = Math.cos(w);
            double b0 = alpha, b2 = -alpha, a0 = 1 + alpha, a1 = -2 * cos, a2 = 1 - alpha;
            double x = R.nextGaussian() * 0.3;
            double y = (b0 * x + b2 * x2 - a1 * y1 - a2 * y2) / a0;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            out[s + i] += (float) (amp * y * Math.sin(Math.PI * p));
        }
    }

    /** Schroeder reverb (4 combs, 2 allpasses), [wet] mix. */
    static float[] reverb(float[] x, double wet, double room) {
        int[] combs = {1687, 1753, 1617, 1543};
        int[] aps = {602, 478};
        float[] y = new float[x.length];
        for (int d : combs) {
            float[] buf = new float[d];
            int idx = 0;
            double lp = 0;
            for (int i = 0; i < x.length; i++) {
                double o = buf[idx];
                lp = o * 0.6 + lp * 0.4;
                buf[idx] = (float) (x[i] + lp * room);
                idx = (idx + 1) % d;
                y[i] += (float) (o / combs.length);
            }
        }
        for (int d : aps) {
            float[] buf = new float[d];
            int idx = 0;
            for (int i = 0; i < y.length; i++) {
                double b = buf[idx];
                double in = y[i];
                double o = -in + b;
                buf[idx] = (float) (in + b * 0.5);
                idx = (idx + 1) % d;
                y[i] = (float) o;
            }
        }
        float[] out = new float[x.length];
        for (int i = 0; i < x.length; i++) out[i] = (float) (x[i] * (1 - wet) + y[i] * wet);
        return out;
    }

    /** Karplus–Strong pluck (harp-like). */
    static void pluck(float[] out, double t0, double f, double amp, double decay) {
        int n = (int) Math.round(SR / f);
        double[] line = new double[n];
        double prev = 0;
        for (int i = 0; i < n; i++) { double v = R.nextDouble() * 2 - 1; prev = prev * 0.5 + v * 0.5; line[i] = prev; }
        int start = (int) (t0 * SR);
        int len = (int) (decay * 2.5 * SR);
        int idx = 0;
        for (int i = 0; i < len && start + i < out.length; i++) {
            int nxt = (idx + 1) % n;
            double v = 0.5 * (line[idx] + line[nxt]) * 0.9965;
            out[start + i] += (float) (amp * line[idx] * Math.exp(-i / (decay * SR)));
            line[idx] = v;
            idx = nxt;
        }
    }

    /** Soft pad: detuned triangles, slow attack and release, low-passed. */
    static void pad(float[] out, double t0, double dur, double[] freqs, double amp) {
        int s = (int) (t0 * SR), n = (int) (dur * SR);
        double lp = 0;
        for (int i = 0; i < n; i++) {
            double t = i / (double) SR;
            double env = Math.min(1, t / 1.5) * Math.min(1, (dur - t) / 1.2);
            double v = 0;
            for (double f : freqs) for (double det : new double[]{-0.004, 0.004}) {
                double ph = (f * (1 + det) * t) % 1.0;
                v += 4 * Math.abs(ph - 0.5) - 1;
            }
            lp += (v - lp) * 0.15;
            int j = (s + i) % out.length; // wraps: the loop's end continues at its start
            out[j] += (float) (amp * env * lp / (freqs.length * 2));
        }
    }

    // ---- output ----------------------------------------------------------------------------------------------------

    static float[] finish(float[] x, double peak) {
        // High-pass 400 Hz (one pole) and a gentle low-pass 14 kHz.
        double hp = 0, prevX = 0, lp = 0;
        double ah = 1 / (1 + 2 * Math.PI * 400 / SR), al = 1 - Math.exp(-2 * Math.PI * 14000 / SR);
        for (int i = 0; i < x.length; i++) {
            hp = ah * (hp + x[i] - prevX);
            prevX = x[i];
            lp += (hp - lp) * al;
            x[i] = (float) lp;
        }
        int fade = (int) (0.03 * SR);
        for (int i = 0; i < fade && i < x.length; i++) x[x.length - 1 - i] *= i / (float) fade;
        float m = 1e-6f;
        for (float v : x) m = Math.max(m, Math.abs(v));
        float g = (float) (peak / m);
        float[] out = new float[x.length + (int) (0.02 * SR)];
        for (int i = 0; i < x.length; i++) out[i + (int) (0.02 * SR)] = x[i] * g;
        return out;
    }

    static void wav(float[] x, File f) throws IOException {
        f.getParentFile().mkdirs();
        try (DataOutputStream o = new DataOutputStream(new FileOutputStream(f))) {
            int data = x.length * 2;
            o.writeBytes("RIFF"); o.writeInt(Integer.reverseBytes(36 + data)); o.writeBytes("WAVE");
            o.writeBytes("fmt "); o.writeInt(Integer.reverseBytes(16)); o.writeShort(Short.reverseBytes((short) 1));
            o.writeShort(Short.reverseBytes((short) 1)); o.writeInt(Integer.reverseBytes(SR)); o.writeInt(Integer.reverseBytes(SR * 2));
            o.writeShort(Short.reverseBytes((short) 2)); o.writeShort(Short.reverseBytes((short) 16));
            o.writeBytes("data"); o.writeInt(Integer.reverseBytes(data));
            for (float v : x) o.writeShort(Short.reverseBytes((short) Math.round(Math.max(-1, Math.min(1, v)) * 32767)));
        }
        System.out.printf("%s %.2f s %d KB%n", f.getPath(), x.length / (double) SR, f.length() / 1024);
    }

    // ---- sounds ----------------------------------------------------------------------------------------------------

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "app/src/main/assets/sounds");
        double P = 0.708; // −3 dBFS

        float[] tick = buf(0.12);
        bell(tick, 0, 4186, 1, 0.02);
        wav(finish(tick, P), new File(dir, "tick.wav"));

        float[] select = buf(0.5);
        bell(select, 0, 2093, 1, 0.18);
        bell(select, 0.04, 3136, 0.9, 0.18);
        grains(select, 0.05, 0.12, 3, 0.25, true);
        wav(finish(reverb(select, 0.18, 0.7), P), new File(dir, "select.wav"));

        float[] page = buf(0.9);
        double[] lyd = {1175, 1480, 1760, 2217, 2637, 3322};
        for (int i = 0; i < lyd.length; i++) bell(page, i * 0.03, lyd[i], 0.9 + 0.02 * i, 0.4);
        air(page, 0, 0.5, 3000, 9000, 0.08);
        wav(finish(reverb(page, 0.22, 0.75), P), new File(dir, "page.wav"));

        float[] back = buf(0.45);
        double[] down = {1760, 1480, 1175};
        for (int i = 0; i < down.length; i++) bell(back, i * 0.035, down[i], 1, 0.2);
        wav(finish(reverb(back, 0.15, 0.7), P), new File(dir, "back.wav"));

        float[] in = buf(0.9);
        grains(in, 0, 0.6, 10, 0.5, true);
        flutter(in, 0, 0.6, 0.1);
        wav(finish(reverb(in, 0.25, 0.75), P), new File(dir, "fairy_in.wav"));

        float[] out = buf(0.95);
        bell(out, 0, 4186, 0.8, 0.25);
        grains(out, 0.03, 0.5, 10, 0.5, false);
        air(out, 0.02, 0.5, 9000, 3000, 0.1);
        wav(finish(reverb(out, 0.25, 0.75), P), new File(dir, "fairy_out.wav"));

        float[] call = buf(0.55);
        chirp(call, 0, 0.9);
        grains(call, 0.18, 0.2, 4, 0.18, true);
        wav(finish(reverb(call, 0.15, 0.7), P), new File(dir, "fairy_call.wav"));

        float[] msg = buf(1.1);
        double[] triad = {1047, 1319, 1568, 2093};
        for (int i = 0; i < triad.length; i++) bell(msg, i * 0.06, triad[i], 1, 0.35);
        grains(msg, 0.26, 0.2, 4, 0.2, true);
        wav(finish(reverb(msg, 0.22, 0.75), P), new File(dir, "message.wav"));
    }

    /** Wing flutter: noise around 5 kHz pulsed at 28 Hz. */
    static void flutter(float[] out, double t0, double dur, double amp) {
        float[] tmp = buf(dur);
        air(tmp, 0, dur, 4500, 5500, 1);
        int s = (int) (t0 * SR);
        for (int i = 0; i < tmp.length && s + i < out.length; i++) {
            double t = i / (double) SR;
            out[s + i] += (float) (amp * tmp[i] * (0.3 + 0.7 * Math.max(0, Math.sin(2 * Math.PI * 28 * t))));
        }
    }

    /** Voice-like fairy call (not a word): a rising then settling chirp with vibrato and two formants. */
    static void chirp(float[] out, double t0, double amp) {
        int s = (int) (t0 * SR), n = (int) (0.34 * SR);
        double ph = 0;
        double[] h = {1, 0.4, 0.15};
        float[] raw = new float[n];
        for (int i = 0; i < n; i++) {
            double t = i / (double) SR;
            double f = t < 0.07 ? 700 + (1050 - 700) * (t / 0.07) : 930 + 120 * Math.exp(-(t - 0.07) / 0.03);
            f *= Math.pow(2, 25 / 1200.0 * Math.sin(2 * Math.PI * 9 * t));
            ph += f / SR;
            double env = Math.min(1, t / 0.015) * (t > 0.22 ? Math.exp(-(t - 0.22) / 0.04) : 1);
            double v = 0;
            for (int k = 0; k < h.length; k++) v += h[k] * Math.sin(2 * Math.PI * ph * (k + 1));
            raw[i] = (float) (v * env);
        }
        // Formants: two band-passes (800 Hz, 2.6 kHz) mixed with a bit of the dry signal.
        float[] f1 = bandpass(raw, 800, 2), f2 = bandpass(raw, 2600, 3);
        for (int i = 0; i < n && s + i < out.length; i++) out[s + i] += (float) (amp * (0.35 * raw[i] + f1[i] * 1.2 + f2[i] * 0.9));
    }

    static float[] bandpass(float[] x, double f, double q) {
        double w = 2 * Math.PI * f / SR, alpha = Math.sin(w) / (2 * q), cos = Math.cos(w);
        double b0 = alpha, b2 = -alpha, a0 = 1 + alpha, a1 = -2 * cos, a2 = 1 - alpha;
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        float[] y = new float[x.length];
        for (int i = 0; i < x.length; i++) {
            double v = (b0 * x[i] + b2 * x2 - a1 * y1 - a2 * y2) / a0;
            x2 = x1; x1 = x[i]; y2 = y1; y1 = v;
            y[i] = (float) v;
        }
        return y;
    }

}
