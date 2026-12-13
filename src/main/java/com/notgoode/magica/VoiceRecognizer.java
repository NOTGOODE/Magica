package com.notgoode.magica;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.sun.jna.Native;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.vosk.Model;
import org.vosk.Recognizer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Запись с микрофона и офлайн-распознавание (только на клиенте). */
public class VoiceRecognizer {
    private static final Logger LOG = LoggerFactory.getLogger("magica");
    private static final float RATE = 16000F;
    private static final String MODEL_NAME = "vosk-model-small-ru-0.22";
    private static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 1, true, false);

    public record Result(String word, String heard) {}

    private volatile Model model;
    private volatile boolean recording;
    private volatile boolean busy;
    private volatile int monitorId;
    private volatile int level;
    private volatile boolean testRequested;
    private volatile String status = "";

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

    /** Названия всех доступных микрофонов. */
    public static List<String> microphones() {
        List<String> names = new ArrayList<>();
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            if (AudioSystem.getMixer(info).isLineSupported(new DataLine.Info(TargetDataLine.class, FORMAT))) {
                names.add(info.getName());
            }
        }
        return names;
    }

    private static TargetDataLine openLine() throws LineUnavailableException {
        String wanted = Settings.INSTANCE.microphone;
        TargetDataLine line = null;
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            if (info.getName().equals(wanted)) {
                line = (TargetDataLine) AudioSystem.getMixer(info)
                        .getLine(new DataLine.Info(TargetDataLine.class, FORMAT));
                break;
            }
        }
        if (line == null) line = AudioSystem.getTargetDataLine(FORMAT);
        line.open(FORMAT);
        line.start();
        LOG.info("Микрофон: {}", wanted.isEmpty() ? "по умолчанию" : wanted);
        return line;
    }

    /** Читает кусок звука, применяет усиление и возвращает пик (0..32767). */
    private static int read(TargetDataLine line, byte[] buffer, ByteArrayOutputStream audio) {
        int read = line.read(buffer, 0, buffer.length);
        int peak = 0;
        for (int i = 0; i + 1 < read; i += 2) {
            int sample = (short) ((buffer[i] & 0xFF) | (buffer[i + 1] << 8));
            sample = Math.max(-32768, Math.min(32767, sample * Settings.INSTANCE.gain));
            buffer[i] = (byte) sample;
            buffer[i + 1] = (byte) (sample >> 8);
            peak = Math.max(peak, Math.min(32767, Math.abs(sample)));
        }
        if (audio != null) audio.write(buffer, 0, read);
        return peak;
    }

    public void start(Runnable onReady, BiConsumer<Result, Boolean> onResult, Consumer<String> onError) {
        if (busy || model == null) return;
        busy = true;
        recording = true;
        daemon(() -> {
            try (TargetDataLine line = openLine()) {
                onReady.run();
                ByteArrayOutputStream audio = new ByteArrayOutputStream();
                byte[] buffer = new byte[1600];
                int peak = 0;
                // не дольше 5 секунд
                while (recording && audio.size() < RATE * 2 * 5) {
                    peak = Math.max(peak, read(line, buffer, audio));
                }
                // ещё 0.3 секунды, чтобы не обрезать конец слова
                for (int i = 0; i < 6; i++) peak = Math.max(peak, read(line, buffer, audio));
                int percent = peak * 100 / 32767;
                if (percent < 2) {
                    onError.accept("Микрофон молчит. Откройте настройки (K)");
                } else {
                    onResult.accept(recognize(audio.toByteArray()), percent >= Settings.INSTANCE.shoutLevel);
                }
            } catch (Throwable e) {
                LOG.error("Ошибка микрофона", e);
                onError.accept("Ошибка микрофона. Откройте настройки (K)");
            } finally {
                busy = false;
            }
        });
    }

    public void stop() {
        recording = false;
    }

    /** Записывает 2.5 секунды и возвращает услышанный текст (для стола заклинаний). */
    public void dictate(Consumer<String> onText) {
        if (busy || model == null) {
            onText.accept("");
            return;
        }
        busy = true;
        daemon(() -> {
            try (TargetDataLine line = openLine()) {
                ByteArrayOutputStream audio = new ByteArrayOutputStream();
                byte[] buffer = new byte[1600];
                while (audio.size() < RATE * 2 * 2.5F) read(line, buffer, audio);
                try (Recognizer recognizer = new Recognizer(model, RATE)) {
                    onText.accept(textOf(recognizer, audio.toByteArray()));
                }
            } catch (Throwable e) {
                LOG.error("Ошибка микрофона", e);
                onText.accept("");
            } finally {
                busy = false;
            }
        });
    }

    private static String findSpell(String text) {
        String heard = " " + CustomSpells.normalize(text) + " ";
        for (String word : MagicaClient.customSpells.keySet()) {
            if (heard.contains(" " + word + " ")) return word;
        }
        for (String word : text.split(" ")) {
            if (Spell.byWord(word) != null) return word;
        }
        return null;
    }

    /** Живая шкала уровня и проверка слова для экрана настроек. */
    public void startMonitor() {
        int id = ++monitorId;
        level = 0;
        testRequested = false;
        status = "Скажите что-нибудь: шкала должна двигаться";
        daemon(() -> {
            try (TargetDataLine line = openLine()) {
                byte[] buffer = new byte[1600];
                ByteArrayOutputStream test = null;
                while (monitorId == id) {
                    if (testRequested && test == null) {
                        testRequested = false;
                        test = new ByteArrayOutputStream();
                        status = "Говорите...";
                    }
                    level = read(line, buffer, test) * 100 / 32767;
                    if (test != null && test.size() >= RATE * 2 * 3) {
                        if (model == null) {
                            status = "Модель речи не загружена (смотрите logs/latest.log)";
                        } else {
                            Result result = recognize(test.toByteArray());
                            status = "Услышано: «" + result.heard() + "», заклинание: "
                                    + (result.word() == null ? "нет" : result.word());
                        }
                        test = null;
                    }
                }
            } catch (Throwable e) {
                LOG.error("Ошибка микрофона", e);
                if (monitorId == id) status = "Микрофон не открылся, выберите другой";
            }
        });
    }

    public void stopMonitor() {
        monitorId++;
    }

    public void requestTest() {
        testRequested = true;
    }

    public int level() {
        return level;
    }

    public String status() {
        return status;
    }

    /** JNA передаёт строки в системной кодировке, а Vosk ждёт UTF-8. */
    private static String toNative(String text) throws IOException {
        return new String(text.getBytes(StandardCharsets.UTF_8), Native.getDefaultStringEncoding());
    }

    private static String textOf(Recognizer recognizer, byte[] audio) throws IOException {
        recognizer.acceptWaveForm(audio, audio.length);
        String json = new String(recognizer.getFinalResult().getBytes(Native.getDefaultStringEncoding()),
                StandardCharsets.UTF_8);
        return JsonParser.parseString(json).getAsJsonObject().get("text").getAsString();
    }

    private Result recognize(byte[] audio) throws IOException {
        JsonArray grammar = new JsonArray();
        for (Spell spell : Spell.values()) grammar.add(spell.word);
        grammar.add("лёд");
        grammar.add("подъем");
        grammar.add("[unk]");
        MagicaClient.customSpells.keySet().forEach(grammar::add);
        String word;
        String spoken;
        try (Recognizer recognizer = new Recognizer(model, RATE, toNative(grammar.toString()))) {
            word = findSpell(textOf(recognizer, audio));
        }
        // без списка слов: чтобы показать игроку, что слышно на самом деле
        try (Recognizer recognizer = new Recognizer(model, RATE)) {
            spoken = textOf(recognizer, audio);
        }
        if (word == null) word = findSpell(spoken);
        LOG.info("Услышано: '{}', заклинание: {}", spoken, word);
        return new Result(word, spoken);
    }

    private static void daemon(Runnable task) {
        Thread thread = new Thread(task, "magica-voice");
        thread.setDaemon(true);
        thread.start();
    }
}
