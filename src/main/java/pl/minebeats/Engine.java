package pl.minebeats;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.sound.midi.*;
import javax.sound.sampled.*;

/** Silnik audio: osobny watek, timing liczony w probkach (niezalezny od FPS i tickow). */
public class Engine {
    static final int SR = 44100;
    static final String[] NAMES = {"Kick", "Snare", "Clap", "Hi-Hat", "Open Hat", "808", "Perc", "Rim", "Riser", "Downlift", "Impact", "Ambient"};
    static final int PATTERNS = 8, SONG = 64;
    private final float[][][] vels = new float[PATTERNS][DRUMS][64], nvels = new float[PATTERNS][25][64];
    private final int[][][] lens = new int[PATTERNS][25][64];
    private final int[] patBars = {1, 1, 1, 1, 1, 1, 1, 1};
    final boolean[][] arr = new boolean[PATTERNS][SONG];
    boolean songMode;
    int pat;
    float[][] vel = vels[0];
    static final int DRUMS = 12, CH = DRUMS + 1; // 6 bebnow + melodia
    final boolean[] mute = new boolean[CH], solo = new boolean[CH];
    static final String[] PARAMS = {"Vol", "Pan", "Filtr", "Drive", "Delay", "Rev", "Bas", "Góra", "Chorus"};
    final float[][] mix = new float[CH][];
    final float[] meter = new float[CH];
    private final float[] bus = new float[CH], low = new float[CH];
    private final float[] echo = new float[SR * 2];
    private final float[][] comb = {new float[1557], new float[1617], new float[1491], new float[1422]};
    private int echoPos, frame;
    static final String[] LANES = {"Głośność", "Filtr", "Pan", "Reverb", "Delay"};
    final float[][] auto = new float[5][64];
    private final float[] eqLow = new float[CH], eqHigh = new float[CH];
    private final float[][] chorus = new float[CH][2048];
    private float autoL, autoR;
    int bpm = 140, swing = 0, bars = 1, volume = 80;
    boolean metro, playing;
    int step, current = -1;
    static final String[] INSTRUMENTS = {"Piano", "Bell", "Pluck", "Bass", "Pad", "Smyczki", "Gitara", "Synth"};
    static final int PITCHES = 25; // C3..C5
    int[][] len = lens[0];
    float[][] noteVel = nvels[0];
    int instrument;
    private final Map<Integer, float[]> tones = new HashMap<>();
    private double wait;
    private final Path dir;
    private final float[][] sounds = new float[DRUMS][];
    private final float[] click;
    private final List<Voice> voices = new ArrayList<>();

    private static class Voice {
        final float[] data; final float gain; final int end; int pos, ch;
        Voice(float[] d, float g) { this(d, g, d.length); }
        Voice(float[] d, float g, int length) { data = d; gain = g; end = Math.min(length, d.length); }
    }

    Engine(Path dir) {
        this.dir = dir;
        for (int c = 0; c < CH; c++) mix[c] = new float[] {0.8f, 0.5f, 1f, 0f, 0f, 0f, 0.5f, 0.5f, 0f};
        for (int i = 0; i < DRUMS; i++) sounds[i] = synth(i, 0);
        for (int l = 0; l < 5; l++) Arrays.fill(auto[l], l < 2 ? 1f : l == 2 ? 0.5f : 0f);
        click = new float[1000];
        for (int i = 0; i < click.length; i++)
            click[i] = (float) (Math.sin(i * 2 * Math.PI * 1500 / SR) * (1 - i / 1000.0) * 0.4);
    }

    private static float[] synth(int type, int variant) {
        double pm = 1 + 0.06 * ((variant + 1) / 2) * (variant % 2 == 0 ? -1 : 1);
        double dm = variant == 0 ? 1 : 0.6 + 0.2 * (variant % 5);
        double[] length = {0.4, 0.25, 0.3, 0.08, 0.4, 1.2, 0.2, 0.08, 3, 3, 2, 4};
        float[] out = new float[(int) (length[type] * SR / Math.min(1, dm))];
        Random r = new Random(type + variant * 10);
        double phase = 0, last = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) SR * dm;
            double n = r.nextDouble() * 2 - 1;
            double high = (n - last) * 0.5;
            last = n;
            double f = type == 0 ? 48 + 130 * Math.exp(-t * 35) : type == 5 ? 55 + 60 * Math.exp(-t * 30) : 190;
            phase += 2 * Math.PI * f * pm / SR;
            double s;
            switch (type) {
                case 0 -> s = Math.sin(phase) * Math.exp(-t * 9);
                case 1 -> s = Math.sin(phase) * Math.exp(-t * 22) * 0.5 + high * Math.exp(-t * 18);
                case 2 -> s = high * (t < 0.03 ? Math.exp(-(t % 0.01) * 300) : Math.exp(-(t - 0.03) * 18));
                case 3 -> s = high * Math.exp(-t * 60) * 0.7;
                case 4 -> s = high * Math.exp(-t * 9) * 0.6;
                case 5 -> s = Math.tanh(Math.sin(phase) * 2.5) * Math.exp(-t * 2.5) * 0.7;
                case 6 -> s = Math.sin(phase * 1.6) * Math.exp(-t * 20) * 0.7;
                case 7 -> s = (Math.sin(phase * 9) * 0.5 + high) * Math.exp(-t * 90);
                case 8 -> s = (high * 0.5 + Math.sin(2 * Math.PI * (200 + 150 * t) * t) * 0.2) * Math.min(1, t / 3);
                case 9 -> s = (high * 0.4 + Math.sin(2 * Math.PI * (1100 - 160 * t) * t) * 0.25) * Math.max(0, 1 - t / 3);
                case 10 -> s = (Math.sin(phase * 0.25) + n * Math.exp(-t * 8) * 0.6) * Math.exp(-t * 2) * 0.8;
                default -> s = (Math.sin(phase * 0.7) * 0.15 + high * 0.12) * Math.sin(Math.PI * Math.min(1, t / 4));
            }
            double fade = Math.min(1, (out.length - i) / 200.0);
            out[i] = (float) (s * fade);
        }
        return out;
    }

    private void add(Voice v, int ch) { v.ch = ch; voices.add(v); }

    synchronized void preview(int track) { add(new Voice(sounds[track], 0.9f), track); }

    private float[] tone(int pitch) {
        return tones.computeIfAbsent(instrument * 100 + pitch, k -> {
            double f = 440 * Math.pow(2, (48 + pitch - 69) / 12.0);
            if (instrument == 3) f /= 2;
            float[] out = new float[SR * 3];
            for (int i = 0; i < out.length; i++) {
                double t = i / (double) SR, a = 2 * Math.PI * f * t;
                double s = switch (instrument) {
                    case 0 -> (Math.sin(a) + 0.4 * Math.sin(2 * a) * Math.exp(-t * 3) + 0.2 * Math.sin(3 * a) * Math.exp(-t * 5)) * Math.exp(-t * 2);
                    case 1 -> Math.sin(a + 3 * Math.exp(-t * 2) * Math.sin(3.5 * a)) * Math.exp(-t * 1.8);
                    case 2 -> (Math.sin(a) + Math.sin(2 * a) / 2 + Math.sin(3 * a) / 3 + Math.sin(4 * a) / 4) * Math.exp(-t * 9);
                    case 4 -> (Math.sin(a) + Math.sin(a * 1.006) + Math.sin(a * 0.994)) / 3 * Math.min(1, t * 2);
                    case 5 -> (Math.sin(a + 0.3 * Math.sin(2 * Math.PI * 5 * t)) + Math.sin(2 * a) / 2 + Math.sin(3 * a) / 3) * 0.7 * Math.min(1, t * 6);
                    case 6 -> (Math.sin(a) + Math.sin(2 * a) * Math.exp(-t * 4) + Math.sin(3 * a) * Math.exp(-t * 7) + Math.sin(5 * a) * Math.exp(-t * 12) / 2) * 0.6 * Math.exp(-t * 3);
                    case 7 -> (2 * ((f * t) % 1) - 1) * 0.6 * Math.exp(-t * 1.5);
                    default -> Math.tanh(2 * Math.sin(a)) * Math.exp(-t * 0.8);
                };
                out[i] = (float) (s * 0.35 * Math.min(1, i / 100.0) * Math.min(1, (out.length - i) / 500.0));
            }
            return out;
        });
    }

    synchronized void previewNote(int pitch) { add(new Voice(tone(pitch), 0.8f, SR / 3), DRUMS); }

    /** Poczatek nuty zajmujacej dany krok albo -1. */
    int noteAt(int pitch, int at) {
        for (int s = at; s >= 0; s--)
            if (len[pitch][s] > 0) return s + len[pitch][s] > at ? s : -1;
        return -1;
    }

    synchronized void setLength(int pitch, int start, int length) {
        int max = 1;
        while (start + max < 64 && max < length && len[pitch][start + max] == 0) max++;
        len[pitch][start] = max;
    }

    synchronized void play() { playing = !playing; }

    synchronized void stop() { playing = false; step = 0; current = -1; wait = 0; voices.clear();
        Arrays.fill(echo, 0); Arrays.fill(low, 0); Arrays.fill(meter, 0);
        for (float[] c : comb) Arrays.fill(c, 0);
    }

    synchronized void render(float[] buf) {
        for (int i = 0; i < buf.length; i += 2) {
            if (playing) {
                if (wait <= 0) {
                    step %= total();
                    current = step;
                    for (int[] h : active(step)) {
                        int n = h[0], at = h[1];
                        for (int t = 0; t < DRUMS; t++)
                            if (vels[n][t][at] > 0) add(new Voice(sounds[t], vels[n][t][at]), t);
                        for (int p = 0; p < PITCHES; p++)
                            if (lens[n][p][at] > 0)
                                add(new Voice(tone(p), nvels[n][p][at], (int) (lens[n][p][at] * SR * 15.0 / bpm)), DRUMS);
                    }
                    if (metro && step % 4 == 0) add(new Voice(click, 1f), -1);
                    double s = swing / 200.0;
                    wait += SR * 15.0 / bpm * (step % 2 == 0 ? 1 + s : 1 - s);
                    step++;
                }
                wait--;
            }
            float dry = 0, left = 0, right = 0, toEcho = 0, toVerb = 0;
            Arrays.fill(bus, 0);
            for (Iterator<Voice> it = voices.iterator(); it.hasNext(); ) {
                Voice v = it.next();
                float x = v.data[v.pos] * v.gain * Math.min(1f, (v.end - v.pos) / 400f);
                if (v.ch < 0) dry += x; else bus[v.ch] += x;
                if (++v.pos >= v.end) it.remove();
            }
            boolean anySolo = false;
            for (boolean s : solo) anySolo |= s;
            float[] a = {1, 1, 0.5f, 0, 0};
            if (songMode && current >= 0) {
                int b0 = current / 16, b1 = Math.min(63, b0 + 1);
                for (int l = 0; l < 5; l++) a[l] = auto[l][b0] + (auto[l][b1] - auto[l][b0]) * (current % 16) / 16f;
            }
            for (int c = 0; c < CH; c++) {
                float[] m = mix[c];
                low[c] += m[2] * m[2] * (bus[c] - low[c]);
                float x = low[c];
                if (m[3] > 0) x = (float) (Math.tanh(x * (1 + m[3] * 12)) / (1 + m[3]));
                eqLow[c] += 0.03f * (x - eqLow[c]);
                eqHigh[c] += 0.35f * (x - eqHigh[c]);
                x += eqLow[c] * (m[6] * 2 - 1) + (x - eqHigh[c]) * (m[7] * 2 - 1);
                chorus[c][frame & 2047] = x;
                if (m[8] > 0)
                    x += chorus[c][(frame - 660 - (int) (220 * Math.sin(frame * 0.0001 + c))) & 2047] * m[8];
                x *= mute[c] || (anySolo && !solo[c]) ? 0 : m[0] * 1.25f;
                meter[c] = Math.max(meter[c] * 0.9997f, Math.abs(x));
                left += x * Math.min(1, 2 - 2 * m[1]);
                right += x * Math.min(1, 2 * m[1]);
                toEcho += x * m[4];
                toVerb += x * m[5];
            }
            toEcho += (left + right) * 0.5f * a[4];
            toVerb += (left + right) * 0.5f * a[3];
            float delayed = echo[(echoPos - (int) (SR * 45.0 / bpm) + echo.length) % echo.length];
            echo[echoPos] = toEcho + delayed * 0.4f;
            echoPos = (echoPos + 1) % echo.length;
            float verb = 0;
            for (float[] line : comb) {
                int at = frame % line.length;
                verb += line[at];
                line[at] = toVerb * 0.3f + line[at] * 0.8f;
            }
            frame = (frame + 1) % 100000000;
            float wet = dry + delayed + verb * 0.4f, master = volume / 100f;
            float l = (left + wet) * master, r = (right + wet) * master;
            float cut = a[1] * a[1];
            autoL += cut * (l - autoL);
            autoR += cut * (r - autoR);
            l = autoL * a[0] * Math.min(1, 2 - 2 * a[2]);
            r = autoR * a[0] * Math.min(1, 2 * a[2]);
            if (comp) {
                float peak = Math.max(Math.abs(l), Math.abs(r));
                env = peak > env ? env + (peak - env) * 0.01f : env * 0.9997f;
                float gain = 1.3f * (env > 0.4f ? (0.4f + (env - 0.4f) * 0.3f) / env : 1);
                l *= gain;
                r *= gain;
            }
            buf[i] = (float) Math.tanh(l);
            buf[i + 1] = (float) Math.tanh(r);
            if (++scopeTick % 16 == 0) scope[scopeTick / 16 % scope.length] = (buf[i] + buf[i + 1]) / 2;
        }
    }

    private static byte[] pcm(float[] f) {
        byte[] b = new byte[f.length * 2];
        for (int i = 0; i < f.length; i++) {
            int s = (int) (f[i] * 32767);
            b[i * 2] = (byte) s;
            b[i * 2 + 1] = (byte) (s >> 8);
        }
        return b;
    }

    void start() {
        Thread thread = new Thread(() -> {
            AudioFormat format = new AudioFormat(SR, 16, 2, true, false);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                line.open(format, 16384);
                line.start();
                float[] buf = new float[1024];
                while (true) {
                    render(buf);
                    line.write(pcm(buf), 0, buf.length * 2);
                }
            } catch (LineUnavailableException | IllegalArgumentException e) {
                e.printStackTrace();
            }
        }, "MineBeats-Audio");
        thread.setDaemon(true);
        thread.start();
    }

    final String[] soundName = {"0", "0", "0", "0", "0", "0", "0", "0", "0", "0", "0", "0"};

    /** "0".."9" to brzmienia syntezowane, reszta to pliki z musicstudio/imports. */
    private List<String> library() {
        List<String> names = new ArrayList<>();
        for (int v = 0; v < 10; v++) names.add(String.valueOf(v));
        try {
            Path folder = dir.resolve("imports");
            Files.createDirectories(folder);
            try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.{wav,WAV}")) {
                for (Path f : files) names.add(f.getFileName().toString());
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return names;
    }

    synchronized String setSound(int t, String name) {
        try {
            sounds[t] = name.length() == 1 ? synth(t, Integer.parseInt(name)) : readWav(dir.resolve("imports").resolve(name));
            soundName[t] = name;
            return NAMES[t] + ": " + (name.length() == 1 ? "brzmienie " + (Integer.parseInt(name) + 1) : name);
        } catch (IOException | UnsupportedAudioFileException | RuntimeException e) {
            return "Nie da sie wczytac " + name;
        }
    }

    synchronized String nextSound(int t) {
        List<String> all = library();
        String result = setSound(t, all.get((all.indexOf(soundName[t]) + 1) % all.size()));
        preview(t);
        return result;
    }

    private static float[] readWav(Path file) throws IOException, UnsupportedAudioFileException {
        AudioFormat target = new AudioFormat(SR, 16, 1, true, false);
        try (AudioInputStream in = AudioSystem.getAudioInputStream(file.toFile());
             AudioInputStream converted = AudioSystem.getAudioInputStream(target, in)) {
            byte[] b = converted.readNBytes(SR * 2 * 10);
            float[] out = new float[Math.max(1, b.length / 2)];
            for (int i = 0; i < b.length / 2; i++)
                out[i] = (short) ((b[i * 2] & 255) | (b[i * 2 + 1] << 8)) / 32768f;
            return out;
        }
    }

    static final String[] STYLES = {"Trap", "Drill", "Boom Bap", "House", "Techno", "Lo-Fi", "Phonk", "Ambient"};
    private static final int[] TEMPO = {140, 142, 90, 124, 132, 78, 130, 70};
    // kick, snare, clap, hat, open hat, 808
    private static final String[][] BEATS = {
        {"x......x..x.....", "................", "........x.......", "x.x.x.x.x.x.xxxx", "................", "x......x..x....."},
        {"x.........x.....", "........x.....x.", "................", "x..x..x.x..x..x.", "................", "x.....x...x..x.."},
        {"x......x.xx.....", "....x.......x...", "................", "x.o.x.o.x.o.x.o.", "................", "................"},
        {"x...x...x...x...", "................", "....x.......x...", "................", "..x...x...x...x.", "................"},
        {"x...x...x...x...", "................", "............x...", "ooxoooxoooxoooxo", "..x.......x.....", "................"},
        {"x......x..x.....", "....x.......x..o", "................", "o.x.o.x.o.x.o.x.", "................", "................"},
        {"x..x..x.x..x....", "................", "....x.......x...", "x.x.x.x.x.x.x.x.", "......x.......x.", "x..x..x.x..x...."},
        {"x...............", "................", "........o.......", "....o.......o...", "..............o.", "x..............."}
    };

    boolean comp;
    private float env;
    final float[] scope = new float[128];
    private int scopeTick;

    private record Snap(int pat, int bars, float[][] vel, int[][] len, float[][] noteVel, boolean[][] arr) { }
    private final Deque<Snap> history = new ArrayDeque<>();
    private Snap clip;

    private Snap snap() {
        float[][] v = new float[DRUMS][], nv = new float[PITCHES][];
        int[][] l = new int[PITCHES][];
        boolean[][] a = new boolean[PATTERNS][];
        for (int i = 0; i < DRUMS; i++) v[i] = vel[i].clone();
        for (int i = 0; i < PITCHES; i++) { l[i] = len[i].clone(); nv[i] = noteVel[i].clone(); }
        for (int i = 0; i < PATTERNS; i++) a[i] = arr[i].clone();
        return new Snap(pat, bars, v, l, nv, a);
    }

    private void apply(Snap s) {
        bars = s.bars;
        for (int i = 0; i < DRUMS; i++) System.arraycopy(s.vel[i], 0, vel[i], 0, 64);
        for (int i = 0; i < PITCHES; i++) {
            System.arraycopy(s.len[i], 0, len[i], 0, 64);
            System.arraycopy(s.noteVel[i], 0, noteVel[i], 0, 64);
        }
    }

    synchronized void remember() {
        history.push(snap());
        if (history.size() > 60) history.removeLast();
    }

    synchronized String undo() {
        Snap s = history.poll();
        if (s == null) return "Nie ma czego cofnąć";
        select(s.pat);
        apply(s);
        for (int i = 0; i < PATTERNS; i++) System.arraycopy(s.arr[i], 0, arr[i], 0, SONG);
        return "Cofnięto";
    }

    synchronized String copyPattern() {
        clip = snap();
        return "Skopiowano pattern " + (char) ('A' + pat);
    }

    synchronized String pastePattern() {
        if (clip == null) return "Najpierw skopiuj (Ctrl+C)";
        remember();
        apply(clip);
        return "Wklejono do patternu " + (char) ('A' + pat);
    }

    synchronized void demo() {
        int[] notes = {12, 15, 19, 15, 8, 12, 15, 12, 3, 7, 10, 7, 10, 14, 17, 14};
        for (int[] row : len) Arrays.fill(row, 0);
        for (int i = 0; i < bars * 16; i += 2) {
            int p = notes[i / 2 % notes.length];
            len[p][i] = 2;
            noteVel[p][i] = 0.8f;
        }
    }

    synchronized void preset(int style) {
        bpm = TEMPO[style];
        for (int t = 0; t < 6; t++)
            for (int i = 0; i < 64; i++) {
                char c = BEATS[style][t].charAt(i % 16);
                vel[t][i] = c == 'x' ? 0.8f : c == 'o' ? 0.4f : 0;
            }
    }

    synchronized void select(int n) {
        patBars[pat] = bars;
        pat = n;
        vel = vels[n];
        len = lens[n];
        noteVel = nvels[n];
        bars = patBars[n];
    }

    private int barsOf(int n) { return n == pat ? bars : patBars[n]; }

    /** Dlugosc odtwarzanej petli w krokach. */
    int total() {
        if (!songMode) return bars * 16;
        int last = 0;
        for (boolean[] row : arr)
            for (int i = 0; i < SONG; i++)
                if (row[i]) last = Math.max(last, i);
        return (last + 1) * 16;
    }

    /** Pary {pattern, krok w patternie} grajace w danym kroku. */
    private List<int[]> active(int at) {
        List<int[]> out = new ArrayList<>();
        if (!songMode) {
            out.add(new int[] {pat, at});
            return out;
        }
        int bar = at / 16;
        for (int n = 0; n < PATTERNS; n++) {
            if (!arr[n][bar]) continue;
            int first = bar;
            while (first > 0 && arr[n][first - 1]) first--;
            out.add(new int[] {n, (bar - first) % barsOf(n) * 16 + at % 16});
        }
        return out;
    }

    /** Krok edytowanego patternu, ktory teraz gra, albo -1. */
    synchronized int localStep() {
        if (current < 0) return -1;
        for (int[] h : active(current))
            if (h[0] == pat) return h[1];
        return -1;
    }

    synchronized String exportMidi() {
        try {
            Sequence seq = new Sequence(Sequence.PPQ, 96);
            Track track = seq.createTrack();
            int us = 60000000 / bpm;
            track.add(new MidiEvent(new MetaMessage(0x51, new byte[] {(byte) (us >> 16), (byte) (us >> 8), (byte) us}, 3), 0));
            int[] drums = {36, 38, 39, 42, 46, 35, 45, 37, 55, 57, 49, 52};
            for (int i = 0; i < total(); i++) {
                long tick = i * 24L + (i % 2) * (swing * 12 / 100);
                for (int[] h : active(i)) {
                    for (int t = 0; t < DRUMS; t++)
                        if (vels[h[0]][t][h[1]] > 0) note(track, 9, drums[t], vels[h[0]][t][h[1]], tick, 12);
                    for (int p = 0; p < PITCHES; p++)
                        if (lens[h[0]][p][h[1]] > 0)
                            note(track, 0, (instrument == 3 ? 36 : 48) + p, nvels[h[0]][p][h[1]], tick, lens[h[0]][p][h[1]] * 24);
                }
            }
            Path out = dir.resolve("exports");
            Files.createDirectories(out);
            String name = "beat-" + System.currentTimeMillis() + ".mid";
            MidiSystem.write(seq, 1, out.resolve(name).toFile());
            return "Zapisano exports/" + name;
        } catch (IOException | InvalidMidiDataException e) {
            return "Blad eksportu: " + e.getMessage();
        }
    }

    private static void note(Track track, int ch, int key, float v, long tick, long length) throws InvalidMidiDataException {
        track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON, ch, key, Math.max(1, (int) (v * 127))), tick));
        track.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF, ch, key, 0), tick + length));
    }

    /** Eksport petli do WAV; zwraca komunikat dla interfejsu. */
    synchronized String export() {
        Engine copy = new Engine(dir);
        for (int n = 0; n < PATTERNS; n++) {
            for (int t = 0; t < DRUMS; t++) copy.vels[n][t] = vels[n][t].clone();
            for (int p = 0; p < PITCHES; p++) {
                copy.lens[n][p] = lens[n][p].clone();
                copy.nvels[n][p] = nvels[n][p].clone();
            }
            copy.patBars[n] = patBars[n];
            copy.arr[n] = arr[n].clone();
        }
        for (int t = 0; t < DRUMS; t++) copy.sounds[t] = sounds[t];
        copy.songMode = songMode;
        copy.comp = comp;
        for (int l = 0; l < 5; l++) copy.auto[l] = auto[l].clone();
        copy.bars = bars;
        copy.select(pat);
        for (int c = 0; c < CH; c++) {
            copy.mix[c] = mix[c].clone();
            copy.mute[c] = mute[c];
            copy.solo[c] = solo[c];
        }
        copy.instrument = instrument;
        copy.bpm = bpm; copy.swing = swing; copy.volume = volume;
        copy.playing = true;
        float[] song = new float[(int) Math.round(total() * SR * 15.0 / bpm) * 2];
        float[] tail = new float[SR * 4];
        copy.render(song);
        copy.playing = false;
        copy.render(tail);
        float[] all = Arrays.copyOf(song, song.length + tail.length);
        System.arraycopy(tail, 0, all, song.length, tail.length);
        try {
            Path out = dir.resolve("exports");
            Files.createDirectories(out);
            String name = "beat-" + System.currentTimeMillis() + ".wav";
            AudioFormat format = new AudioFormat(SR, 16, 2, true, false);
            AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(pcm(all)), format, all.length / 2),
                    AudioFileFormat.Type.WAVE, out.resolve(name).toFile());
            return "Zapisano exports/" + name;
        } catch (IOException e) {
            return "Blad eksportu: " + e.getMessage();
        }
    }

    int slot = 1;

    private Path projectFile() {
        return dir.resolve("projects").resolve(slot == 1 ? "autosave.properties" : "projekt-" + slot + ".properties");
    }

    synchronized void switchSlot(int next) {
        if (next == slot) return;
        save();
        stop();
        slot = next;
        load();
    }

    synchronized void save() {
        patBars[pat] = bars;
        Properties p = new Properties();
        p.setProperty("settings", bpm + "," + swing + "," + bars + "," + volume);
        p.setProperty("instrument", String.valueOf(instrument));
        p.setProperty("comp", String.valueOf(comp));
        for (int l = 0; l < 5; l++) {
            StringJoiner j = new StringJoiner(",");
            for (float v : auto[l]) j.add(String.valueOf(v));
            p.setProperty("auto" + l, j.toString());
        }
        for (int t = 0; t < DRUMS; t++) p.setProperty("sound" + t, soundName[t]);
        for (int n = 0; n < PATTERNS; n++) {
            String key = "p" + n + ".";
            p.setProperty(key + "bars", String.valueOf(patBars[n]));
            for (int t = 0; t < DRUMS; t++) {
                StringJoiner j = new StringJoiner(",");
                for (float v : vels[n][t]) j.add(String.valueOf(v));
                p.setProperty(key + "track" + t, j.toString());
            }
            StringJoiner notes = new StringJoiner(";");
            for (int k = 0; k < PITCHES; k++)
                for (int s = 0; s < 64; s++)
                    if (lens[n][k][s] > 0) notes.add(k + ":" + s + ":" + lens[n][k][s] + ":" + nvels[n][k][s]);
            p.setProperty(key + "notes", notes.toString());
            StringJoiner song = new StringJoiner(",");
            for (boolean b : arr[n]) song.add(b ? "1" : "0");
            p.setProperty("song" + n, song.toString());
        }
        for (int c = 0; c < CH; c++) {
            StringJoiner m = new StringJoiner(",");
            for (float v : mix[c]) m.add(String.valueOf(v));
            p.setProperty("mix" + c, m + "," + mute[c] + "," + solo[c]);
        }
        try {
            Files.createDirectories(dir.resolve("projects"));
            try (Writer w = Files.newBufferedWriter(projectFile())) {
                p.store(w, "MineBeats");
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    synchronized void load() {
        Path file = projectFile();
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            Properties p = new Properties();
            p.load(r);
            String[] s = p.getProperty("settings").split(",");
            bpm = Integer.parseInt(s[0]); swing = Integer.parseInt(s[1]); volume = Integer.parseInt(s[3]);
            instrument = Integer.parseInt(p.getProperty("instrument", "0"));
            for (int t = 0; t < DRUMS; t++) setSound(t, p.getProperty("sound" + t, "0"));
            comp = Boolean.parseBoolean(p.getProperty("comp", "false"));
            history.clear();
            for (int l = 0; l < 5; l++) {
                String[] v = p.getProperty("auto" + l, "").split(",");
                for (int i = 0; i < Math.min(64, v.length); i++)
                    if (!v[i].isEmpty()) auto[l][i] = Float.parseFloat(v[i]);
            }
            boolean old = !p.containsKey("p0.bars");
            for (int n = 0; n < (old ? 1 : PATTERNS); n++) {
                String key = old ? "" : "p" + n + ".";
                patBars[n] = Integer.parseInt(old ? s[2] : p.getProperty(key + "bars"));
                for (int t = 0; t < DRUMS; t++) {
                    String[] v = p.getProperty(key + "track" + t, "").split(",");
                    for (int i = 0; i < (v.length < 64 ? 0 : 64); i++) vels[n][t][i] = Float.parseFloat(v[i]);
                }
                for (int[] row : lens[n]) Arrays.fill(row, 0);
                for (String note : p.getProperty(key + "notes", "").split(";")) {
                    if (note.isEmpty()) continue;
                    String[] v = note.split(":");
                    int k = Integer.parseInt(v[0]), at = Integer.parseInt(v[1]);
                    lens[n][k][at] = Integer.parseInt(v[2]);
                    nvels[n][k][at] = Float.parseFloat(v[3]);
                }
            }
            pat = 0;
            vel = vels[0];
            len = lens[0];
            noteVel = nvels[0];
            bars = patBars[0];
            for (int n = 0; n < PATTERNS; n++) {
                String[] v = p.getProperty("song" + n, "").split(",");
                for (int i = 0; i < Math.min(SONG, v.length); i++) arr[n][i] = v[i].equals("1");
            }
            for (int c = 0; c < CH; c++) {
                boolean six = !p.containsKey("mix12");
                if (six && c > 5 && c < DRUMS) continue;
                String[] m = p.getProperty("mix" + (six && c == DRUMS ? 6 : c), "").split(",");
                if (m.length < 8) continue;
                int count = m.length - 2;
                for (int i = 0; i < count; i++) mix[c][i] = Float.parseFloat(m[i]);
                mute[c] = Boolean.parseBoolean(m[count]);
                solo[c] = Boolean.parseBoolean(m[count + 1]);
            }
        } catch (IOException | RuntimeException e) {
            e.printStackTrace();
        }
    }
}
