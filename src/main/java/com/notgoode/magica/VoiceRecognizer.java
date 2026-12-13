package com.notgoode.magica;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.vosk.Model;
import org.vosk.Recognizer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Запись с микрофона и офлайн-распознавание (только на клиенте). */
public class VoiceRecognizer {
    private static final Logger LOG = LoggerFactory.getLogger("magica");
    private static final float RATE = 16000F;
    private static final String MODEL_NAME = "vosk-model-small-ru-0.22";
    private static final int SHOUT_LEVEL = 9000;

    private volatile Model model;
    private volatile boolean recording;
    private volatile boolean busy;

    public void load(Path configDir) {
        daemon(() -> {
            try {
                Path dir = configDir.resolve("magica");
                Path modelDir = dir.resolve(MODEL_NAME);
                Path marker = dir.resolve("model.ready");
                if (!Files.exists(marker)) {
                    unpack(dir);
                    Files.writeString(marker, MODEL_NAME);
                }
                model = new Model(modelDir.toString());
                LOG.info("Модель речи загружена");
            } catch (Throwable e) {
                LOG.error("Не удалось загрузить модель речи", e);
            }
        });
    }

    private static void unpack(Path dir) throws IOException {
        Files.createDirectories(dir);
        try (InputStream in = VoiceRecognizer.class.getResourceAsStream("/magica/model.zip")) {
            if (in == null) throw new IOException("В jar нет модели речи");
            ZipInputStream zip = new ZipInputStream(in);
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                Path out = dir.resolve(entry.getName()).normalize();
                if (!out.startsWith(dir)) throw new IOException("Неверный путь в архиве");
                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                } else {
                    Files.createDirectories(out.getParent());
                    Files.copy(zip, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    public boolean isReady() {
        return model != null;
    }

    public void start(BiConsumer<String, Boolean> onSpell, Consumer<String> onError) {
        if (busy || model == null) return;
        busy = true;
        recording = true;
        daemon(() -> {
            AudioFormat format = new AudioFormat(RATE, 16, 1, true, false);
            try (TargetDataLine line = AudioSystem.getTargetDataLine(format)) {
                line.open(format);
                line.start();
                ByteArrayOutputStream audio = new ByteArrayOutputStream();
                byte[] buffer = new byte[1600];
                int peak = 0;
                // не дольше 5 секунд
                while (recording && audio.size() < RATE * 2 * 5) {
                    int read = line.read(buffer, 0, buffer.length);
                    audio.write(buffer, 0, read);
                    for (int i = 0; i + 1 < read; i += 2) {
                        int sample = (short) ((buffer[i] & 0xFF) | (buffer[i + 1] << 8));
                        peak = Math.max(peak, Math.abs(sample));
                    }
                }
                line.stop();
                String word = recognize(audio.toByteArray());
                if (word != null) {
                    onSpell.accept(word, peak > SHOUT_LEVEL * 2);
                } else {
                    onError.accept("Заклинание не распознано");
                }
            } catch (Throwable e) {
                LOG.error("Ошибка микрофона", e);
                onError.accept("Ошибка микрофона, смотрите лог");
            } finally {
                busy = false;
            }
        });
    }

    public void stop() {
        recording = false;
    }

    private String recognize(byte[] audio) throws IOException {
        JsonArray grammar = new JsonArray();
        for (Spell spell : Spell.values()) grammar.add(spell.word);
        grammar.add("лёд");
        grammar.add("[unk]");
        try (Recognizer recognizer = new Recognizer(model, RATE, grammar.toString())) {
            recognizer.acceptWaveForm(audio, audio.length);
            String text = JsonParser.parseString(recognizer.getFinalResult())
                    .getAsJsonObject().get("text").getAsString();
            for (String word : text.split(" ")) {
                if (Spell.byWord(word) != null) return word;
            }
            return null;
        }
    }

    private static void daemon(Runnable task) {
        Thread thread = new Thread(task, "magica-voice");
        thread.setDaemon(true);
        thread.start();
    }
}
