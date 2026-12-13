package com.notgoode.magica;

public enum Spell {
    FIREBALL("огонь", 20), FLAME("пламя", 25), BLAST("взрыв", 45),
    WATER_JET("вода", 15), ICE("лед", 25), WAVE("волна", 35),
    GUST("ветер", 20), LEAP("прыжок", 20), LIGHTNING("молния", 45),
    ROCK("камень", 20), SHIELD("щит", 35), WALL("стена", 30);

    public final String word;
    public final int mana;

    Spell(String word, int mana) {
        this.word = word;
        this.mana = mana;
    }

    public static Spell byWord(String word) {
        String normalized = word.trim().toLowerCase(java.util.Locale.ROOT).replace('ё', 'е');
        for (Spell spell : values()) {
            if (spell.word.equals(normalized)) return spell;
        }
        return null;
    }
}
