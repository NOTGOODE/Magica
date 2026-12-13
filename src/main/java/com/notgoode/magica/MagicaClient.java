package com.notgoode.magica;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public class MagicaClient implements ClientModInitializer {
    private final VoiceRecognizer voice = new VoiceRecognizer();
    private boolean held;

    @Override
    public void onInitializeClient() {
        KeyBinding key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.magica.cast", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, "category.magica"));
        KeyBinding runes = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.magica.runes", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, "category.magica"));
        voice.load(FabricLoader.getInstance().getConfigDir());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) {
                voice.stop();
                held = false;
                return;
            }
            if (runes.wasPressed() && client.currentScreen == null) {
                client.setScreen(new RuneScreen());
            }
            boolean down = key.isPressed();
            if (down && !held) {
                if (voice.isReady()) {
                    message(client, "§aСлушаю...");
                    voice.start(
                            (word, shout) -> client.execute(() -> {
                                if (client.player != null) ClientPlayNetworking.send(new CastPayload(word, shout));
                            }),
                            error -> client.execute(() -> message(client, error)));
                } else {
                    message(client, "Модель речи ещё загружается");
                }
            } else if (!down && held) {
                voice.stop();
            }
            held = down;
        });
    }

    private static void message(MinecraftClient client, String text) {
        if (client.player != null) client.player.sendMessage(Text.literal(text), true);
    }
}
