package com.notgoode.magica;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Экран рисования: знакомая руна колдует сразу, для новой нужно выбрать силу. */
public class RuneScreen extends Screen {
    private final List<double[]> stroke = new ArrayList<>();
    private List<double[]> pending;
    private boolean createMode;

    public RuneScreen() {
        super(Text.literal("Руны"));
    }

    @Override
    protected void init() {
        if (pending != null) {
            int columns = 3;
            int w = Math.min(120, (width - 20) / columns);
            int left = width / 2 - w * columns / 2;
            Spell[] spells = Spell.values();
            for (int i = 0; i < spells.length; i++) {
                Spell spell = spells[i];
                addDrawableChild(ButtonWidget.builder(Text.literal(spell.title), b -> {
                    RuneBook.bind(spell, pending);
                    pending = null;
                    createMode = false;
                    stroke.clear();
                    clearAndInit();
                }).dimensions(left + i % columns * w, 30 + i / columns * 21, w - 2, 20).build());
            }
            addDrawableChild(ButtonWidget.builder(Text.literal("Отмена"), b -> {
                pending = null;
                stroke.clear();
                clearAndInit();
            }).dimensions(width / 2 - 60, height - 26, 120, 20).build());
        } else {
            addDrawableChild(ButtonWidget.builder(
                    Text.literal(createMode ? "Режим: новая руна" : "Режим: колдовать"), b -> {
                        createMode = !createMode;
                        clearAndInit();
                    }).dimensions(width / 2 - 125, height - 26, 120, 20).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("Стереть все руны"), b -> RuneBook.clear())
                    .dimensions(width / 2 + 5, height - 26, 120, 20).build());
        }
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0x90101020);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        String hint = pending != null ? "Что будет делать эта руна?" : "Нарисуйте руну одной линией, зажав левую кнопку";
        context.drawCenteredTextWithShadow(textRenderer, hint, width / 2, 12, 0xFFFFFF);
        if (pending != null) return;

        // список своих рун с миниатюрами
        int i = 0;
        for (Map.Entry<Spell, List<double[]>> entry : RuneBook.all().entrySet()) {
            int rows = Math.max(1, (height - 60) / 20);
            int x = 8 + i / rows * 100;
            int y = 30 + i % rows * 20;
            for (double[] p : entry.getValue()) {
                int px = x + 8 + (int) (p[0] * 15);
                int py = y + 8 + (int) (p[1] * 15);
                context.fill(px, py, px + 1, py + 1, 0xFFB080FF);
            }
            context.drawTextWithShadow(textRenderer, entry.getKey().title, x + 20, y + 4, 0xCCCCCC);
            i++;
        }

        for (int k = 1; k < stroke.size(); k++) {
            double[] a = stroke.get(k - 1);
            double[] b = stroke.get(k);
            int steps = (int) Math.max(1, Math.hypot(b[0] - a[0], b[1] - a[1]));
            for (int s = 0; s <= steps; s++) {
                int px = (int) (a[0] + (b[0] - a[0]) * s / steps);
                int py = (int) (a[1] + (b[1] - a[1]) * s / steps);
                context.fill(px - 1, py - 1, px + 2, py + 2, 0xFF80E0FF);
            }
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (pending != null || button != 0) return false;
        stroke.clear();
        stroke.add(new double[]{x, y});
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (pending != null || button != 0 || stroke.isEmpty()) return false;
        stroke.add(new double[]{x, y});
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (pending != null || button != 0 || stroke.size() < 2) return super.mouseReleased(x, y, button);
        List<double[]> rune = RuneMatcher.normalize(stroke);
        if (rune == null) {
            stroke.clear();
            return true;
        }
        Spell spell = createMode ? null : RuneBook.match(rune);
        if (spell != null) {
            ClientPlayNetworking.send(new CastPayload(spell.word, false));
            close();
        } else {
            pending = rune;
            clearAndInit();
        }
        return true;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
