package pl.minebeats;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class StudioScreen extends Screen {
    private static final int[] COLORS = {0xFFFF5C7A, 0xFFFF9F43, 0xFFFFD93D, 0xFF4ADE80, 0xFF22D3EE, 0xFFA78BFA, 0xFF2DD4BF, 0xFFF472B6};
    private static final int BG = 0xFF1E272D, PANEL = 0xFF2B363D, RAISED = 0xFF46545C, HOVER = 0xFF5C6D77,
            TEXT = 0xFFF1F5F9, MUTED = 0xFF8B95A9, ACCENT = 0xFFFF9D2E;
    private static final int GX = 96, TOP = 100;

    private record Button(int x, int y, int w, int h, Runnable action) { }
    private record Slider(int x, int y, int w, int h, float[] values, int index) { }

    private final Engine engine;
    private final List<Button> buttons = new ArrayList<>();
    private final List<Slider> sliders = new ArrayList<>();
    private Slider active;
    private int view, page, songPage, style, mouseX, mouseY;
    private int dragPitch = -1, dragStart, dragOffset;
    private boolean resizing, help, rec;
    private int lane;
    private int paint = -1;
    private String status = "Witaj w MineBeats";

    StudioScreen(Engine engine) {
        super(Component.literal("MineBeats"));
        this.engine = engine;
    }

    private static int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }

    private int gridW() { return width - GX - 10; }
    private int gridH() { return height - 20 - TOP; }
    private int colX(int i) { return GX + i * gridW() / 16; }
    private int rowY(int i, int rows) { return TOP + i * gridH() / rows; }

    private int colAt(double mx) {
        if (mx < GX || mx >= GX + gridW()) return -1;
        for (int i = 15; i >= 0; i--) if (mx >= colX(i)) return i;
        return -1;
    }

    private int rowAt(double my, int rows) {
        if (my < TOP || my >= TOP + gridH()) return -1;
        for (int i = rows - 1; i >= 0; i--) if (my >= rowY(i, rows)) return i;
        return -1;
    }

    private static void box(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + h, color);
        g.fill(x, y + 1, x + w, y + h - 1, color);
    }

    private void text(GuiGraphics g, String s, int x, int y, int color) { g.drawString(font, s, x, y, color, false); }

    private boolean over(int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    /** Rysuje przycisk i zwraca x dla nastepnego. color = 0 oznacza wylaczony. */
    private int button(GuiGraphics g, int x, int y, String label, int color, Runnable action) {
        int w = Math.max(13, font.width(label) + 8);
        box(g, x, y, w, 16, color != 0 ? color : over(x, y, w, 16) ? HOVER : RAISED);
        text(g, label, x + (w - font.width(label)) / 2, y + 4, color != 0 ? BG : TEXT);
        buttons.add(new Button(x, y, w, 16, action));
        return x + w + 2;
    }

    private interface Change { void by(int direction); }

    private int stepper(GuiGraphics g, int x, int y, String label, Change change) {
        x = button(g, x, y, "-", 0, () -> change.by(-1));
        text(g, label, x + 1, y + 4, TEXT);
        return button(g, x + font.width(label) + 4, y, "+", 0, () -> change.by(1)) + 4;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        buttons.clear();
        sliders.clear();
        mouseX = mx;
        mouseY = my;
        follow();
        g.fill(0, 0, width, height, BG);
        drawHeader(g);
        box(g, 4, 80, width - 8, height - 96, PANEL);
        String hint;
        if (view == 0) {
            drawDrums(g);
            hint = "PPM na nazwie: brzmienie | scroll: siła";
        } else if (view == 1) {
            drawPiano(g);
            hint = "PPM: usuń | Shift: długość | Z-M, Q-U: graj";
        } else if (view == 2) {
            drawMixer(g);
            hint = "Przeciągaj suwaki";
        } else if (view == 3) {
            drawSong(g);
            hint = "Klik: 1 takt | scroll: dalej";
        } else {
            drawAuto(g);
            hint = "Ciągnij słupki | działa w trybie SONG";
        }
        if (width >= 480) drawScope(g, width - 134, 5);
        button(g, width - 20, 5, "?", help ? ACCENT : 0, () -> help = !help);
        if (help) drawHelp(g);
        text(g, status, 6, height - 12, ACCENT);
        if (font.width(status) + font.width(hint) + 24 < width)
            text(g, hint, width - 6 - font.width(hint), height - 12, MUTED);
    }

    private void drawScope(GuiGraphics g, int x, int y) {
        box(g, x, y, 108, 16, 0xFF0C1114);
        for (int i = 0; i < 104; i++) {
            int h = Math.round(7 * Math.max(-1, Math.min(1, engine.scope[i])));
            g.fill(x + 2 + i, y + 8 - Math.max(0, h), x + 3 + i, y + 9 - Math.min(0, h), 0xFF7CFFB2);
        }
    }

    private void drawHelp(GuiGraphics g) {
        String[] lines = {"SKRÓTY", "Spacja - play / pauza", "Ctrl+Z - cofnij", "Ctrl+C / Ctrl+V - kopiuj pattern",
                "LPM + ciągnij - maluj kroki", "PPM + ciągnij - kasuj", "PPM na nazwie - inne brzmienie",
                "Scroll - siła uderzenia", "Kliknij, aby zamknąć"};
        box(g, width / 2 - 100, height / 2 - 62, 200, 124, 0xF0101619);
        for (int i = 0; i < lines.length; i++)
            text(g, lines[i], width / 2 - 90, height / 2 - 54 + i * 12, i == 0 ? ACCENT : TEXT);
    }

    private void follow() {
        if (!engine.playing || engine.current < 0) return;
        int local = engine.localStep();
        if (local >= 0) page = local / 16;
        if (engine.songMode) songPage = engine.current / 256;
    }

    private void drawHeader(GuiGraphics g) {
        g.fillGradient(0, 0, width, 78, 0xFF4A5860, PANEL);
        // logo: blok z equalizerem
        box(g, 6, 5, 16, 16, 0xFF5B8C3E);
        for (int i = 0; i < 4; i++) {
            int h = 3 + Math.round(9 * Math.min(1, engine.meter[i == 3 ? Engine.DRUMS : i]));
            g.fill(8 + i * 3, 19 - h, 10 + i * 3, 19, TEXT);
        }
        text(g, "MINEBEATS", 26, 9, ACCENT);
        String[] tabs = {"Bębny", "Piano", "Mikser", "Utwór", "Auto"};
        int x = 86;
        for (int i = 0; i < 5; i++) {
            int tab = i;
            x = button(g, x, 5, tabs[i], view == i ? ACCENT : 0, () -> view = tab);
        }
        x = button(g, x + 4, 5, engine.songMode ? "SONG" : "PAT", engine.songMode ? COLORS[7] : 0, () -> {
            engine.stop();
            engine.songMode = !engine.songMode;
        });
        stepper(g, x + 2, 5, "P" + engine.slot, d -> {
            engine.switchSlot(clamp(engine.slot + d, 1, 8));
            status = "Otwarty projekt " + engine.slot;
        });

        x = button(g, 6, 27, engine.playing ? "Pauza" : "Play", engine.playing ? 0xFF4ADE80 : 0, engine::play);
        x = button(g, x, 27, "Stop", 0, engine::stop);
        x = button(g, x, 27, "Klik", engine.metro ? COLORS[2] : 0, () -> engine.metro = !engine.metro);
        int step = Math.max(0, engine.current);
        box(g, x + 2, 27, 48, 16, 0xFF06110F);
        text(g, (step / 16 + 1) + ":" + (step % 16 / 4 + 1) + ":" + (step % 4 + 1), x + 8, 31, ACCENT);
        x = stepper(g, x + 54, 27, engine.bpm + " BPM", d -> engine.bpm = clamp(engine.bpm + d * 2, 40, 300));
        x = stepper(g, x, 27, "Sw " + engine.swing, d -> engine.swing = clamp(engine.swing + d * 10, 0, 100));
        x = stepper(g, x, 27, "Vol " + engine.volume, d -> engine.volume = clamp(engine.volume + d * 10, 0, 100));
        x = button(g, x, 27, "REC", rec ? COLORS[0] : 0, () -> rec = !rec);
        x = button(g, x, 27, "WAV", 0, () -> status = engine.export());
        button(g, x, 27, "MIDI", 0, () -> status = engine.exportMidi());

        page = Math.min(page, engine.bars - 1);
        x = 6;
        for (int i = 0; i < Engine.PATTERNS; i++) {
            int n = i;
            x = button(g, x, 58, String.valueOf((char) ('A' + i)), engine.pat == i ? COLORS[i] : 0, () -> engine.select(n));
        }
        x = stepper(g, x + 4, 58, "Takty " + engine.bars, d -> engine.bars = clamp(engine.bars + d, 1, 4));
        for (int i = 0; i < engine.bars; i++) {
            int n = i;
            x = button(g, x, 58, String.valueOf(i + 1), page == i ? TEXT : 0, () -> page = n);
        }
        if (view == 0) {
            x = button(g, x + 4, 58, Engine.STYLES[style], 0, () -> style = (style + 1) % Engine.STYLES.length);
            x = button(g, x, 58, "Wczytaj", 0, () -> {
                engine.remember();
                engine.preset(style);
                status = "Wczytano styl " + Engine.STYLES[style];
            });
        }
        if (view == 1)
            x = button(g, x + 4, 58, Engine.INSTRUMENTS[engine.instrument], COLORS[6],
                    () -> engine.instrument = (engine.instrument + 1) % Engine.INSTRUMENTS.length);
        if (view == 2)
            button(g, x + 4, 58, "Kompresor", engine.comp ? ACCENT : 0, () -> engine.comp = !engine.comp);
        if (view == 1)
            x = button(g, x + 2, 58, "Demo", 0, () -> {
                engine.remember();
                engine.demo();
            });
        if (view < 2) button(g, x + 2, 58, "Czyść", 0, this::clearBar);
    }

    private void clearBar() {
        engine.remember();
        for (int i = page * 16; i < page * 16 + 16; i++) {
            if (view == 0) for (float[] track : engine.vel) track[i] = 0;
            else for (int[] row : engine.len) row[i] = 0;
        }
    }

    private void ruler(GuiGraphics g, int first, int every, String prefix) {
        for (int i = 0; i < 16; i += every)
            text(g, prefix + (first + i / (prefix.isEmpty() ? 1 : every) + 1), colX(i) + 2, 87, MUTED);
    }

    private void playhead(GuiGraphics g, int col) {
        if (col < 0 || col > 15) return;
        g.fill(colX(col), TOP, colX(col + 1) - 1, TOP + gridH(), 0x30FFFFFF);
        g.fill(colX(col), TOP - 3, colX(col + 1) - 1, TOP - 1, TEXT);
        g.fill(colX(col), TOP, colX(col) + 2, TOP + gridH(), TEXT);
    }

    private int playCol() {
        int local = engine.localStep();
        return local >= page * 16 && local < page * 16 + 16 ? local - page * 16 : -1;
    }

    private void drawDrums(GuiGraphics g) {
        ruler(g, 0, 4, "Beat ");
        for (int t = 0; t < Engine.DRUMS; t++) {
            int track = t, y = rowY(t, Engine.DRUMS), h = rowY(t + 1, Engine.DRUMS) - y - 2;
            box(g, 7, y, GX - 11, h, over(7, y, GX - 33, h) ? HOVER : RAISED);
            g.fill(7, y + 1, 10, y + h - 1, COLORS[t % COLORS.length]);
            text(g, Engine.NAMES[t], 14, y + (h >= 24 ? h / 2 - 9 : h / 2 - 4), TEXT);
            if (h >= 24) {
                String sound = engine.soundName[t];
                sound = sound.length() == 1 ? "wariant " + (Integer.parseInt(sound) + 1) : sound;
                text(g, font.plainSubstrByWidth(sound, GX - 36), 14, y + h / 2 + 2, MUTED);
            }
            button(g, GX - 19, y + h / 2 - 8, "M", engine.mute[t] ? COLORS[0] : 0, () -> engine.mute[track] = !engine.mute[track]);
            buttons.add(new Button(7, y, GX - 29, h, () -> engine.preview(track)));
            for (int i = 0; i < 16; i++) {
                int x = colX(i), w = colX(i + 1) - x - 2;
                float v = engine.vel[t][page * 16 + i];
                box(g, x, y, w, h, over(x, y, w, h) ? HOVER : i / 4 % 2 == 0 ? 0xFF55656E : 0xFF6B4A50);
                if (v > 0) {
                    int top = y + h - Math.max(4, Math.round(h * v));
                    g.fillGradient(x + 1, top, x + w - 1, y + h - 1, COLORS[t % COLORS.length], COLORS[t % COLORS.length] & 0x99FFFFFF);
                    g.fill(x + 1, top, x + w - 1, top + 2, 0xCCFFFFFF);
                }
            }
        }
        playhead(g, playCol());
    }

    private void drawPiano(GuiGraphics g) {
        ruler(g, 0, 4, "Beat ");
        int rows = Engine.PITCHES;
        for (int p = 0; p < rows; p++) {
            int y = rowY(rows - 1 - p, rows), h = rowY(rows - p, rows) - y - 1, key = p % 12;
            boolean black = key == 1 || key == 3 || key == 6 || key == 8 || key == 10;
            g.fill(40, y, GX - 3, y + h, black ? 0xFF1B1E27 : 0xFFDDE3EC);
            if (key == 0) text(g, "C" + (3 + p / 12), 16, y + h / 2 - 4, MUTED);
            for (int i = 0; i < 16; i++) {
                int x = colX(i);
                g.fill(x, y, colX(i + 1) - 1, y + h, black ? 0xFF1B1F2A : i % 4 == 0 ? 0xFF2E3445 : 0xFF232836);
            }
            for (int i = 0; i < 16; i++) {
                int at = page * 16 + i, start = engine.noteAt(p, at);
                if (start < 0) continue;
                boolean head = start == at || i == 0;
                int x = colX(i) - (head ? 0 : 1), alpha = (int) (100 + 155 * engine.noteVel[p][start]) << 24;
                g.fill(x, y, colX(i + 1) - 1, y + h, alpha | (COLORS[6] & 0xFFFFFF));
                g.fill(x, y, colX(i + 1) - 1, y + 1, 0x88FFFFFF);
                if (head) g.fill(x, y, x + 2, y + h, TEXT);
            }
        }
        playhead(g, playCol());
    }

    private void slider(GuiGraphics g, int x, int y, int w, int h, float[] values, int index, int color) {
        boolean vertical = h > w;
        box(g, x, y, w, h, 0xFF0A0C11);
        if (vertical) {
            int top = y + h - Math.round(h * values[index]);
            g.fill(x + w / 2 - 1, top, x + w / 2 + 1, y + h, color);
            box(g, x, clamp(top - 3, y, y + h - 6), w, 6, TEXT);
        } else {
            g.fill(x, y + 1, x + Math.round(w * values[index]), y + h - 1, color);
        }
        sliders.add(new Slider(x, y, w, h, values, index));
    }

    private void drawMixer(GuiGraphics g) {
        int w = (width - 14) / Engine.CH, bottom = height - 20;
        int step = Math.max(9, Math.min(16, (height - 190) / 8));
        int params = bottom - 8 * step - 2, faderH = Math.max(12, params - 125);
        for (int c = 0; c < Engine.CH; c++) {
            int x = 8 + c * w, channel = c, color = COLORS[c % COLORS.length];
            box(g, x, 84, w - 3, bottom - 84, RAISED);
            g.fill(x + 1, 84, x + w - 4, 87, color);
            text(g, font.plainSubstrByWidth(c < Engine.DRUMS ? Engine.NAMES[c] : "Melodia", w - 8), x + 4, 91, TEXT);
            int next = button(g, x + 4, 101, "M", engine.mute[c] ? COLORS[0] : 0, () -> engine.mute[channel] = !engine.mute[channel]);
            button(g, next, 101, "S", engine.solo[c] ? COLORS[2] : 0, () -> engine.solo[channel] = !engine.solo[channel]);
            int fx = x + w / 2 - 12;
            slider(g, fx, 121, 12, faderH, engine.mix[c], 0, color);
            box(g, fx + 17, 121, 6, faderH, 0xFF0A0C11);
            int level = Math.round(faderH * Math.min(1, engine.meter[c]));
            g.fill(fx + 18, 121 + faderH - level, fx + 22, 121 + faderH, level > faderH * 0.85 ? COLORS[0] : 0xFF4ADE80);
            for (int i = 1; i < 9; i++) {
                int y = params + (i - 1) * step;
                slider(g, x + 3, y, w - 9, step - 2, engine.mix[c], i, color & 0x77FFFFFF);
                text(g, Engine.PARAMS[i], x + 6, y + (step - 10) / 2, TEXT);
            }
        }
    }

    private void drawSong(GuiGraphics g) {
        ruler(g, songPage * 16, 4, "");
        for (int n = 0; n < Engine.PATTERNS; n++) {
            int row = n, y = rowY(n, 8), h = rowY(n + 1, 8) - y - 2;
            button(g, 8, y + h / 2 - 8, "Pattern " + (char) ('A' + n), engine.pat == n ? COLORS[n] : 0, () -> engine.select(row));
            for (int i = 0; i < 16; i++) {
                int x = colX(i), w = colX(i + 1) - x - 2;
                boolean on = engine.arr[n][songPage * 16 + i];
                box(g, x, y, w, h, on ? COLORS[n] : over(x, y, w, h) ? HOVER : i % 4 == 0 ? RAISED : 0xFF1F2330);
                if (on && w > 8) text(g, String.valueOf((char) ('A' + n)), x + w / 2 - 3, y + h / 2 - 4, BG);
            }
        }
        if (engine.songMode && engine.current >= 0) playhead(g, engine.current / 16 - songPage * 16);
    }

    private void drawAuto(GuiGraphics g) {
        ruler(g, songPage * 16, 4, "");
        for (int l = 0; l < 5; l++) {
            int n = l;
            button(g, 8, TOP + l * 20, Engine.LANES[l], lane == l ? ACCENT : 0, () -> lane = n);
        }
        for (int i = 0; i < 16; i++) {
            int x = colX(i), w = colX(i + 1) - x - 2;
            box(g, x, TOP, w, gridH(), i % 4 == 0 ? RAISED : 0xFF1F2330);
            int h = Math.round(gridH() * engine.auto[lane][songPage * 16 + i]);
            g.fill(x + 1, TOP + gridH() - h, x + w - 1, TOP + gridH(), 0x88FF9D2E);
            g.fill(x + 1, TOP + gridH() - h, x + w - 1, TOP + gridH() - h + 2, TEXT);
        }
    }

    private void paintAuto(double mx, double my) {
        int col = colAt(mx);
        if (col >= 0 && my >= TOP - 4)
            engine.auto[lane][songPage * 16 + col] = (float) Math.max(0, Math.min(1, (TOP + gridH() - my) / gridH()));
    }

    private void slide(double mx, double my) {
        Slider s = active;
        double v = s.h > s.w ? (s.y + s.h - my) / s.h : (mx - s.x) / s.w;
        s.values[s.index] = (float) Math.max(0, Math.min(1, v));
    }

    private int pitchAt(double my) {
        int row = rowAt(my, Engine.PITCHES);
        return row < 0 ? -1 : Engine.PITCHES - 1 - row;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int mouse) {
        if (help) {
            help = false;
            return true;
        }
        int col = colAt(mx), track = rowAt(my, Engine.DRUMS);
        if (view == 0 && mouse == 1 && mx < GX - 22 && track >= 0) {
            status = engine.nextSound(track);
            return true;
        }
        for (Button b : buttons) {
            if (mx >= b.x && mx < b.x + b.w && my >= b.y && my < b.y + b.h) {
                b.action.run();
                return true;
            }
        }
        for (Slider s : sliders) {
            if (mx >= s.x && mx < s.x + s.w && my >= s.y && my < s.y + s.h) {
                active = s;
                slide(mx, my);
                return true;
            }
        }
        if (view == 0 && col >= 0 && track >= 0) {
            engine.remember();
            paint = mouse == 1 || engine.vel[track][page * 16 + col] > 0 ? 0 : 1;
            paintStep(track, page * 16 + col);
        }
        if (view == 1 && col >= 0 && pitchAt(my) >= 0) engine.remember();
        if (view == 4) paintAuto(mx, my);
        if (view == 1) pianoClick(mx, my, mouse);
        int n = rowAt(my, 8);
        if (view == 3 && col >= 0 && n >= 0) {
            engine.remember();
            engine.arr[n][songPage * 16 + col] = !engine.arr[n][songPage * 16 + col];
        }
        return true;
    }

    private void paintStep(int track, int at) {
        if (paint == 0) engine.vel[track][at] = 0;
        else if (engine.vel[track][at] == 0) engine.vel[track][at] = 0.8f;
    }

    private void pianoClick(double mx, double my, int mouse) {
        int p = pitchAt(my), col = colAt(mx);
        if (p < 0) return;
        if (mx >= 40 && mx < GX - 3) engine.previewNote(p);
        if (col < 0) return;
        int s = page * 16 + col, start = engine.noteAt(p, s);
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
        if (view == 4) {
            paintAuto(mx, my);
            return true;
        }
        int col = colAt(mx), p = pitchAt(my), track = rowAt(my, Engine.DRUMS);
        if (view == 0 && paint >= 0) {
            if (col >= 0 && track >= 0) paintStep(track, page * 16 + col);
            return true;
        }
        if (view != 1 || dragPitch < 0 || col < 0) return false;
        int s = page * 16 + col;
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
        paint = -1;
        active = null;
        return super.mouseReleased(mx, my, mouse);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        int col = colAt(mx);
        if (view >= 3) songPage = clamp(songPage - (int) Math.signum(delta), 0, Engine.SONG / 16 - 1);
        if (col < 0 || view > 1) return true;
        int at = page * 16 + col, track = rowAt(my, Engine.DRUMS), p = pitchAt(my);
        float change = (float) delta * 0.1f;
        if (view == 0 && track >= 0 && engine.vel[track][at] > 0)
            engine.vel[track][at] = Math.max(0.1f, Math.min(1, engine.vel[track][at] + change));
        int start = view == 1 && p >= 0 ? engine.noteAt(p, at) : -1;
        if (start >= 0) engine.noteVel[p][start] = Math.max(0.1f, Math.min(1, engine.noteVel[p][start] + change));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 32) {
            engine.play();
            return true;
        }
        if (hasControlDown()) {
            if (key == 90) status = engine.undo();
            if (key == 67) status = engine.copyPattern();
            if (key == 86) status = engine.pastePattern();
            if (key == 90 || key == 67 || key == 86) return true;
        }
        if (view == 1) {
            int low = "ZSXDCVGBHNJM".indexOf(key), high = "Q2W3ER5T6Y7U".indexOf(key);
            if (low >= 0 || high >= 0) {
                int p = low >= 0 ? low : 12 + high, at = engine.localStep();
                engine.previewNote(p);
                if (rec && engine.playing && at >= 0 && engine.noteAt(p, at) < 0) {
                    engine.remember();
                    engine.noteVel[p][at] = 0.8f;
                    engine.setLength(p, at, 1);
                }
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
