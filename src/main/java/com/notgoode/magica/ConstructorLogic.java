package com.notgoode.magica;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Серверная проверка, оплата и сохранение того, что игрок делает в конструкторе. */
final class ConstructorLogic {
    static void handle(ServerPlayerEntity player, ConstructorPayload p) {
        if (player.squaredDistanceTo(p.pos().toCenterPos()) > 64
                || !(player.getServerWorld().getBlockState(p.pos()).getBlock() instanceof ConstructorBlock)) return;

        ConstructorStorage storage = ConstructorStorage.get(player.getServer());
        Constructor.Data data = Constructor.parse(storage.of(player.getUuid()));
        boolean changed = false;

        switch (p.op()) {
            case "pillar" -> {
                String name = Constructor.cleanName(p.a());
                List<Spell> actions = Constructor.actions(p.c());
                Element element = elementOf(p.b());
                if (name.isEmpty() || actions.isEmpty() || actions.size() > data.limit(2)) return;
                if (!data.pillars.containsKey(name) && data.pillars.size() >= data.limit(0)) {
                    say(player, "Нет свободных ячеек для столпов. Улучшите их в меню «Улучшения»");
                    return;
                }
                data.pillars.put(name, new Constructor.Pillar(element, actions));
                say(player, "Столп «" + name + "» сохранён");
                changed = true;
            }
            case "delpillar" -> changed = data.pillars.remove(p.a()) != null;
            case "delspell" -> changed = data.spells.remove(p.a()) != null;
            case "compose" -> {
                String word = CustomSpells.normalize(p.a());
                if (!CustomSpells.isValidWord(word) || data.spells.containsKey(word)) {
                    say(player, "Это слово не подходит или уже занято");
                    return;
                }
                List<Constructor.Part> parts = new ArrayList<>();
                for (String spec : p.b().split(";")) {
                    String[] pair = spec.split("@");
                    Constructor.Pillar pillar = pair.length == 2 ? data.pillars.get(pair[0]) : null;
                    if (pillar == null) return;
                    try {
                        parts.add(new Constructor.Part(Form.valueOf(pair[1]), pillar.element(), pillar.actions()));
                    } catch (IllegalArgumentException e) {
                        return;
                    }
                }
                if (parts.isEmpty() || parts.size() > data.limit(1)) return;
                int price = parts.stream().mapToInt(Constructor::price).sum();
                if (!player.isCreative() && !SpellTable.pay(player.getInventory(), price)) {
                    say(player, "Нужно монет магии: " + price);
                    return;
                }
                data.spells.put(word, parts);
                say(player, "Создано заклинание «" + word + "»");
                SpellCaster.play(player, SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE);
                changed = true;
            }
            case "upgrade" -> {
                int track;
                try {
                    track = Integer.parseInt(p.a());
                } catch (NumberFormatException e) {
                    return;
                }
                if (track < 0 || track > 2 || data.levels[track] >= Constructor.MAX_LEVEL[track]) return;
                int price = Constructor.upgradeCost(track, data.levels[track]);
                if (!player.isCreative() && !SpellTable.pay(player.getInventory(), price)) {
                    say(player, "Нужно монет магии: " + price);
                    return;
                }
                data.levels[track]++;
                say(player, "Улучшено: " + Constructor.TRACK[track] + " (уровень " + data.levels[track] + ")");
                SpellCaster.play(player, SoundEvents.BLOCK_BEACON_POWER_SELECT);
                changed = true;
            }
            default -> {
                return;
            }
        }
        if (!changed) return;
        String text = Constructor.encode(data);
        storage.set(player.getUuid(), text);
        ServerPlayNetworking.send(player, new ConstructorSyncPayload(text, false, p.pos()));
    }

    private static Element elementOf(String name) {
        for (Element element : Element.values()) {
            if (element.name().equals(name)) return element;
        }
        return null;
    }

    private static void say(ServerPlayerEntity player, String text) {
        player.sendMessage(Text.literal(text), false);
    }

    private ConstructorLogic() {}
}
