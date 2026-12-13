package com.notgoode.magica;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Настройки и проверка микрофона. */
public class SettingsScreen extends Screen {
    private final Screen parent;
    private final VoiceRecognizer voice;
    private final Settings settings = Settings.INSTANCE;

    public SettingsScreen(Screen parent, VoiceRecognizer voice) {
        super(Text.literal("Настройки Magica"));
        this.parent = parent;
        this.voice = voice;
    }

    @Override
    protected void init() {
        int w = Math.min(300, width - 20);
        int left = width / 2 - w / 2;

        button(left, 30, w, "Микрофон: " + (settings.microphone.isEmpty() ? "по умолчанию" : settings.microphone), () -> {
            List<String> names = new ArrayList<>();
            names.add("");
            names.addAll(VoiceRecognizer.microphones());
            settings.microphone = names.get((names.indexOf(settings.microphone) + 1) % names.size());
            voice.startMonitor();
        });
        button(left, 54, w, "Усиление микрофона: x" + settings.gain,
                () -> settings.gain = settings.gain >= 8 ? 1 : settings.gain * 2);
        button(left, 78, w, "Крик считается от: " + settings.shoutLevel + "%",
                () -> settings.shoutLevel = settings.shoutLevel >= 85 ? 25 : settings.shoutLevel + 10);
        button(left, 102, w, "Показывать услышанное: " + (settings.showHeard ? "да" : "нет"),
                () -> settings.showHeard = !settings.showHeard);
        addDrawableChild(ButtonWidget.builder(Text.literal("Проверить слово (нажмите и скажите)"),
                b -> voice.requestTest()).dimensions(left, 126, w, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), b -> close())
                .dimensions(width / 2 - 60, height - 26, 120, 20).build());

        voice.startMonitor();
    }

    private void button(int x, int y, int w, String label, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> {
            action.run();
            settings.save();
            clearAndInit();
        }).dimensions(x, y, w, 20).build());
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xC0101020);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 12, 0xFFFFFF);

        int w = Math.min(300, width - 20);
        int left = width / 2 - w / 2;
        int level = voice.level();
        context.fill(left, 152, left + w, 162, 0xFF303040);
        context.fill(left, 152, left + w * level / 100, 162,
                level >= settings.shoutLevel ? 0xFFFFA030 : 0xFF50E070);
        int mark = left + w * settings.shoutLevel / 100;
        context.fill(mark, 150, mark + 1, 164, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, "Уровень микрофона: " + level + "%", width / 2, 167, 0xCCCCCC);
        context.drawCenteredTextWithShadow(textRenderer, voice.status(), width / 2, 181, 0xFFFF80);
    }

    @Override
    public void removed() {
        voice.stopMonitor();
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }
}
