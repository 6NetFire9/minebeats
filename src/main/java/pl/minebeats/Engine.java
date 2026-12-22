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
    private double wait;
    private final Path dir;
    private final float[][] sounds = new float[6][];
    private final float[] click;
    private final List<Voice> voices = new ArrayList<>();

    private static class Voice {
        final float[] data; final float gain; int pos;
        Voice(float[] d, float g) { data = d; gain = g; }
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
                mix += v.data[v.pos++] * v.gain;
                if (v.pos >= v.data.length) it.remove();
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
        } catch (IOException | RuntimeException e) {
            e.printStackTrace();
        }
    }
}
