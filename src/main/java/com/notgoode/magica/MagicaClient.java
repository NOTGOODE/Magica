package com.notgoode.magica;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.Map;

public class MagicaClient implements ClientModInitializer {
    private final VoiceRecognizer voice = new VoiceRecognizer();
    private boolean held;
    static volatile int mana = 100;
    static volatile int maxMana = 100;
    static volatile Constructor.Data constructorData = new Constructor.Data();

    /** Все свои слова заклинаний (для распознавания). */
    static java.util.Set<String> allWords() {
        java.util.Set<String> words = new java.util.HashSet<>(customSpells.keySet());
        words.addAll(constructorData.spells.keySet());
        return words;
    }
    /** Свои заклинания, присланные сервером. */
    static volatile Map<String, CustomSpells.Custom> customSpells = Map.of();

    @Override
    public void onInitializeClient() {
        KeyBinding key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.magica.cast", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, "category.magica"));
        KeyBinding runes = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.magica.runes", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, "category.magica"));
        KeyBinding settings = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.magica.settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "category.magica"));
        // кнопка настроек в инвентаре
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof InventoryScreen || screen instanceof CreativeInventoryScreen) {
                Screens.getButtons(screen).add(ButtonWidget.builder(Text.literal("Настройки Magica"),
                        b -> client.setScreen(new SettingsScreen(screen, voice))).dimensions(4, 4, 110, 20).build());
            }
        });
        voice.load(FabricLoader.getInstance().getConfigDir());

        for (String name : Magica.EFFECT_BLOCKS) {
            BlockRenderLayerMap.INSTANCE.putBlock(
                    Registries.BLOCK.get(Identifier.of(Magica.MOD_ID, name)), RenderLayer.getTranslucent());
        }
        ClientPlayNetworking.registerGlobalReceiver(ManaPayload.ID, (payload, context) -> {
            mana = payload.mana();
            maxMana = payload.max();
        });
        HudRenderCallback.EVENT.register((context, tickCounter) -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player == null || client.options.hudHidden) return;
            boolean staff = client.player.getMainHandStack().isOf(Magica.MAGIC_STAFF)
                    || client.player.getOffHandStack().isOf(Magica.MAGIC_STAFF);
            if (!staff && mana >= maxMana) return;
            int x = context.getScaledWindowWidth() / 2 + 10;
            int y = context.getScaledWindowHeight() - 59;
            context.fill(x - 1, y - 1, x + 82, y + 10, 0xFF0A0A24);
            context.fill(x, y, x + 81, y + 9, 0xFF1C2250);
            context.fill(x, y, x + 81 * Math.min(mana, maxMana) / maxMana, y + 9, mana * 4 < maxMana ? 0xFFE04040 : 0xFF3A6BFF);
            context.drawCenteredTextWithShadow(client.textRenderer, "Мана " + mana + "/" + maxMana, x + 40, y + 1, 0xFFFFFF);
        });
        ClientPlayNetworking.registerGlobalReceiver(ConstructorSyncPayload.ID, (payload, context) -> {
            constructorData = Constructor.parse(payload.data());
            if (context.client().currentScreen instanceof ConstructorScreen screen) {
                screen.refresh();
            } else if (payload.open()) {
                context.client().setScreen(new ConstructorScreen(payload.pos(), voice));
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(SyncPayload.ID, (payload, context) -> {
            customSpells = CustomSpells.parse(payload.spells());
            if (context.client().currentScreen instanceof SpellTableScreen screen) {
                screen.refresh();
            } else if (payload.open()) {
                context.client().setScreen(new SpellTableScreen(payload.pos(), voice));
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) {
                voice.stop();
                held = false;
                return;
            }
            if (runes.wasPressed() && client.currentScreen == null) {
                client.setScreen(new RuneScreen());
            }
            if (settings.wasPressed() && client.currentScreen == null) {
                client.setScreen(new SettingsScreen(null, voice));
            }
            boolean down = key.isPressed();
            if (down && !held) {
                if (voice.isReady()) {
                    voice.start(
                            () -> client.execute(() -> message(client, "§aСлушаю...")),
                            (result, shout) -> client.execute(() -> {
                                if (client.player == null) return;
                                if (result.word() != null) {
                                    ClientPlayNetworking.send(new CastPayload(result.word(), shout));
                                } else {
                                    message(client, "Не распознано"
                                            + (Settings.INSTANCE.showHeard ? ", услышано: «" + result.heard() + "»" : ""));
                                }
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
