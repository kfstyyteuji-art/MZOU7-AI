package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Local wake-name spotter: enrolled MFCC templates + DTW.
 *
 * Honest design: no cloud, no raw audio stored, no giant model.
 * The user teaches the name 3 times; only compact MFCC feature
 * templates are kept on-device. A tiny VAD gates feature work so
 * silence costs almost nothing. This is a small custom spotter,
 * not a system hotword model: accuracy depends on enrollment,
 * microphone and noise, and sensitivity is adjustable.
 */
final class WakeWordEngine {

    static final int SAMPLE_RATE = 8000;
    private static final int FRAME = 200;      // 25ms @8k
    private static final int HOP = 80;         // 10ms
    private static final int FFT = 256;
    private static final int MEL = 20;
    private static final int MFCC = 13;
    private static final String PREFS = "mzou7_float";
    private static final String KEY_TEMPLATES = "wake_templates_v14";
    private static final String KEY_TEMPLATE_NAME = "wake_template_name";
    private static final String KEY_SENSITIVITY = "wake_sensitivity";
    private static final String KEY_ENABLED = "wake_enabled";

    private WakeWordEngine() {}

    // ------------------------------------------------------------------
    // Settings / templates storage
    // ------------------------------------------------------------------

    static boolean enabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, on).apply();
    }

    /** 0.7 strict, 0.85 normal, 1.0 sensitive (distance multiplier). */
    static double sensitivity(Context ctx) {
        double v = prefs(ctx).getFloat(KEY_SENSITIVITY, 0.85f);
        if (v < 0.6 || v > 1.1) return 0.85;
        return v;
    }

    static void setSensitivity(Context ctx, double v) {
        prefs(ctx).edit().putFloat(KEY_SENSITIVITY,
                (float) Math.max(0.6, Math.min(1.1, v))).apply();
    }

    static String sensitivityLabelAr(double v) {
        return v <= 0.75 ? "صارمة (إيجابيات كاذبة أقل)"
                : v >= 0.95 ? "حساسة (تلقط أسرع)"
                : "متوازنة";
    }

    static boolean hasTemplatesFor(Context ctx, String name) {
        return name != null
                && name.equals(prefs(ctx).getString(
                        KEY_TEMPLATE_NAME, ""))
                && loadTemplates(ctx).size() >= 2;
    }

    static void clearTemplates(Context ctx) {
        prefs(ctx).edit().remove(KEY_TEMPLATES)
                .remove(KEY_TEMPLATE_NAME).apply();
    }

    static void saveTemplates(Context ctx, String name,
                              List<float[][]> templates) {
        StringBuilder sb = new StringBuilder();
        for (float[][] template : templates) {
            if (sb.length() > 0) sb.append(';');
            sb.append(encode(template));
        }
        prefs(ctx).edit()
                .putString(KEY_TEMPLATES, sb.toString())
                .putString(KEY_TEMPLATE_NAME, name)
                .apply();
    }

    static List<float[][]> loadTemplates(Context ctx) {
        List<float[][]> out = new ArrayList<float[][]>();
        String raw = prefs(ctx).getString(KEY_TEMPLATES, "");
        if (raw == null || raw.trim().isEmpty()) return out;
        for (String part : raw.split(";")) {
            float[][] t = decode(part);
            if (t != null && t.length >= 8) out.add(t);
        }
        return out;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String encode(float[][] frames) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < frames.length; i++) {
            if (i > 0) sb.append('/');
            for (int j = 0; j < frames[i].length; j++) {
                if (j > 0) sb.append(',');
                sb.append(String.format(Locale.US, "%.3f",
                        frames[i][j]));
            }
        }
        return sb.toString();
    }

    private static float[][] decode(String raw) {
        try {
            String[] frameParts = raw.split("/");
            float[][] out = new float[frameParts.length][];
            for (int i = 0; i < frameParts.length; i++) {
                String[] vals = frameParts[i].split(",");
                out[i] = new float[vals.length];
                for (int j = 0; j < vals.length; j++) {
                    out[i][j] = Float.parseFloat(vals[j]);
                }
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // VAD + features
    // ------------------------------------------------------------------

    static double rms(short[] pcm, int offset, int length) {
        if (pcm == null || length <= 0) return 0;
        double sum = 0;
        int n = 0;
        for (int i = offset; i < offset + length && i < pcm.length;
             i++) {
            double v = pcm[i] / 32768.0;
            sum += v * v;
            n++;
        }
        return n == 0 ? 0 : Math.sqrt(sum / n);
    }

    /**
     * Trims leading/trailing silence. Returns null when the segment
     * is too short/long to be a spoken name.
     */
    static short[] trimSpeech(short[] pcm) {
        if (pcm == null || pcm.length < SAMPLE_RATE / 4) return null;
        int frame = SAMPLE_RATE / 50; // 20ms
        double peak = 0;
        for (int i = 0; i + frame <= pcm.length; i += frame) {
            peak = Math.max(peak, rms(pcm, i, frame));
        }
        if (peak < 0.012) return null;
        double threshold = Math.max(0.008, peak * 0.18);
        int first = -1;
        int last = -1;
        for (int i = 0; i + frame <= pcm.length; i += frame) {
            if (rms(pcm, i, frame) >= threshold) {
                if (first < 0) first = i;
                last = i + frame;
            }
        }
        if (first < 0 || last <= first) return null;
        int pad = SAMPLE_RATE / 20;
        first = Math.max(0, first - pad);
        last = Math.min(pcm.length, last + pad);
        int len = last - first;
        if (len < SAMPLE_RATE * 0.22 || len > SAMPLE_RATE * 3.0) {
            return null;
        }
        short[] out = new short[len];
        System.arraycopy(pcm, first, out, 0, len);
        return out;
    }

    /** MFCC frames (13 coefficients, mean-normalized). */
    static float[][] features(short[] pcm) {
        short[] speech = trimSpeech(pcm);
        if (speech == null) return null;
        int frames = Math.max(1, (speech.length - FRAME) / HOP + 1);
        if (frames < 8 || frames > 220) return null;
        float[][] out = new float[frames][MFCC];
        double[] prev = new double[MFCC];
        for (int f = 0; f < frames; f++) {
            double[] spectrum = powerSpectrum(speech, f * HOP);
            double[] mel = melEnergies(spectrum);
            for (int i = 0; i < MEL; i++) {
                mel[i] = Math.log(Math.max(1e-8, mel[i]));
            }
            for (int k = 0; k < MFCC; k++) {
                double sum = 0;
                for (int i = 0; i < MEL; i++) {
                    sum += mel[i] * Math.cos(Math.PI * k
                            * (i + 0.5) / MEL);
                }
                out[f][k] = (float) sum;
            }
            // Light delta emphasis helps separate syllable order.
            if (f > 0) {
                for (int k = 1; k < MFCC; k++) {
                    out[f][k] += (float) (0.35 * (out[f][k] - prev[k]));
                }
            }
            for (int k = 0; k < MFCC; k++) prev[k] = out[f][k];
        }
        // Cepstral mean normalization (channel/noise robustness).
        for (int k = 0; k < MFCC; k++) {
            double mean = 0;
            for (float[] frame : out) mean += frame[k];
            mean /= out.length;
            double var = 0;
            for (float[] frame : out) {
                frame[k] -= (float) mean;
                var += frame[k] * frame[k];
            }
            double std = Math.sqrt(var / out.length);
            if (std > 1e-4) {
                for (float[] frame : out) frame[k] /= (float) std;
            }
        }
        return out;
    }

    private static double[] powerSpectrum(short[] pcm, int offset) {
        double[] re = new double[FFT];
        double[] im = new double[FFT];
        double prevSample = offset > 0 ? pcm[offset - 1] / 32768.0 : 0;
        for (int i = 0; i < FRAME && offset + i < pcm.length; i++) {
            double sample = pcm[offset + i] / 32768.0;
            double emphasized = sample - 0.97 * prevSample;
            prevSample = sample;
            double window = 0.54 - 0.46 * Math.cos(
                    2 * Math.PI * i / (FRAME - 1));
            re[i] = emphasized * window;
        }
        fft(re, im);
        double[] power = new double[FFT / 2 + 1];
        for (int i = 0; i < power.length; i++) {
            power[i] = re[i] * re[i] + im[i] * im[i];
        }
        return power;
    }

    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double tr = re[i]; re[i] = re[j]; re[j] = tr;
                double ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang);
            double wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cwr = 1;
                double cwi = 0;
                for (int j = 0; j < len / 2; j++) {
                    int u = i + j;
                    int v = i + j + len / 2;
                    double vr = re[v] * cwr - im[v] * cwi;
                    double vi = re[v] * cwi + im[v] * cwr;
                    re[v] = re[u] - vr;
                    im[v] = im[u] - vi;
                    re[u] += vr;
                    im[u] += vi;
                    double nextWr = cwr * wr - cwi * wi;
                    cwi = cwr * wi + cwi * wr;
                    cwr = nextWr;
                }
            }
        }
    }

    private static double[] melEnergies(double[] power) {
        double[] out = new double[MEL];
        double lowMel = hzToMel(80);
        double highMel = hzToMel(SAMPLE_RATE / 2.0);
        int[] bins = new int[MEL + 2];
        for (int i = 0; i < bins.length; i++) {
            double mel = lowMel + (highMel - lowMel) * i
                    / (MEL + 1);
            double hz = melToHz(mel);
            bins[i] = Math.max(0, Math.min(power.length - 1,
                    (int) Math.round(hz * FFT / SAMPLE_RATE)));
        }
        for (int m = 0; m < MEL; m++) {
            int left = bins[m];
            int center = bins[m + 1];
            int right = bins[m + 2];
            double sum = 0;
            for (int k = left; k < center; k++) {
                if (center > left) {
                    sum += power[k] * (k - left)
                            / (double) (center - left);
                }
            }
            for (int k = center; k < right; k++) {
                if (right > center) {
                    sum += power[k] * (right - k)
                            / (double) (right - center);
                }
            }
            out[m] = sum;
        }
        return out;
    }

    private static double hzToMel(double hz) {
        return 2595 * Math.log10(1 + hz / 700.0);
    }

    private static double melToHz(double mel) {
        return 700 * (Math.pow(10, mel / 2595.0) - 1);
    }

    // ------------------------------------------------------------------
    // DTW matching
    // ------------------------------------------------------------------

    /** Normalized DTW distance; lower is closer. */
    static double dtwDistance(float[][] a, float[][] b) {
        if (a == null || b == null || a.length == 0
                || b.length == 0) {
            return Double.MAX_VALUE;
        }
        double ratio = (double) a.length / b.length;
        if (ratio < 0.45 || ratio > 2.2) return Double.MAX_VALUE;
        int band = Math.max(8,
                (int) (Math.max(a.length, b.length) * 0.35));
        double[] prev = new double[b.length + 1];
        double[] cur = new double[b.length + 1];
        for (int j = 0; j <= b.length; j++) {
            prev[j] = Double.POSITIVE_INFINITY;
        }
        prev[0] = 0;
        for (int i = 1; i <= a.length; i++) {
            cur[0] = Double.POSITIVE_INFINITY;
            int jFrom = Math.max(1, i - band);
            int jTo = Math.min(b.length, i + band);
            for (int j = 1; j <= b.length; j++) {
                if (j < jFrom || j > jTo) {
                    cur[j] = Double.POSITIVE_INFINITY;
                    continue;
                }
                double cost = frameDistance(a[i - 1], b[j - 1]);
                cur[j] = cost + Math.min(prev[j],
                        Math.min(cur[j - 1], prev[j - 1]));
            }
            double[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[b.length] / (a.length + b.length);
    }

    private static double frameDistance(float[] a, float[] b) {
        double sum = 0;
        int n = Math.min(a.length, b.length);
        // Skip c0 (mostly loudness); weight lower cepstra more.
        for (int i = 1; i < n; i++) {
            double d = a[i] - b[i];
            double w = i <= 6 ? 1.0 : 0.55;
            sum += w * d * d;
        }
        return Math.sqrt(sum / Math.max(1, n - 1));
    }

    /**
     * Match score: best template distance. Threshold is derived
     * from enrollment self-distances so different names/voices
     * calibrate themselves; sensitivity scales it.
     */
    static double bestDistance(float[][] candidate,
                               List<float[][]> templates) {
        double best = Double.MAX_VALUE;
        if (candidate == null || templates == null) return best;
        for (float[][] template : templates) {
            best = Math.min(best, dtwDistance(candidate, template));
        }
        return best;
    }

    static double thresholdFor(List<float[][]> templates,
                               double sensitivity) {
        if (templates == null || templates.size() < 2) return 1.15;
        double sum = 0;
        int count = 0;
        double max = 0;
        for (int i = 0; i < templates.size(); i++) {
            for (int j = i + 1; j < templates.size(); j++) {
                double d = dtwDistance(templates.get(i),
                        templates.get(j));
                if (d < Double.MAX_VALUE / 2) {
                    sum += d;
                    count++;
                    max = Math.max(max, d);
                }
            }
        }
        // v23: real-voice calibration. The old threshold was
        // tighter than normal variation of the same voice on
        // a phone mic, so enrolled names never fired at home.
        double base = count == 0 ? 1.0
                : Math.max(0.85, Math.min(1.70,
                        (sum / count) * 1.85 + 0.28));
        base = Math.max(base, Math.min(1.85, max * 1.50 + 0.20));
        return base * sensitivity;
    }

    static boolean isWake(short[] pcm, List<float[][]> templates,
                          double sensitivity) {
        float[][] candidate = features(pcm);
        if (candidate == null) return false;
        double distance = bestDistance(candidate, templates);
        return distance <= thresholdFor(templates, sensitivity);
    }

    /** The exact phrase taught and listened for: «يا + name». */
    static String wakePhraseAr(String name) {
        return "يا " + (name == null ? "" : name.trim());
    }

    /**
     * Enrollment consistency: a new sample must resemble the
     * previous ones, otherwise it was probably noise/another
     * word and would poison the templates.
     */
    static boolean sampleConsistent(float[][] candidate,
                                    List<float[][]> previous) {
        if (candidate == null) return false;
        if (previous == null || previous.isEmpty()) return true;
        return bestDistance(candidate, previous) <= 1.85;
    }

    /** {distance, threshold} for honest test feedback. */
    static double[] matchScore(short[] pcm,
                               List<float[][]> templates,
                               double sensitivity) {
        float[][] candidate = features(pcm);
        if (candidate == null) return new double[]{-1, 0};
        return new double[]{bestDistance(candidate, templates),
                thresholdFor(templates, sensitivity)};
    }
}
