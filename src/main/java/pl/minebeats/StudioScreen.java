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
        button(g, x, 20, "Wyczysc takt", false, () -> {
            for (float[] track : engine.vel)
                for (int i = 0; i < 16; i++) track[page * 16 + i] = 0;
        });

        x = 6;
        x = stepper(g, x, "BPM " + engine.bpm, d -> engine.bpm = clamp(engine.bpm + d * 5, 40, 300));
        x = stepper(g, x, "Swing " + engine.swing, d -> engine.swing = clamp(engine.swing + d * 10, 0, 100));
        stepper(g, x, "Vol " + engine.volume, d -> engine.volume = clamp(engine.volume + d * 10, 0, 100));
        x = stepper(g, 6, 56, "Takty " + engine.bars, d -> engine.bars = clamp(engine.bars + d, 1, 4));
        stepper(g, x + 8, 56, "Widok " + (page + 1), d -> page = clamp(page + d, 0, engine.bars - 1));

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
        int s = stepAt(mx), t = trackAt(my);
        if (s >= 0 && t >= 0) {
            engine.vel[t][s] = engine.vel[t][s] > 0 ? 0 : 0.8f;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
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
