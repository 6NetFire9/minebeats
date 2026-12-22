package pl.minebeats;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class StudioScreen extends Screen {
    private static final int[] COLORS = {0xFFFF5C6C, 0xFFFFA94D, 0xFFFFE066, 0xFF51CF66, 0xFF22B8CF, 0xFFB197FC};
    private final Engine engine;
    private int page;
    private int view, mouseX, mouseY, songPage, style;
    private record Slider(int x, int y, int w, int h, float[] values, int index) { }
    private final List<Slider> sliders = new ArrayList<>();
    private Slider active;
    private int dragPitch = -1, dragStart, dragOffset;
    private boolean resizing;
    private String status = "LPM: krok | scroll: velocity | PPM na nazwie: inne brzmienie";

    private record Button(int x, int y, int w, Runnable action) { }
    private final List<Button> buttons = new ArrayList<>();

    StudioScreen(Engine engine) {
        super(Component.literal("MineBeats"));
        this.engine = engine;
    }

    private static final int GX = 110;

    private int cell() { return Math.max(10, Math.min(40, (width - GX - 8) / 16)); }

    private int drumRow() { return Math.max(20, Math.min(34, (height - 130) / 6)); }

    private int songRow() { return Math.max(16, Math.min(26, (height - 130) / 8)); }

    private int button(GuiGraphics g, int x, int y, String text, boolean on, Runnable action) {
        int w = font.width(text) + 8;
        g.fill(x, y, x + w, y + sh - 2, on ? 0xFF12B886 : mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + sh - 2 ? 0xFF4C566A : 0xFF343A46);
        g.drawString(font, text, x + 4, y + 3, 0xFFFFFFFF, false);
        buttons.add(new Button(x, y, w, action));
        return x + w + 3;
    }

    private static int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        buttons.clear();
        sliders.clear();
        mouseX = mx;
        mouseY = my;
        g.fill(0, 0, width, height, 0xFF15171E);
        g.fill(0, 0, width, 72, 0xFF1F2430);
        g.fill(0, 72, width, 73, 0xFF20C997);
        g.fill(0, height - 13, width, height, 0xFF1F2430);
        g.drawString(font, "MINEBEATS", 6, 6, 0xFF20C997, false);
        page = Math.min(page, engine.bars - 1);

        int x = 6;
        x = button(g, x, 20, engine.playing ? "Pauza" : "Play", engine.playing, engine::play);
        x = button(g, x, 20, "Stop", false, engine::stop);
        x = button(g, x, 20, "Metronom", engine.metro, () -> engine.metro = !engine.metro);
        x = x = button(g, x, 20, "Eksport WAV", false, () -> status = engine.export());
        x = button(g, x, 20, "MIDI", false, () -> status = engine.exportMidi());
        x = button(g, x, 20, "Wyczysc takt", false, () -> {
            if (view >= 2) return;
            if (view == 1) {
                for (int[] row : engine.len)
                    for (int i = 0; i < 16; i++) row[page * 16 + i] = 0;
                return;
            }
            for (float[] track : engine.vel)
                for (int i = 0; i < 16; i++) track[page * 16 + i] = 0;
        });
        String[] tabs = {"Bebny", "Piano Roll", "Mikser", "Utwor"};
        int tx = 70;
        for (int i = 0; i < 4; i++) {
            int tab = i;
            tx = button(g, tx, 3, tabs[i], view == i, () -> view = tab);
        }
        button(g, tx + 6, 3, engine.songMode ? "Gra: utwor" : "Gra: pattern", false, () -> {
            engine.stop();
            engine.songMode = !engine.songMode;
        });

        x = 6;
        x = stepper(g, x, "BPM " + engine.bpm, d -> engine.bpm = clamp(engine.bpm + d * 5, 40, 300));
        x = stepper(g, x, "Swing " + engine.swing, d -> engine.swing = clamp(engine.swing + d * 10, 0, 100));
        x = stepper(g, x, "Vol " + engine.volume, d -> engine.volume = clamp(engine.volume + d * 10, 0, 100));
        stepper(g, x, "Projekt " + engine.slot, d -> {
            engine.switchSlot(clamp(engine.slot + d, 1, 8));
            status = "Otwarty projekt " + engine.slot;
        });
        x = stepper(g, 6, 56, "Takty " + engine.bars, d -> engine.bars = clamp(engine.bars + d, 1, 4));
        x = stepper(g, x + 8, 56, "Widok " + (page + 1), d -> page = clamp(page + d, 0, engine.bars - 1));
        stepper(g, x + 8, 56, "Pattern " + (char) ('A' + engine.pat),
                d -> engine.select(clamp(engine.pat + d, 0, Engine.PATTERNS - 1)));

        g.drawString(font, status, 6, height - 10, 0xFFFFE066, false);
        if (view == 3) {
            drawSong(g);
            return;
        }
        if (view == 2) {
            drawMixer(g);
            return;
        }
        if (view == 1) {
            drawPiano(g);
            return;
        }
        int c = cell(), rh = drumRow(), bh = rh - 3;
        for (int i = 0; i < 16; i += 4)
            g.drawString(font, "Beat " + (i / 4 + 1), GX + i * c + 1, 77, 0xFFFFFFFF, false);
        for (int t = 0; t < 6; t++) {
            int y = 88 + t * rh, track = t, mid = y + (bh - 14) / 2;
            g.fill(4, y, 8, y + bh, COLORS[t]);
            button(g, 11, mid, Engine.NAMES[t], false, () -> engine.preview(track));
            button(g, GX - 20, mid, "M", engine.mute[t], () -> engine.mute[track] = !engine.mute[track]);
            for (int i = 0; i < 16; i++) {
                int sx = GX + i * c, index = page * 16 + i;
                float v = engine.vel[t][index];
                g.fill(sx, y, sx + c - 2, y + bh, i / 4 % 2 == 0 ? 0xFF4A5368 : 0xFF2C313D);
                if (v > 0) g.fill(sx, y + bh - Math.round(bh * v), sx + c - 2, y + bh, COLORS[t]);
                if (!engine.songMode && engine.current == index) g.fill(sx, y, sx + c - 2, y + bh, 0x66FFFFFF);
                if (mouseX >= sx && mouseX < sx + c && mouseY >= y && mouseY < y + rh) g.renderOutline(sx, y, c - 2, bh, 0xFFFFFFFF);
            }
        }
        int nx = button(g, 6, 92 + 6 * drumRow(), "Styl: " + Engine.STYLES[style], false, () -> style = (style + 1) % Engine.STYLES.length);
        button(g, nx, 92 + 6 * drumRow(), "Wczytaj beat (nadpisze bebny)", false, () -> {
            engine.preset(style);
            status = "Wczytano " + Engine.STYLES[style];
        });
    }

    private void slider(GuiGraphics g, int x, int y, int w, int h, float[] values, int index, int color) {
        g.fill(x, y, x + w, y + h, 0xFF0E1015);
        if (h > w) g.fill(x, y + h - Math.round(h * values[index]), x + w, y + h, color);
        else g.fill(x, y, x + Math.round(w * values[index]), y + h, color);
        sliders.add(new Slider(x, y, w, h, values, index));
    }

    private void drawMixer(GuiGraphics g) {
        int w = Math.min(90, (width - 12) / Engine.CH);
        for (int c = 0; c < Engine.CH; c++) {
            int x = 6 + c * w, channel = c;
            int color = c < 6 ? COLORS[c] : 0xFF20C997;
            g.fill(x, 76, x + w - 3, height - 14, 0xFF232834);
            g.fill(x, 76, x + w - 3, 78, color);
            g.drawString(font, font.plainSubstrByWidth(c < 6 ? Engine.NAMES[c] : "Melodia", w - 6), x + 2, 81, 0xFFFFFFFF, false);
            int next = button(g, x + 2, 91, "M", engine.mute[c], () -> engine.mute[channel] = !engine.mute[channel]);
            button(g, next, 91, "S", engine.solo[c], () -> engine.solo[channel] = !engine.solo[channel]);
            slider(g, x + 6, 108, 10, 42, engine.mix[c], 0, color);
            int level = Math.round(42 * Math.min(1, engine.meter[c]));
            g.fill(x + 22, 150 - level, x + 27, 150, level > 36 ? 0xFFFF5C6C : 0xFF51CF66);
            for (int i = 1; i < 6; i++) {
                int y = 153 + (i - 1) * Math.max(13, Math.min(20, (height - 180) / 5));
                slider(g, x + 2, y, w - 7, 11, engine.mix[c], i, 0xFF495774);
                g.drawString(font, Engine.PARAMS[i], x + 4, y + 2, 0xFFFFFFFF, false);
            }
        }
    }

    private void slide(double mx, double my) {
        Slider s = active;
        double v = s.h > s.w ? (s.y + s.h - my) / s.h : (mx - s.x) / s.w;
        s.values[s.index] = (float) Math.max(0, Math.min(1, v));
    }

    private void drawSong(GuiGraphics g) {
        int c = cell(), first = songPage * 16;
        for (int i = 0; i < 16; i += 4) g.drawString(font, String.valueOf(first + i + 1), GX + i * c, 77, 0xFFADB5BD, false);
        for (int n = 0; n < Engine.PATTERNS; n++) {
            int sh = songRow(), y = 88 + n * sh, row = n;
            button(g, 6, y, "Pattern " + (char) ('A' + n), engine.pat == n, () -> engine.select(row));
            for (int i = 0; i < 16; i++) {
                int sx = GX + i * c, bar = first + i;
                g.fill(sx, y, sx + c - 1, y + sh - 2, engine.arr[n][bar] ? COLORS[n % COLORS.length] : i % 4 == 0 ? 0xFF3B4252 : 0xFF2C313D);
                if (engine.songMode && engine.current >= 0 && engine.current / 16 == bar)
                    g.fill(sx, y, sx + c - 1, y + sh - 2, 0x55FFFFFF);
            }
        }
        g.drawString(font, "Klik: klocek = 1 takt | scroll: dalsze takty | tryb: Gra: utwor", 6, height - 23, 0xFFADB5BD, false);
    }

    private int rowHeight() { return Math.max(6, Math.min(16, (height - 90) / Engine.PITCHES)); }

    private int pitchAt(double my) {
        int row = (int) Math.floor((my - 74) / rowHeight());
        return row >= 0 && row < Engine.PITCHES ? Engine.PITCHES - 1 - row : -1;
    }

    private void drawPiano(GuiGraphics g) {
        button(g, 250, 56, Engine.INSTRUMENTS[engine.instrument], false,
                () -> engine.instrument = (engine.instrument + 1) % Engine.INSTRUMENTS.length);
        int c = cell(), h = rowHeight();
        for (int p = 0; p < Engine.PITCHES; p++) {
            int y = 74 + (Engine.PITCHES - 1 - p) * h, key = p % 12;
            boolean black = key == 1 || key == 3 || key == 6 || key == 8 || key == 10;
            g.fill(70, y, GX - 2, y + h - 1, black ? 0xFF222222 : 0xFFEEEEEE);
            if (key == 0) g.drawString(font, "C" + (3 + p / 12), 54, y - 1, 0xFFADB5BD, false);
            for (int i = 0; i < 16; i++) {
                int sx = GX + i * c, index = page * 16 + i;
                g.fill(sx, y, sx + c - 1, y + h - 1, i % 4 == 0 ? 0xFF3B4252 : black ? 0xFF22262F : 0xFF2C313D);
                int start = engine.noteAt(p, index);
                if (start >= 0) {
                    int alpha = (int) (80 + 175 * engine.noteVel[p][start]) << 24;
                    g.fill(sx - (start < index && i > 0 ? 1 : 0), y, sx + c - 1, y + h - 1, alpha | 0x20C997);
                }
                if (!engine.songMode && engine.current == index) g.fill(sx, y, sx + c - 1, y + h - 1, 0x33FFFFFF);
            }
        }
        if (74 + Engine.PITCHES * h < height - 24) g.drawString(font, "Klawisze Z-M i Q-U graja | Ciagnij: ruch | Shift: dlugosc | PPM: usun | scroll: velocity", 6, height - 23, 0xFFADB5BD, false);
    }

    private void pianoClick(double mx, double my, int mouse) {
        int p = pitchAt(my), s = stepAt(mx);
        if (p < 0) return;
        if (mx >= 70 && mx < GX - 2) engine.previewNote(p);
        if (s < 0) return;
        int start = engine.noteAt(p, s);
        if (mouse == 1) {
            if (start >= 0) engine.len[p][start] = 0;
            return;
        }
        if (mouse != 0) return;
        resizing = start < 0 || hasShiftDown();
        if (start < 0) {
            start = s;
            engine.noteVel[p][s] = 0.8f;
            engine.setLength(p, s, 1);
        }
        dragPitch = p;
        dragStart = start;
        dragOffset = s - start;
        engine.previewNote(p);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int mouse, double dx, double dy) {
        if (active != null) {
            slide(mx, my);
            return true;
        }
        if (view != 1 || dragPitch < 0) return false;
        int s = stepAt(mx), p = pitchAt(my);
        if (s < 0) return true;
        if (resizing) {
            engine.setLength(dragPitch, dragStart, Math.max(1, s - dragStart + 1));
        } else if (p >= 0) {
            int target = Math.max(0, s - dragOffset);
            int length = engine.len[dragPitch][dragStart];
            float velocity = engine.noteVel[dragPitch][dragStart];
            engine.len[dragPitch][dragStart] = 0;
            if (engine.noteAt(p, target) < 0) {
                dragPitch = p;
                dragStart = target;
            }
            engine.noteVel[dragPitch][dragStart] = velocity;
            engine.setLength(dragPitch, dragStart, length);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int mouse) {
        dragPitch = -1;
        active = null;
        return super.mouseReleased(mx, my, mouse);
    }

    private interface Change { void by(int direction); }

    private int stepper(GuiGraphics g, int x, String label, Change change) {
        return stepper(g, x, 38, label, change) + 8;
    }

    private int stepper(GuiGraphics g, int x, int y, String label, Change change) {
        x = button(g, x, y, "-", false, () -> change.by(-1));
        g.drawString(font, label, x, y + 3, 0xFFFFFFFF, false);
        return button(g, x + font.width(label) + 3, y, "+", false, () -> change.by(1));
    }

    private int stepAt(double mx) {
        int i = (int) Math.floor((mx - GX) / cell());
        return i >= 0 && i < 16 ? page * 16 + i : -1;
    }

    private int trackAt(double my) {
        int t = (int) Math.floor((my - 88) / drumRow());
        return t >= 0 && t < 6 ? t : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int mouse) {
        if (view == 0 && mouse == 1 && mx < GX - 22 && trackAt(my) >= 0) {
            status = engine.nextSound(trackAt(my));
            return true;
        }
        for (Button b : buttons) {
            if (mx >= b.x && mx < b.x + b.w && my >= b.y && my < b.y + sh - 2) {
                b.action.run();
                return true;
            }
        }
        if (view == 3) {
            int i = (int) Math.floor((mx - GX) / cell()), n = (int) Math.floor((my - 88) / songRow());
            if (i >= 0 && i < 16 && n >= 0 && n < Engine.PATTERNS)
                engine.arr[n][songPage * 16 + i] = !engine.arr[n][songPage * 16 + i];
            return true;
        }
        if (view == 2) {
            for (Slider sl : sliders)
                if (mx >= sl.x && mx < sl.x + sl.w && my >= sl.y && my < sl.y + sl.h) {
                    active = sl;
                    slide(mx, my);
                }
            return true;
        }
        if (view == 1) {
            pianoClick(mx, my, mouse);
            return true;
        }
        int s = stepAt(mx), t = trackAt(my);
        if (s >= 0 && t >= 0) {
            engine.vel[t][s] = engine.vel[t][s] > 0 ? 0 : 0.8f;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (view == 3) {
            songPage = clamp(songPage - (int) Math.signum(delta), 0, Engine.SONG / 16 - 1);
            return true;
        }
        if (view == 2) return false;
        if (view == 1) {
            int p = pitchAt(my), at = stepAt(mx);
            int start = p < 0 || at < 0 ? -1 : engine.noteAt(p, at);
            if (start < 0) return false;
            engine.noteVel[p][start] = (float) Math.max(0.1, Math.min(1, engine.noteVel[p][start] + delta * 0.1));
            return true;
        }
        int s = stepAt(mx), t = trackAt(my);
        if (s < 0 || t < 0 || engine.vel[t][s] == 0) return false;
        engine.vel[t][s] = (float) Math.max(0.1, Math.min(1, engine.vel[t][s] + delta * 0.1));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 32) {
            engine.play();
            return true;
        }
        if (view == 1) {
            int low = "ZSXDCVGBHNJM".indexOf(key), high = "Q2W3ER5T6Y7U".indexOf(key);
            if (low >= 0 || high >= 0) {
                engine.previewNote(low >= 0 ? low : 12 + high);
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void removed() { engine.save(); }

    @Override
    public boolean isPauseScreen() { return false; }
}
