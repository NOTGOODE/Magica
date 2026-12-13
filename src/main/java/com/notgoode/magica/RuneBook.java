package com.notgoode.magica;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Сохранённые руны игрока: config/magica/runes.json. */
public final class RuneBook {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("magica/runes.json");
    private static final Map<Spell, List<double[]>> RUNES = new EnumMap<>(Spell.class);

    static {
        try {
            if (Files.exists(FILE)) {
                Map<String, List<double[]>> saved = new Gson().fromJson(Files.readString(FILE),
                        new TypeToken<Map<String, List<double[]>>>() {}.getType());
                saved.forEach((name, points) -> RUNES.put(Spell.valueOf(name), points));
            }
        } catch (Exception e) {
            LoggerFactory.getLogger("magica").error("Не удалось прочитать руны", e);
        }
    }

    public static Map<Spell, List<double[]>> all() {
        return RUNES;
    }

    public static Spell match(List<double[]> rune) {
        Spell best = null;
        double bestScore = RuneMatcher.THRESHOLD;
        for (Map.Entry<Spell, List<double[]>> entry : RUNES.entrySet()) {
            double score = RuneMatcher.difference(rune, entry.getValue());
            if (score < bestScore) {
                bestScore = score;
                best = entry.getKey();
            }
        }
        return best;
    }

    /** У каждой способности одна руна; похожая старая руна заменяется. */
    public static void bind(Spell spell, List<double[]> rune) {
        RUNES.values().removeIf(old -> RuneMatcher.difference(rune, old) < RuneMatcher.THRESHOLD);
        RUNES.put(spell, rune);
        save();
    }

    public static void clear() {
        RUNES.clear();
        save();
    }

    private static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, new Gson().toJson(RUNES));
        } catch (Exception e) {
            LoggerFactory.getLogger("magica").error("Не удалось сохранить руны", e);
        }
    }

    private RuneBook() {}
}
