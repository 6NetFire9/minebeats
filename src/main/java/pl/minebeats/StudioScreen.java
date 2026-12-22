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
    private boolean piano;
    private int dragPitch = -1, dragStart, dragOffset;
    private boolean resizing;
    private String status = "LPM: krok | scroll: velocity | spacja: play";

    private record Button(int x, int y, int w, Runnable action) { }
    private final List<Button> buttons = new ArrayList<>();

    StudioScreen(Engine engine) {
        super(Component.literal("MineBeats"));
        this.engine = engine;
    }

    private int cell() { return Math.max(10, Math.min(24, (width - 100) / 16)); }

    private int button(GuiGraphics g, int x, int y, String text, boolean on, Runnable action) {
        int w = font.width(text) + 8;
        g.fill(x, y, x + w, y + 14, on ? 0xFF12B886 : 0xFF343A46);
        g.drawString(font, text, x + 4, y + 3, 0xFFFFFFFF, false);
        buttons.add(new Button(x, y, w, action));
        return x + w + 3;
    }

    private static int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        buttons.clear();
        g.fill(0, 0, width, height, 0xFF15171E);
        g.drawString(font, "MINEBEATS", 6, 6, 0xFF20C997, false);
        page = Math.min(page, engine.bars - 1);

        int x = 6;
        x = button(g, x, 20, engine.playing ? "Pauza" : "Play", engine.playing, engine::play);
        x = button(g, x, 20, "Stop", false, engine::stop);
        x = button(g, x, 20, "Metronom", engine.metro, () -> engine.metro = !engine.metro);
        x = button(g, x, 20, "Eksport WAV", false, () -> status = engine.export());
        x = button(g, x, 20, "Wyczysc takt", false, () -> {
            if (piano) {
                for (int[] row : engine.len)
                    for (int i = 0; i < 16; i++) row[page * 16 + i] = 0;
                return;
            }
            for (float[] track : engine.vel)
                for (int i = 0; i < 16; i++) track[page * 16 + i] = 0;
        });
        button(g, x, 20, piano ? "Bebny" : "Piano Roll", true, () -> piano = !piano);

        x = 6;
        x = stepper(g, x, "BPM " + engine.bpm, d -> engine.bpm = clamp(engine.bpm + d * 5, 40, 300));
        x = stepper(g, x, "Swing " + engine.swing, d -> engine.swing = clamp(engine.swing + d * 10, 0, 100));
        stepper(g, x, "Vol " + engine.volume, d -> engine.volume = clamp(engine.volume + d * 10, 0, 100));
        x = stepper(g, 6, 56, "Takty " + engine.bars, d -> engine.bars = clamp(engine.bars + d, 1, 4));
        stepper(g, x + 8, 56, "Widok " + (page + 1), d -> page = clamp(page + d, 0, engine.bars - 1));

        if (piano) {
            drawPiano(g);
            return;
        }
        int c = cell();
        for (int t = 0; t < 6; t++) {
            int y = 76 + t * 20, track = t;
            button(g, 6, y + 2, Engine.NAMES[t], false, () -> engine.preview(track));
            button(g, 66, y + 2, "M", engine.mute[t], () -> engine.mute[track] = !engine.mute[track]);
            for (int i = 0; i < 16; i++) {
                int sx = 86 + i * c, index = page * 16 + i;
                float v = engine.vel[t][index];
                g.fill(sx, y, sx + c - 2, y + 18, i / 4 % 2 == 0 ? 0xFF3B4252 : 0xFF2C313D);
                if (v > 0) g.fill(sx, y + 18 - Math.round(18 * v), sx + c - 2, y + 18, COLORS[t]);
                if (engine.current == index) g.fill(sx, y, sx + c - 2, y + 18, 0x55FFFFFF);
            }
        }
        g.drawString(font, status, 6, 200, 0xFFADB5BD, false);
    }

    private int rowHeight() { return Math.max(6, Math.min(12, (height - 86) / Engine.PITCHES)); }

    private int pitchAt(double my) {
        int row = (int) Math.floor((my - 74) / rowHeight());
        return row >= 0 && row < Engine.PITCHES ? Engine.PITCHES - 1 - row : -1;
    }

    private void drawPiano(GuiGraphics g) {
        button(g, 200, 56, Engine.INSTRUMENTS[engine.instrument], false,
                () -> engine.instrument = (engine.instrument + 1) % Engine.INSTRUMENTS.length);
        int c = cell(), h = rowHeight();
        for (int p = 0; p < Engine.PITCHES; p++) {
            int y = 74 + (Engine.PITCHES - 1 - p) * h, key = p % 12;
            boolean black = key == 1 || key == 3 || key == 6 || key == 8 || key == 10;
            g.fill(46, y, 84, y + h - 1, black ? 0xFF222222 : 0xFFEEEEEE);
            if (key == 0) g.drawString(font, "C" + (3 + p / 12), 30, y - 1, 0xFFADB5BD, false);
            for (int i = 0; i < 16; i++) {
                int sx = 86 + i * c, index = page * 16 + i;
                g.fill(sx, y, sx + c - 1, y + h - 1, i % 4 == 0 ? 0xFF3B4252 : black ? 0xFF22262F : 0xFF2C313D);
                int start = engine.noteAt(p, index);
                if (start >= 0) {
                    int alpha = (int) (80 + 175 * engine.noteVel[p][start]) << 24;
                    g.fill(sx - (start < index && i > 0 ? 1 : 0), y, sx + c - 1, y + h - 1, alpha | 0x20C997);
                }
                if (engine.current == index) g.fill(sx, y, sx + c - 1, y + h - 1, 0x33FFFFFF);
            }
        }
        g.drawString(font, "Przeciagnij: dlugosc/ruch | Shift: dlugosc | PPM: usun | scroll: velocity",
                6, height - 9, 0xFFADB5BD, false);
    }

    private void pianoClick(double mx, double my, int mouse) {
        int p = pitchAt(my), s = stepAt(mx);
        if (p < 0) return;
        if (mx >= 46 && mx < 84) engine.previewNote(p);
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
        if (!piano || dragPitch < 0) return false;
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
        int i = (int) Math.floor((mx - 86) / cell());
        return i >= 0 && i < 16 ? page * 16 + i : -1;
    }

    private int trackAt(double my) {
        int t = (int) Math.floor((my - 76) / 20);
        return t >= 0 && t < 6 ? t : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int mouse) {
        for (Button b : buttons) {
            if (mx >= b.x && mx < b.x + b.w && my >= b.y && my < b.y + 14) {
                b.action.run();
                return true;
            }
        }
        if (piano) {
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
        if (piano) {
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
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void removed() { engine.save(); }

    @Override
    public boolean isPauseScreen() { return false; }
}
