package com.notgoode.magica;

public enum Spell {
    FIREBALL("огонь", "Огненный шар", 20), FLAME("пламя", "Пламя", 25), BLAST("взрыв", "Взрыв", 45),
    WATER_JET("вода", "Струя воды", 15), ICE("лед", "Лёд", 25), WAVE("волна", "Волна", 35),
    GUST("ветер", "Ветер", 20), LEAP("прыжок", "Прыжок", 20), LIGHTNING("молния", "Молния", 45),
    ROCK("камень", "Камень", 20), SHIELD("щит", "Щит", 35), WALL("стена", "Стена", 30),
    LIFT("поднять", "Поднять", 20), HAND("рука", "Магическая рука", 30), DISPEL("очищение", "Рассеивание", 25),
    BLINK("телепорт", "Телепорт", 30), BLACK_HOLE("дыра", "Чёрная дыра", 60), METEOR("метеор", "Метеор", 70),
    TIME_STOP("время", "Стоп-время", 60), HEAL("лечение", "Лечение", 40),
    DASH("рывок", "Рывок", 15), SPIKES("шипы", "Ледяные шипы", 35), CHAIN("цепь", "Цепная молния", 50),
    INVISIBILITY("невидимость", "Невидимость", 35), GUARDIAN("страж", "Страж-голем", 70), SWAP("обмен", "Обмен местами", 25),
    DRAIN("вампир", "Вампиризм", 35), ROOTS("корни", "Корни", 30), POISON("яд", "Ядовитое облако", 35),
    DOME("купол", "Купол", 45),
    HILL("холм", "Поднять холм", 35), PIT("яма", "Яма", 35), DRILL("копать", "Бур", 30),
    BRIDGE("мост", "Мост", 30), FLATTEN("равнина", "Выровнять", 45), QUAKE("землетрясение", "Землетрясение", 60),
    STARFALL("звездопад", "Звездопад", 90), TORNADO("вихрь", "Торнадо", 55), GRAVITY("гравитация", "Гравитация", 40),
    NOVA("нова", "Нова", 50), LASER("лазер", "Лазер", 45), ZONE("зона", "Зона", 40),
    HOOK("крюк", "Крюк", 20), PILLAR("столб", "Каменный столб", 30), WOLVES("волки", "Призыв волков", 55),
    BERSERK("ярость", "Ярость", 40), FLASH("вспышка", "Вспышка", 25), GROW("рост", "Рост", 30),
    TSUNAMI("цунами", "Цунами", 65), BLIZZARD("метель", "Метель", 50), VINE("лоза", "Лоза", 30),
    MIRROR("зеркало", "Зеркало", 40), MAGNET("магнит", "Магнит", 25), SANCTUARY("святыня", "Святыня", 55),
    SOULS("души", "Души", 45), MINE("мина", "Мина", 35), BLADE("клинок", "Клинок", 25),
    COLLAPSE("обвал", "Обвал", 55), EARTH_HAND("глыба", "Рука земли", 45);

    public final String word;
    public final String title;
    public final int mana;

    Spell(String word, String title, int mana) {
        this.word = word;
        this.title = title;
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
