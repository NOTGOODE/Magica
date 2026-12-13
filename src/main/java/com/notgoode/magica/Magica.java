package com.notgoode.magica;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public class Magica implements ModInitializer {
    public static final String MOD_ID = "magica";

    public static final Item MAGIC_CRYSTAL = register("magic_crystal",
            new Item(new Item.Settings()));
    public static final Item FIRE_STAFF = register("fire_staff",
            new FireStaffItem(new Item.Settings().maxDamage(128)));

    private static Item register(String name, Item item) {
        return Registry.register(Registries.ITEM, Identifier.of(MOD_ID, name), item);
    }

    @Override
    public void onInitialize() {
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.INGREDIENTS)
                .register(entries -> entries.add(MAGIC_CRYSTAL));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.COMBAT)
                .register(entries -> entries.add(FIRE_STAFF));
    }
}
