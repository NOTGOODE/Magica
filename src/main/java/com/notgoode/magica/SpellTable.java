package com.notgoode.magica;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.Map;
import java.util.stream.Collectors;

/** Серверная проверка, оплата и сохранение своих заклинаний. */
final class SpellTable {
    static void handle(ServerPlayerEntity player, TablePayload payload) {
        BlockPos pos = payload.pos();
        BlockState table = player.getServerWorld().getBlockState(pos);
        if (player.squaredDistanceTo(pos.toCenterPos()) > 64
                || !(table.getBlock() instanceof SpellTableBlock)) return;

        SpellStorage storage = SpellStorage.get(player.getServer());
        Map<String, CustomSpells.Custom> spells = CustomSpells.parse(storage.of(player.getUuid()));
        String word = CustomSpells.normalize(payload.word());

        if (payload.actions().isEmpty()) {
            if (spells.remove(word) == null) return;
            message(player, "Заклинание «" + word + "» удалено");
        } else {
            CustomSpells.Custom custom = CustomSpells.decode(payload.actions());
            if (custom.actions().isEmpty() || custom.actions().size() > maxActions(table.getBlock())
                    || (custom.element() != null && !table.isOf(Magica.ELEMENT_TABLE))
                    || !CustomSpells.isValidWord(word)) return;
            if (spells.containsKey(word)) {
                message(player, "Такое слово уже занято");
                return;
            }
            int price = CustomSpells.price(custom);
            if (!player.isCreative() && !pay(player.getInventory(), price)) {
                message(player, "Нужно монет магии: " + price);
                return;
            }
            spells.put(word, custom);
            message(player, "Создано заклинание «" + word + "»");
            SpellCaster.play(player, SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE);
        }

        String text = spells.entrySet().stream()
                .map(e -> e.getKey() + "|" + e.getValue().encode())
                .collect(Collectors.joining("\n"));
        storage.set(player.getUuid(), text);
        ServerPlayNetworking.send(player, new SyncPayload(text, false, pos));
    }

    static int maxActions(Block table) {
        return table == Magica.SPELL_TABLE ? 2 : 4;
    }

    private static boolean pay(PlayerInventory inventory, int price) {
        if (inventory.count(Magica.MAGIC_COIN) < price) return false;
        for (int slot = 0; slot < inventory.size() && price > 0; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack.isOf(Magica.MAGIC_COIN)) {
                int taken = Math.min(price, stack.getCount());
                stack.decrement(taken);
                price -= taken;
            }
        }
        return true;
    }

    private static void message(ServerPlayerEntity player, String text) {
        player.sendMessage(Text.literal(text), false);
    }

    private SpellTable() {}
}
