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

public class SpellTableScreen extends Screen {
    private final BlockPos pos;
    private final VoiceRecognizer voice;
    private final List<Spell> selected = new ArrayList<>();
    private String word = "";
    private String status = "";
    private boolean showMine;
    private ButtonWidget create;
    private Element element;
    private int page;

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
        int columns = 6;
        int w = Math.min(90, (width - 10) / columns);
        int left = width / 2 - w * columns / 2;

        if (showMine) {
            List<Map.Entry<String, CustomSpells.Custom>> mine = new ArrayList<>(MagicaClient.customSpells.entrySet());
            int perPage = Math.max(1, (height - 80) / 18);
            int pages = Math.max(1, (mine.size() + perPage - 1) / perPage);
            page = Math.floorMod(page, pages);
            for (int i = page * perPage; i < Math.min(mine.size(), (page + 1) * perPage); i++) {
                String name = mine.get(i).getKey();
                String label = "✖ " + name + " — " + mine.get(i).getValue().title();
                addDrawableChild(ButtonWidget.builder(Text.literal(label),
                        b -> ClientPlayNetworking.send(new TablePayload(pos, name, "")))
                        .dimensions(width / 2 - 150, 24 + (i - page * perPage) * 18, 300, 17).build());
            }
            if (pages > 1) {
                addDrawableChild(ButtonWidget.builder(Text.literal("Страница " + (page + 1) + "/" + pages), b -> {
                    page++;
                    clearAndInit();
                }).dimensions(width / 2 - 60, height - 44, 120, 20).build());
            }
        } else {
            Spell[] spells = Spell.values();
            for (int i = 0; i < spells.length; i++) {
                Spell spell = spells[i];
                long times = selected.stream().filter(s -> s == spell).count();
                String mark = times > 0 ? "§a" + times + "× " : "";
                addDrawableChild(ButtonWidget.builder(Text.literal(mark + spell.title), b -> {
                    if (selected.size() < maxActions()) selected.add(spell);
                    clearAndInit();
                }).dimensions(left + i % columns * w, 19 + i / columns * 15, w - 1, 14).build());
            }
            int y = 21 + (spells.length + columns - 1) / columns * 15;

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
                ClientPlayNetworking.send(new TablePayload(pos, word, custom().encode()));
                status = "";
            }).dimensions(width / 2 - 60, y + 34, 120, 20).build());
            updateCreate();

            addDrawableChild(ButtonWidget.builder(Text.literal("Убрать последнее"), b -> {
                if (!selected.isEmpty()) selected.remove(selected.size() - 1);
                clearAndInit();
            }).dimensions(width / 2 + 65, y + 34, 105, 20).build());
            if (client.world.getBlockState(pos).isOf(Magica.ELEMENT_TABLE)) {
                addDrawableChild(ButtonWidget.builder(
                        Text.literal("Стихия: " + (element == null ? "нет" : element.title)), b -> {
                            int next = element == null ? 0 : element.ordinal() + 1;
                            element = next < Element.values().length ? Element.values()[next] : null;
                            clearAndInit();
                        }).dimensions(width / 2 - 170, y + 34, 105, 20).build());
            }
        }

        addDrawableChild(ButtonWidget.builder(Text.literal(showMine ? "Назад" : "Мои заклинания"), b -> {
            showMine = !showMine;
            clearAndInit();
        }).dimensions(width / 2 - 60, height - 22, 120, 20).build());
    }

    private String summary() {
        if (selected.isEmpty()) return "ничего (одно действие можно брать несколько раз)";
        StringBuilder text = new StringBuilder();
        for (Spell spell : selected.stream().distinct().toList()) {
            long times = selected.stream().filter(s -> s == spell).count();
            if (text.length() > 0) text.append(", ");
            text.append(spell.title);
            if (times > 1) text.append(" ×").append(times);
        }
        return text.toString();
    }

    private int maxActions() {
        return SpellTable.maxActions(client.world.getBlockState(pos).getBlock());
    }

    private CustomSpells.Custom custom() {
        return new CustomSpells.Custom(element, List.copyOf(selected));
    }

    private void updateCreate() {
        if (create != null) create.active = !selected.isEmpty() && CustomSpells.isValidWord(word);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer,
                showMine ? "Нажмите на заклинание, чтобы удалить" : "Выберите действия (до " + maxActions() + ")", width / 2, 9, 0xFFFFFF);
        if (showMine) return;
        int y = 21 + (Spell.values().length + 5) / 6 * 15;
        int have = client.player == null ? 0 : client.player.getInventory().count(Magica.MAGIC_COIN);
        String info = "Цена: " + CustomSpells.price(custom()) + " монет, у вас: " + have;
        if (!word.isEmpty() && !CustomSpells.isValidWord(word)) info = "Слово: по-русски, до 3 слов, не занятое модом";
        context.drawCenteredTextWithShadow(textRenderer, info, width / 2, y + 22, 0xFFD050);
        context.drawCenteredTextWithShadow(textRenderer, status, width / 2, y + 72, 0xCCCCCC);
        context.drawCenteredTextWithShadow(textRenderer, "Выбрано: " + summary(), width / 2, y + 60, 0xA0E0FF);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
