package com.notgoode.magica;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Серверная проверка, оплата и сохранение своих заклинаний. */
final class SpellTable {
    static void handle(ServerPlayerEntity player, TablePayload payload) {
        BlockPos pos = payload.pos();
        if (player.squaredDistanceTo(pos.toCenterPos()) > 64
                || !player.getServerWorld().getBlockState(pos).isOf(Magica.SPELL_TABLE)) return;

        SpellStorage storage = SpellStorage.get(player.getServer());
        Map<String, List<Spell>> spells = CustomSpells.parse(storage.of(player.getUuid()));
        String word = CustomSpells.normalize(payload.word());

        if (payload.actions().isEmpty()) {
            if (spells.remove(word) == null) return;
            message(player, "Заклинание «" + word + "» удалено");
        } else {
            List<Spell> actions = CustomSpells.actions(payload.actions());
            if (actions.isEmpty() || actions.size() > 2 || !CustomSpells.isValidWord(word)) return;
            if (spells.containsKey(word)) {
                message(player, "Такое слово уже занято");
                return;
            }
            if (spells.size() >= CustomSpells.LIMIT) {
                message(player, "Слишком много заклинаний, удалите одно");
                return;
            }
            int price = CustomSpells.price(actions);
            if (!player.isCreative() && !pay(player.getInventory(), price)) {
                message(player, "Нужно монет магии: " + price);
                return;
            }
            spells.put(word, actions);
            message(player, "Создано заклинание «" + word + "»");
            SpellCaster.play(player, SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE);
        }

        String text = spells.entrySet().stream()
                .map(e -> e.getKey() + "|" + e.getValue().stream().map(Enum::name).collect(Collectors.joining(",")))
                .collect(Collectors.joining("\n"));
        storage.set(player.getUuid(), text);
        ServerPlayNetworking.send(player, new SyncPayload(text, false, pos));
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
