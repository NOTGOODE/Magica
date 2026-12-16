package com.notgoode.magica;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.mob.Monster;
import net.minecraft.item.BlockItem;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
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

    public static final Item MAGIC_COIN = register("magic_coin", new Item(new Item.Settings()));
    public static final Block SPELL_TABLE = Registry.register(Registries.BLOCK, Identifier.of(MOD_ID, "spell_table"),
            new SpellTableBlock(AbstractBlock.Settings.create().strength(2.5F).luminance(state -> 7)));
    public static final Item SPELL_TABLE_ITEM = register("spell_table",
            new BlockItem(SPELL_TABLE, new Item.Settings()));

    public static final Block GREAT_TABLE = table("great_spell_table");
    public static final Block ELEMENT_TABLE = table("element_table");
    public static final Block MANA_ALTAR = Registry.register(Registries.BLOCK, Identifier.of(MOD_ID, "mana_altar"),
            new AltarBlock(AbstractBlock.Settings.create().strength(4.0F).luminance(state -> 12)));
    public static final Item MANA_ALTAR_ITEM = register("mana_altar", new BlockItem(MANA_ALTAR, new Item.Settings()));
    public static final Block CONSTRUCTOR = Registry.register(Registries.BLOCK, Identifier.of(MOD_ID, "constructor_table"),
            new ConstructorBlock(AbstractBlock.Settings.create().strength(5.0F).luminance(state -> 14)));
    public static final Item CONSTRUCTOR_ITEM = register("constructor_table", new BlockItem(CONSTRUCTOR, new Item.Settings()));

    private static Block table(String name) {
        Block block = Registry.register(Registries.BLOCK, Identifier.of(MOD_ID, name),
                new SpellTableBlock(AbstractBlock.Settings.create().strength(3.0F).luminance(state -> 10)));
        register(name, new BlockItem(block, new Item.Settings()));
        return block;
    }

    /** Блоки без предметов: из них состоят 3D-эффекты. */
    public static final String[] EFFECT_BLOCKS = {"meteor_core", "void_core", "hand_magic", "fire_magic",
            "water_magic", "air_magic", "earth_magic", "lightning_magic", "ice_magic", "shadow_magic",
            "magma_magic", "nature_magic", "light_magic"};

    static {
        for (String name : EFFECT_BLOCKS) {
            Registry.register(Registries.BLOCK, Identifier.of(MOD_ID, name),
                    new Block(AbstractBlock.Settings.create().nonOpaque()));
        }
    }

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
                    entries.add(MAGIC_COIN);
                    entries.add(SPELL_TABLE_ITEM);
                    entries.add(GREAT_TABLE);
                    entries.add(ELEMENT_TABLE);
                    entries.add(MANA_ALTAR_ITEM);
                    entries.add(CONSTRUCTOR_ITEM);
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

        PayloadTypeRegistry.playS2C().register(ManaPayload.ID, ManaPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ConstructorSyncPayload.ID, ConstructorSyncPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ConstructorPayload.ID, ConstructorPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ConstructorPayload.ID, (payload, context) ->
                ConstructorLogic.handle(context.player(), payload));
        PayloadTypeRegistry.playS2C().register(SyncPayload.ID, SyncPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(TablePayload.ID, TablePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TablePayload.ID, (payload, context) ->
                SpellTable.handle(context.player(), payload));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            sender.sendPacket(new SyncPayload(SpellStorage.get(server).of(handler.player.getUuid()),
                    false, BlockPos.ORIGIN));
            sender.sendPacket(new ConstructorSyncPayload(ConstructorStorage.get(server).of(handler.player.getUuid()),
                    false, BlockPos.ORIGIN));
        });

        // монеты магии выпадают из монстров, убитых игроком
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof Monster) || !(source.getAttacker() instanceof ServerPlayerEntity)) return;
            int coins;
            if (entity.getType() == EntityType.ENDER_DRAGON) coins = 40;
            else if (entity.getType() == EntityType.WITHER) coins = 25;
            else if (entity.getType() == EntityType.WARDEN || entity.getType() == EntityType.ELDER_GUARDIAN) coins = 10;
            else coins = entity.getRandom().nextFloat() < 0.15F ? 1 : 0;
            if (coins > 0) entity.dropStack(new ItemStack(MAGIC_COIN, coins));
        });
        // удары призванных существ несут стихию
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            // зеркало возвращает часть урона обидчику
            if (entity instanceof ServerPlayerEntity guarded && Abilities.MIRROR.containsKey(guarded.getUuid())
                    && source.getAttacker() instanceof net.minecraft.entity.LivingEntity attacker && attacker != guarded
                    && !source.isOf(net.minecraft.entity.damage.DamageTypes.THORNS)
                    && guarded.getWorld() instanceof net.minecraft.server.world.ServerWorld mw) {
                long t = mw.getServer().getOverworld().getTime();
                if (Abilities.MIRROR.get(guarded.getUuid()) > t) {
                    Element mirrored = Abilities.MIRROR_ELEMENT.get(guarded.getUuid());
                    if (mirrored != null) mirrored.apply(attacker, t);
                    attacker.damage(mw.getDamageSources().thorns(guarded), amount * 0.7F);
                    SpellCaster.spawn(mw, net.minecraft.particle.ParticleTypes.ENCHANTED_HIT,
                            attacker.getPos().add(0, 1, 0), 15, 0.4);
                }
            }
            Element element = Abilities.SUMMON_ELEMENT.get(source.getAttacker());
            if (element != null && entity != source.getAttacker()
                    && entity.getWorld() instanceof net.minecraft.server.world.ServerWorld world) {
                element.apply(entity, world.getServer().getOverworld().getTime());
                SpellCaster.spawn(world, element.particle(), entity.getPos().add(0, 1, 0), 20, 0.4);
            }
            return true;
        });
        // призванный голем исчезает без добычи
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            Abilities.SUMMON_ELEMENT.remove(entity);
            if (Abilities.SUMMONS.remove(entity) == null) return true;
            entity.discard();
            return false;
        });

        // убираем фигуры, оставшиеся после сбоя
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity.getCommandTags().contains(Visuals.TAG) && !Visuals.SHOWN.containsKey(entity)) {
                world.getServer().execute(entity::discard);
            }
        });

        SpellCaster.registerEvents();
    }
}
