package com.notgoode.magica;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Свои заклинания. Формат строки: "слово|WATER:HAND,METEOR" (стихия необязательна). */
public final class CustomSpells {
    public record Custom(Element element, List<Spell> actions) {
        public String title() {
            String names = String.join(" + ", actions.stream().map(s -> s.title).toList());
            return element == null ? names : element.title + ": " + names;
        }

        public String encode() {
            return (element == null ? "" : element.name() + ":")
                    + String.join(",", actions.stream().map(Enum::name).toList());
        }
    }

    public static String normalize(String word) {
        return word.trim().toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ");
    }

    public static boolean isValidWord(String word) {
        String normalized = normalize(word);
        return normalized.length() >= 2 && normalized.length() <= 32
                && normalized.matches("[а-я]+( [а-я]+){0,2}") && Spell.byWord(normalized) == null;
    }

    public static int price(Custom custom) {
        return custom.actions().stream().mapToInt(s -> (s.mana + 4) / 5).sum() + (custom.element() == null ? 0 : 15);
    }

    public static Map<String, Custom> parse(String text) {
        Map<String, Custom> result = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            String[] parts = line.split("\\|");
            if (parts.length == 2) {
                Custom custom = decode(parts[1]);
                if (!custom.actions().isEmpty()) result.put(parts[0], custom);
            }
        }
        return result;
    }

    public static Custom decode(String text) {
        Element element = null;
        int colon = text.indexOf(':');
        if (colon >= 0) {
            for (Element value : Element.values()) {
                if (value.name().equals(text.substring(0, colon))) element = value;
            }
        }
        List<Spell> actions = new ArrayList<>();
        for (String name : text.substring(colon + 1).split(",")) {
            for (Spell spell : Spell.values()) {
                if (spell.name().equals(name)) actions.add(spell);
            }
        }
        return new Custom(element, actions);
    }

    private CustomSpells() {}
}
