package pl.minebeats;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.sound.sampled.*;

/** Silnik audio: osobny watek, timing liczony w probkach (niezalezny od FPS i tickow). */
public class Engine {
    static final int SR = 44100;
    static final String[] NAMES = {"Kick", "Snare", "Clap", "Hi-Hat", "Open Hat", "808"};
    final float[][] vel = new float[6][64];
    final boolean[] mute = new boolean[6];
    int bpm = 140, swing = 0, bars = 1, volume = 80;
    boolean metro, playing;
    int step, current = -1;
    static final String[] INSTRUMENTS = {"Piano", "Bell", "Pluck", "Bass"};
    static final int PITCHES = 25; // C3..C5
    final int[][] len = new int[PITCHES][64];
    final float[][] noteVel = new float[PITCHES][64];
    int instrument;
    private final Map<Integer, float[]> tones = new HashMap<>();
    private double wait;
    private final Path dir;
    private final float[][] sounds = new float[6][];
    private final float[] click;
    private final List<Voice> voices = new ArrayList<>();

    private static class Voice {
        final float[] data; final float gain; final int end; int pos;
        Voice(float[] d, float g) { this(d, g, d.length); }
        Voice(float[] d, float g, int length) { data = d; gain = g; end = Math.min(length, d.length); }
    }

    Engine(Path dir) {
        this.dir = dir;
        for (int i = 0; i < 6; i++) sounds[i] = synth(i);
        click = new float[1000];
        for (int i = 0; i < click.length; i++)
            click[i] = (float) (Math.sin(i * 2 * Math.PI * 1500 / SR) * (1 - i / 1000.0) * 0.4);
    }

    private static float[] synth(int type) {
        double[] length = {0.4, 0.25, 0.3, 0.08, 0.4, 1.2};
        float[] out = new float[(int) (length[type] * SR)];
        Random r = new Random(type);
        double phase = 0, last = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) SR;
            double n = r.nextDouble() * 2 - 1;
            double high = (n - last) * 0.5;
            last = n;
            double f = type == 0 ? 48 + 130 * Math.exp(-t * 35) : type == 5 ? 55 + 60 * Math.exp(-t * 30) : 190;
            phase += 2 * Math.PI * f / SR;
            double s;
            switch (type) {
                case 0 -> s = Math.sin(phase) * Math.exp(-t * 9);
                case 1 -> s = Math.sin(phase) * Math.exp(-t * 22) * 0.5 + high * Math.exp(-t * 18);
                case 2 -> s = high * (t < 0.03 ? Math.exp(-(t % 0.01) * 300) : Math.exp(-(t - 0.03) * 18));
                case 3 -> s = high * Math.exp(-t * 60) * 0.7;
                case 4 -> s = high * Math.exp(-t * 9) * 0.6;
                default -> s = Math.tanh(Math.sin(phase) * 2.5) * Math.exp(-t * 2.5) * 0.7;
            }
            double fade = Math.min(1, (out.length - i) / 200.0);
            out[i] = (float) (s * fade);
        }
        return out;
    }

    synchronized void preview(int track) { voices.add(new Voice(sounds[track], 0.9f)); }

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
                    default -> Math.tanh(2 * Math.sin(a)) * Math.exp(-t * 0.8);
                };
                out[i] = (float) (s * 0.35 * Math.min(1, i / 100.0) * Math.min(1, (out.length - i) / 500.0));
            }
            return out;
        });
    }

    synchronized void previewNote(int pitch) { voices.add(new Voice(tone(pitch), 0.8f, SR / 3)); }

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

    synchronized void stop() { playing = false; step = 0; current = -1; wait = 0; voices.clear(); }

    synchronized void render(float[] buf) {
        for (int i = 0; i < buf.length; i++) {
            if (playing) {
                if (wait <= 0) {
                    step %= bars * 16;
                    current = step;
                    for (int t = 0; t < 6; t++)
                        if (vel[t][step] > 0 && !mute[t]) voices.add(new Voice(sounds[t], vel[t][step]));
                    for (int p = 0; p < PITCHES; p++)
                        if (len[p][step] > 0)
                            voices.add(new Voice(tone(p), noteVel[p][step], (int) (len[p][step] * SR * 15.0 / bpm)));
                    if (metro && step % 4 == 0) voices.add(new Voice(click, 1f));
                    double s = swing / 200.0;
                    wait += SR * 15.0 / bpm * (step % 2 == 0 ? 1 + s : 1 - s);
                    step++;
                }
                wait--;
            }
            float mix = 0;
            for (Iterator<Voice> it = voices.iterator(); it.hasNext(); ) {
                Voice v = it.next();
                mix += v.data[v.pos] * v.gain * Math.min(1f, (v.end - v.pos) / 400f);
                v.pos++;
                if (v.pos >= v.end) it.remove();
            }
            buf[i] = (float) Math.tanh(mix * volume / 100.0);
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
            AudioFormat format = new AudioFormat(SR, 16, 1, true, false);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                line.open(format, 8192);
                line.start();
                float[] buf = new float[512];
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

    /** Eksport petli do WAV; zwraca komunikat dla interfejsu. */
    synchronized String export() {
        Engine copy = new Engine(dir);
        for (int t = 0; t < 6; t++) {
            copy.vel[t] = vel[t].clone();
            copy.mute[t] = mute[t];
        }
        for (int p = 0; p < PITCHES; p++) {
            copy.len[p] = len[p].clone();
            copy.noteVel[p] = noteVel[p].clone();
        }
        copy.instrument = instrument;
        copy.bpm = bpm; copy.swing = swing; copy.bars = bars; copy.volume = volume;
        copy.playing = true;
        float[] song = new float[(int) Math.round(bars * 16 * SR * 15.0 / bpm)];
        float[] tail = new float[SR];
        copy.render(song);
        copy.playing = false;
        copy.render(tail);
        float[] all = Arrays.copyOf(song, song.length + tail.length);
        System.arraycopy(tail, 0, all, song.length, tail.length);
        try {
            Path out = dir.resolve("exports");
            Files.createDirectories(out);
            String name = "beat-" + System.currentTimeMillis() + ".wav";
            AudioFormat format = new AudioFormat(SR, 16, 1, true, false);
            AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(pcm(all)), format, all.length),
                    AudioFileFormat.Type.WAVE, out.resolve(name).toFile());
            return "Zapisano exports/" + name;
        } catch (IOException e) {
            return "Blad eksportu: " + e.getMessage();
        }
    }

    synchronized void save() {
        Properties p = new Properties();
        p.setProperty("settings", bpm + "," + swing + "," + bars + "," + volume);
        for (int t = 0; t < 6; t++) {
            StringJoiner j = new StringJoiner(",");
            for (float v : vel[t]) j.add(String.valueOf(v));
            p.setProperty("track" + t, j.toString());
        }
        StringJoiner notes = new StringJoiner(";");
        for (int n = 0; n < PITCHES; n++)
            for (int s = 0; s < 64; s++)
                if (len[n][s] > 0) notes.add(n + ":" + s + ":" + len[n][s] + ":" + noteVel[n][s]);
        p.setProperty("notes", notes.toString());
        p.setProperty("instrument", String.valueOf(instrument));
        try {
            Files.createDirectories(dir.resolve("projects"));
            try (Writer w = Files.newBufferedWriter(dir.resolve("projects/autosave.properties"))) {
                p.store(w, "MineBeats");
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    synchronized void load() {
        Path file = dir.resolve("projects/autosave.properties");
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            Properties p = new Properties();
            p.load(r);
            String[] s = p.getProperty("settings").split(",");
            bpm = Integer.parseInt(s[0]); swing = Integer.parseInt(s[1]);
            bars = Integer.parseInt(s[2]); volume = Integer.parseInt(s[3]);
            for (int t = 0; t < 6; t++) {
                String[] v = p.getProperty("track" + t).split(",");
                for (int i = 0; i < 64; i++) vel[t][i] = Float.parseFloat(v[i]);
            }
            instrument = Integer.parseInt(p.getProperty("instrument", "0"));
            for (String note : p.getProperty("notes", "").split(";")) {
                if (note.isEmpty()) continue;
                String[] n = note.split(":");
                int pitch = Integer.parseInt(n[0]), start = Integer.parseInt(n[1]);
                len[pitch][start] = Integer.parseInt(n[2]);
                noteVel[pitch][start] = Float.parseFloat(n[3]);
            }
        } catch (IOException | RuntimeException e) {
            e.printStackTrace();
        }
    }
}
