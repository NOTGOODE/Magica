package com.notgoode.magica;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Общие правила своих заклинаний. Формат строки: "слово|FIREBALL,METEOR". */
public final class CustomSpells {
    public static final int LIMIT = 10;

    public static String normalize(String word) {
        return word.trim().toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ");
    }

    public static boolean isValidWord(String word) {
        String normalized = normalize(word);
        return normalized.length() >= 2 && normalized.length() <= 32
                && normalized.matches("[а-я]+( [а-я]+){0,2}") && Spell.byWord(normalized) == null;
    }

    public static int price(List<Spell> actions) {
        return actions.stream().mapToInt(s -> (s.mana + 4) / 5).sum();
    }

    public static Map<String, List<Spell>> parse(String text) {
        Map<String, List<Spell>> result = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            String[] parts = line.split("\\|");
            if (parts.length == 2) {
                List<Spell> actions = actions(parts[1]);
                if (!actions.isEmpty()) result.put(parts[0], actions);
            }
        }
        return result;
    }

    public static List<Spell> actions(String names) {
        List<Spell> result = new ArrayList<>();
        for (String name : names.split(",")) {
            for (Spell spell : Spell.values()) {
                if (spell.name().equals(name)) result.add(spell);
            }
        }
        return result;
    }

    private CustomSpells() {}
}
