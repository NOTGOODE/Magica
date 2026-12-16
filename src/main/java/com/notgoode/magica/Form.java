package com.notgoode.magica;

/** Где и как столп вызывает свои заклинания. */
public enum Form {
    FRONT("Прямо", 1, 0), ABOVE("Сверху", 1, 5), LEFT("Слева", 1, 5), RIGHT("Справа", 1, 5),
    BEHIND("Сзади", 1, 5), SIDES("По бокам", 2, 12), AROUND("Вокруг", 4, 25),
    ORB("Сфера", 2, 30), ORBS("Три сферы", 4, 55), ECHO("Эхо ×3", 3, 25);

    public final String title;
    /** Во сколько раз форма увеличивает расход маны. */
    public final int emissions;
    public final int price;

    Form(String title, int emissions, int price) {
        this.title = title;
        this.emissions = emissions;
        this.price = price;
    }
}
