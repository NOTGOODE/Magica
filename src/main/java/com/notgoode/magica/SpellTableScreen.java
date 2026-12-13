package com.notgoode.magica;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class SpellTableScreen extends Screen {
    private final BlockPos pos;
    private final VoiceRecognizer voice;
    private final List<Spell> selected = new ArrayList<>();
    private String word = "";
    private String status = "";
    private boolean showMine;
    private ButtonWidget create;

    public SpellTableScreen(BlockPos pos, VoiceRecognizer voice) {
        super(Text.literal("Стол заклинаний"));
        this.pos = pos;
        this.voice = voice;
    }

    /** Вызывается, когда сервер прислал новый список. */
    public void refresh() {
        clearAndInit();
    }

    @Override
    protected void init() {
        create = null;
        int columns = 5;
        int w = Math.min(90, (width - 10) / columns);
        int left = width / 2 - w * columns / 2;

        if (showMine) {
            int i = 0;
            for (Map.Entry<String, List<Spell>> entry : MagicaClient.customSpells.entrySet()) {
                String name = entry.getKey();
                String label = "✖ " + name + " — " + entry.getValue().stream().map(s -> s.title)
                        .collect(Collectors.joining(" + "));
                addDrawableChild(ButtonWidget.builder(Text.literal(label),
                        b -> ClientPlayNetworking.send(new TablePayload(pos, name, "")))
                        .dimensions(width / 2 - 140, 28 + i++ * 18, 280, 17).build());
            }
        } else {
            Spell[] spells = Spell.values();
            for (int i = 0; i < spells.length; i++) {
                Spell spell = spells[i];
                String mark = selected.contains(spell) ? "§a" + (selected.indexOf(spell) + 1) + ". " : "";
                addDrawableChild(ButtonWidget.builder(Text.literal(mark + spell.title), b -> {
                    if (!selected.remove(spell) && selected.size() < 2) selected.add(spell);
                    clearAndInit();
                }).dimensions(left + i % columns * w, 22 + i / columns * 17, w - 1, 16).build());
            }
            int y = 26 + (spells.length + columns - 1) / columns * 17;

            TextFieldWidget field = new TextFieldWidget(textRenderer, width / 2 - 120, y, 150, 18, Text.literal("Слово"));
            field.setMaxLength(32);
            field.setText(word);
            field.setPlaceholder(Text.literal("Ваше слово"));
            field.setChangedListener(text -> {
                word = text;
                updateCreate();
            });
            addDrawableChild(field);
            addDrawableChild(ButtonWidget.builder(Text.literal("Сказать"), b -> {
                status = "Говорите слово...";
                voice.dictate(heard -> client.execute(() -> {
                    word = heard;
                    status = heard.isEmpty() ? "Ничего не услышано" : "Услышано: " + heard;
                    if (client.currentScreen == this) clearAndInit();
                }));
            }).dimensions(width / 2 + 34, y - 1, 86, 20).build());

            create = addDrawableChild(ButtonWidget.builder(Text.literal("Подтвердить"), b -> {
                ClientPlayNetworking.send(new TablePayload(pos, word,
                        selected.stream().map(Enum::name).collect(Collectors.joining(","))));
                status = "";
            }).dimensions(width / 2 - 60, y + 34, 120, 20).build());
            updateCreate();
        }

        addDrawableChild(ButtonWidget.builder(Text.literal(showMine ? "Назад" : "Мои заклинания"), b -> {
            showMine = !showMine;
            clearAndInit();
        }).dimensions(width / 2 - 60, height - 22, 120, 20).build());
    }

    private void updateCreate() {
        if (create != null) create.active = !selected.isEmpty() && CustomSpells.isValidWord(word);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer,
                showMine ? "Нажмите на заклинание, чтобы удалить" : "Выберите 1 или 2 действия", width / 2, 9, 0xFFFFFF);
        if (showMine) return;
        int y = 26 + (Spell.values().length + 4) / 5 * 17;
        int have = client.player == null ? 0 : client.player.getInventory().count(Magica.MAGIC_COIN);
        String info = "Цена: " + CustomSpells.price(selected) + " монет, у вас: " + have;
        if (!word.isEmpty() && !CustomSpells.isValidWord(word)) info = "Слово: по-русски, до 3 слов, не занятое модом";
        context.drawCenteredTextWithShadow(textRenderer, info, width / 2, y + 22, 0xFFD050);
        context.drawCenteredTextWithShadow(textRenderer, status, width / 2, y + 58, 0xCCCCCC);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
