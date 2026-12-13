package com.notgoode.magica;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.command.CommandManager;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

public class Magica implements ModInitializer {
    public static final String MOD_ID = "magica";

    public static final Item MAGIC_CRYSTAL = register("magic_crystal", new Item(new Item.Settings()));
    public static final Item MAGIC_STAFF = register("magic_staff", new Item(new Item.Settings().maxCount(1)));

    private static Item register(String name, Item item) {
        return Registry.register(Registries.ITEM, Identifier.of(MOD_ID, name), item);
    }

    @Override
    public void onInitialize() {
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.INGREDIENTS).register(e -> e.add(MAGIC_CRYSTAL));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.COMBAT).register(e -> e.add(MAGIC_STAFF));

        Registry.register(Registries.ITEM_GROUP, Identifier.of(MOD_ID, "main"), FabricItemGroup.builder()
                .icon(() -> new ItemStack(MAGIC_STAFF))
                .displayName(Text.translatable("itemGroup.magica"))
                .entries((context, entries) -> {
                    entries.add(MAGIC_STAFF);
                    entries.add(MAGIC_CRYSTAL);
                })
                .build());

        PayloadTypeRegistry.playC2S().register(CastPayload.ID, CastPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(CastPayload.ID, (payload, context) ->
                SpellCaster.cast(context.player(), payload.word(), payload.shout()));

        // Запасной вариант без микрофона: /magica огонь
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
                dispatcher.register(CommandManager.literal("magica")
                        .then(CommandManager.argument("spell", StringArgumentType.greedyString())
                                .executes(c -> {
                                    SpellCaster.cast(c.getSource().getPlayerOrThrow(),
                                            StringArgumentType.getString(c, "spell"), false);
                                    return 1;
                                }))));

        SpellCaster.registerEvents();
    }
}
