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

/** Стол-конструктор: столпы, сборка заклинаний, улучшения. */
public class ConstructorScreen extends Screen {
    private enum Mode { MENU, PILLAR, PILLARS, COMPOSE, SPELLS, UPGRADE }

    private final BlockPos pos;
    private final VoiceRecognizer voice;
    private Mode mode = Mode.MENU;
    private final List<Spell> selected = new ArrayList<>();
    private Element element;
    private String name = "";
    private String word = "";
    private String status = "";
    private final List<String> partNames = new ArrayList<>();
    private final List<Form> partForms = new ArrayList<>();
    private ButtonWidget confirm;

    public ConstructorScreen(BlockPos pos, VoiceRecognizer voice) {
        super(Text.literal("Конструктор"));
        this.pos = pos;
        this.voice = voice;
    }

    public void refresh() {
        clearAndInit();
    }

    private Constructor.Data data() {
        return MagicaClient.constructorData;
    }

    private void send(String op, String a, String b, String c) {
        ClientPlayNetworking.send(new ConstructorPayload(pos, op, a, b, c));
    }

    private ButtonWidget button(String label, int x, int y, int w, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
                .dimensions(x, y, w, 20).build());
    }

    private void go(Mode next) {
        mode = next;
        status = "";
        clearAndInit();
    }

    private int coins() {
        return client.player == null ? 0 : client.player.getInventory().count(Magica.MAGIC_COIN);
    }

    private static String elementTitle(Element element) {
        return element == null ? "без стихии" : element.title;
    }

    @Override
    protected void init() {
        confirm = null;
        Constructor.Data data = data();
        int cx = width / 2;
        switch (mode) {
            case MENU -> {
                button("Столпы: " + data.pillars.size() + "/" + data.limit(0), cx - 100, 40, 200, () -> go(Mode.PILLAR));
                button("Собрать заклинание", cx - 100, 64, 200, () -> go(Mode.COMPOSE));
                button("Мои заклинания: " + data.spells.size(), cx - 100, 88, 200, () -> go(Mode.SPELLS));
                button("Улучшения", cx - 100, 112, 200, () -> go(Mode.UPGRADE));
                button("Закрыть", cx - 60, height - 26, 120, this::close);
                return;
            }
            case PILLAR -> initPillar(data, cx);
            case PILLARS -> {
                int i = 0;
                for (Map.Entry<String, Constructor.Pillar> entry : data.pillars.entrySet()) {
                    String pillarName = entry.getKey();
                    Constructor.Pillar pillar = entry.getValue();
                    StringBuilder text = new StringBuilder(pillarName + " (" + elementTitle(pillar.element()) + "): ");
                    for (Spell spell : pillar.actions()) text.append(spell.title).append(", ");
                    button(text.toString(), cx - 150, 28 + i * 22, 280, () -> {
                        name = pillarName;
                        element = pillar.element();
                        selected.clear();
                        selected.addAll(pillar.actions());
                        go(Mode.PILLAR);
                    });
                    button("✖", cx + 134, 28 + i * 22, 20, () -> send("delpillar", pillarName, "", ""));
                    i++;
                }
            }
            case COMPOSE -> initCompose(data, cx);
            case SPELLS -> {
                int i = 0;
                for (Map.Entry<String, List<Constructor.Part>> entry : data.spells.entrySet()) {
                    String spellWord = entry.getKey();
                    StringBuilder text = new StringBuilder(spellWord + " = ");
                    for (Constructor.Part part : entry.getValue()) {
                        text.append("[").append(part.form().title).append(": ");
                        for (Spell spell : part.actions()) text.append(spell.title).append(" ");
                        text.append("] ");
                    }
                    button(text.toString(), cx - 150, 28 + i * 22, 280, () -> { });
                    button("✖", cx + 134, 28 + i * 22, 20, () -> send("delspell", spellWord, "", ""));
                    i++;
                }
            }
            case UPGRADE -> {
                for (int track = 0; track < 3; track++) {
                    int t = track;
                    int level = data.levels[t];
                    boolean max = level >= Constructor.MAX_LEVEL[t];
                    ButtonWidget upgrade = button(Constructor.TRACK[t] + ": " + data.limit(t) + (max ? " (максимум)"
                            : " → " + (data.limit(t) + 1) + " за " + Constructor.upgradeCost(t, level) + " монет"),
                            cx - 150, 40 + t * 26, 300, () -> send("upgrade", String.valueOf(t), "", ""));
                    upgrade.active = !max;
                }
            }
        }
        button("Назад", cx - 60, height - 26, 120, () -> go(Mode.MENU));
    }

    private void initPillar(Constructor.Data data, int cx) {
        Spell[] spells = Spell.values();
        int columns = 6;
        int w = Math.min(80, (width - 10) / columns);
        int left = cx - w * columns / 2;
        for (int i = 0; i < spells.length; i++) {
            Spell spell = spells[i];
            long times = selected.stream().filter(s -> s == spell).count();
            addDrawableChild(ButtonWidget.builder(Text.literal((times > 0 ? "§a" + times + "× " : "") + spell.title), b -> {
                if (selected.size() < data().limit(2)) selected.add(spell);
                clearAndInit();
            }).dimensions(left + i % columns * w, 19 + i / columns * 15, w - 1, 14).build());
        }
        int y = 21 + (spells.length + columns - 1) / columns * 15;
        TextFieldWidget field = new TextFieldWidget(textRenderer, cx - 120, y, 150, 18, Text.literal("Имя"));
        field.setMaxLength(16);
        field.setText(name);
        field.setPlaceholder(Text.literal("Имя столпа"));
        field.setChangedListener(text -> {
            name = Constructor.cleanName(text);
            updateConfirm();
        });
        addDrawableChild(field);
        button("Мои столпы", cx + 34, y - 1, 86, () -> go(Mode.PILLARS));
        button("Стихия: " + (element == null ? "нет" : element.title), cx - 170, y + 24, 105, () -> {
            int next = element == null ? 0 : element.ordinal() + 1;
            element = next < Element.values().length ? Element.values()[next] : null;
            clearAndInit();
        });
        confirm = button("Сохранить столп", cx - 60, y + 24, 120, () -> send("pillar", name,
                element == null ? "-" : element.name(), Constructor.join(selected)));
        button("Убрать последнее", cx + 65, y + 24, 105, () -> {
            if (!selected.isEmpty()) selected.remove(selected.size() - 1);
            clearAndInit();
        });
        updateConfirm();
    }

    private void initCompose(Constructor.Data data, int cx) {
        int i = 0;
        for (String pillarName : data.pillars.keySet()) {
            button(pillarName, cx - 215, 30 + i++ * 22, 130, () -> {
                if (partNames.size() < data().limit(1)) {
                    partNames.add(pillarName);
                    partForms.add(Form.FRONT);
                }
                clearAndInit();
            });
        }
        for (int k = 0; k < partNames.size(); k++) {
            int idx = k;
            Constructor.Pillar pillar = data.pillars.get(partNames.get(k));
            String label = (k + 1) + ". " + partNames.get(k) + " — " + partForms.get(k).title
                    + (pillar == null ? " (нет столпа)" : "");
            button(label, cx - 75, 30 + k * 22, 190, () -> {
                partForms.set(idx, Form.values()[(partForms.get(idx).ordinal() + 1) % Form.values().length]);
                clearAndInit();
            });
            button("✖", cx + 117, 30 + k * 22, 20, () -> {
                partNames.remove(idx);
                partForms.remove(idx);
                clearAndInit();
            });
        }
        int y = 30 + 8 * 22 + 4;
        TextFieldWidget field = new TextFieldWidget(textRenderer, cx - 120, y, 150, 18, Text.literal("Слово"));
        field.setMaxLength(32);
        field.setText(word);
        field.setPlaceholder(Text.literal("Ваше слово"));
        field.setChangedListener(text -> {
            word = text;
            updateConfirm();
        });
        addDrawableChild(field);
        button("Сказать", cx + 34, y - 1, 86, () -> {
            status = "Говорите слово...";
            voice.dictate(heard -> client.execute(() -> {
                word = heard;
                status = heard.isEmpty() ? "Ничего не услышано" : "Услышано: " + heard;
                if (client.currentScreen == this) clearAndInit();
            }));
        });
        List<String> specs = new ArrayList<>();
        for (int k = 0; k < partNames.size(); k++) specs.add(partNames.get(k) + "@" + partForms.get(k).name());
        confirm = button("Создать (" + composePrice() + " монет)", cx - 80, y + 40, 160,
                () -> send("compose", word, String.join(";", specs), ""));
        updateConfirm();
    }

    private int composePrice() {
        int price = 0;
        for (int k = 0; k < partNames.size(); k++) {
            Constructor.Pillar pillar = data().pillars.get(partNames.get(k));
            if (pillar != null) {
                price += Constructor.price(new Constructor.Part(partForms.get(k), pillar.element(), pillar.actions()));
            }
        }
        return price;
    }

    private void updateConfirm() {
        if (confirm == null) return;
        if (mode == Mode.PILLAR) {
            confirm.active = !selected.isEmpty() && !name.isBlank();
        } else if (mode == Mode.COMPOSE) {
            confirm.active = !partNames.isEmpty() && CustomSpells.isValidWord(word)
                    && !data().spells.containsKey(CustomSpells.normalize(word));
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int cx = width / 2;
        context.drawTextWithShadow(textRenderer, "Монеты: " + coins(), 6, 6, 0xFFD050);
        String title = switch (mode) {
            case MENU -> "Конструктор заклинаний";
            case PILLAR -> "Столп: выберите действия (до " + data().limit(2) + ", можно повторять)";
            case PILLARS -> "Нажмите на столп, чтобы изменить его";
            case COMPOSE -> "Соедините столпы: нажимайте на столпы слева, форму меняйте кнопкой";
            case SPELLS -> "Ваши заклинания";
            case UPGRADE -> "Улучшения за монеты магии";
        };
        context.drawCenteredTextWithShadow(textRenderer, title, cx, 7, 0xFFFFFF);
        if (mode == Mode.PILLAR) {
            int y = 21 + (Spell.values().length + 5) / 6 * 15;
            StringBuilder text = new StringBuilder();
            for (Spell spell : selected.stream().distinct().toList()) {
                long times = selected.stream().filter(s -> s == spell).count();
                if (text.length() > 0) text.append(", ");
                text.append(spell.title);
                if (times > 1) text.append(" ×").append(times);
            }
            context.drawCenteredTextWithShadow(textRenderer, "Выбрано: " + (text.length() == 0 ? "ничего" : text),
                    cx, y + 50, 0xA0E0FF);
            context.drawCenteredTextWithShadow(textRenderer, status, cx, y + 62, 0xCCCCCC);
        } else if (mode == Mode.COMPOSE) {
            int y = 30 + 8 * 22 + 4;
            context.drawTextWithShadow(textRenderer, "Столпы:", cx - 215, 20, 0xA0E0FF);
            context.drawTextWithShadow(textRenderer, "Заклинание (до " + data().limit(1) + " столпов):", cx - 75, 20, 0xA0E0FF);
            String info = "Цена: " + composePrice() + " монет";
            if (!word.isEmpty() && !CustomSpells.isValidWord(word)) info = "Слово: по-русски, до 3 слов, не занятое";
            context.drawCenteredTextWithShadow(textRenderer, info, cx, y + 26, 0xFFD050);
            context.drawCenteredTextWithShadow(textRenderer, status, cx, y + 66, 0xCCCCCC);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
