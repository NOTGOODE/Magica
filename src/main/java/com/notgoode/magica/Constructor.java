package com.notgoode.magica;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Данные конструктора: столпы, собранные заклинания и уровни улучшений. */
public final class Constructor {
    public record Pillar(Element element, List<Spell> actions) {}

    public record Part(Form form, Element element, List<Spell> actions) {}

    public static final int[] BASE = {2, 2, 3};
    public static final int[] MAX_LEVEL = {6, 4, 3};
    public static final String[] TRACK = {"Ячейки столпов", "Столпов в заклинании", "Действий в столпе"};

    public static final class Data {
        public final int[] levels = new int[3];
        public final Map<String, Pillar> pillars = new LinkedHashMap<>();
        public final Map<String, List<Part>> spells = new LinkedHashMap<>();

        public int limit(int track) {
            return BASE[track] + levels[track];
        }
    }

    public static int upgradeCost(int track, int level) {
        return (20 + 10 * track) * (level + 1);
    }

    public static int price(Part part) {
        int sum = 0;
        for (Spell spell : part.actions()) sum += (spell.mana + 4) / 5;
        return sum + (part.element() != null ? 10 : 0) + part.form().price;
    }

    public static String cleanName(String name) {
        String clean = name.replaceAll("[^\\p{L}\\p{N} ]", "").trim();
        return clean.length() > 16 ? clean.substring(0, 16) : clean;
    }

    private static String elementName(Element element) {
        return element == null ? "-" : element.name();
    }

    private static Element element(String name) {
        for (Element element : Element.values()) {
            if (element.name().equals(name)) return element;
        }
        return null;
    }

    public static String join(List<Spell> actions) {
        List<String> names = new ArrayList<>();
        for (Spell spell : actions) names.add(spell.name());
        return String.join(",", names);
    }

    public static List<Spell> actions(String text) {
        List<Spell> result = new ArrayList<>();
        for (String name : text.split(",")) {
            for (Spell spell : Spell.values()) {
                if (spell.name().equals(name)) result.add(spell);
            }
        }
        return result;
    }

    public static Data parse(String text) {
        Data data = new Data();
        for (String line : text.split("\n")) {
            String[] f = line.split("\\|", -1);
            try {
                switch (f[0]) {
                    case "L" -> {
                        for (int i = 0; i < 3 && i + 1 < f.length; i++) {
                            data.levels[i] = Math.max(0, Math.min(MAX_LEVEL[i], Integer.parseInt(f[i + 1])));
                        }
                    }
                    case "P" -> {
                        List<Spell> actions = actions(f[3]);
                        if (!actions.isEmpty()) data.pillars.put(f[1], new Pillar(element(f[2]), actions));
                    }
                    case "S" -> {
                        List<Part> parts = new ArrayList<>();
                        for (String part : f[2].split(";")) {
                            String[] q = part.split(":", -1);
                            parts.add(new Part(Form.valueOf(q[0]), element(q[1]), actions(q[2])));
                        }
                        if (!parts.isEmpty()) data.spells.put(f[1], parts);
                    }
                    default -> {
                    }
                }
            } catch (RuntimeException ignored) {
                // повреждённую строку пропускаем
            }
        }
        return data;
    }

    public static String encode(Data data) {
        StringBuilder text = new StringBuilder("L|" + data.levels[0] + "|" + data.levels[1] + "|" + data.levels[2] + "\n");
        data.pillars.forEach((name, pillar) -> text.append("P|").append(name).append('|')
                .append(elementName(pillar.element())).append('|').append(join(pillar.actions())).append('\n'));
        data.spells.forEach((word, parts) -> {
            List<String> encoded = new ArrayList<>();
            for (Part part : parts) {
                encoded.add(part.form().name() + ":" + elementName(part.element()) + ":" + join(part.actions()));
            }
            text.append("S|").append(word).append('|').append(String.join(";", encoded)).append('\n');
        });
        return text.toString();
    }

    private Constructor() {}
}
