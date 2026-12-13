package com.notgoode.magica;

import com.google.gson.Gson;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/** Настройки клиента: config/magica/settings.json. */
public final class Settings {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("magica/settings.json");

    /** Пустая строка — микрофон по умолчанию. */
    public String microphone = "";
    public int gain = 1;
    /** Громкость в процентах, с которой заклинание считается выкрикнутым. */
    public int shoutLevel = 55;
    public boolean showHeard = true;

    public static final Settings INSTANCE = load();

    private static Settings load() {
        try {
            if (Files.exists(FILE)) {
                Settings saved = new Gson().fromJson(Files.readString(FILE), Settings.class);
                if (saved != null) return saved;
            }
        } catch (Exception e) {
            LoggerFactory.getLogger("magica").error("Не удалось прочитать настройки", e);
        }
        return new Settings();
    }

    public void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, new Gson().toJson(this));
        } catch (Exception e) {
            LoggerFactory.getLogger("magica").error("Не удалось сохранить настройки", e);
        }
    }
}
