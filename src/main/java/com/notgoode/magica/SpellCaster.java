package com.notgoode.magica;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.entity.projectile.SmallFireballEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Вся серверная логика: мана, заклинания и комбо между стихиями. */
public final class SpellCaster {
    private static final int MAX_MANA = 100;

    static int maxMana(ServerPlayerEntity player) {
        return MAX_MANA + AltarBlock.MANA_PER_LEVEL * ManaStorage.get(player.getServer()).level(player.getUuid());
    }

    static void resend(UUID player) {
        SENT.remove(player);
    }
    private static final float MANA_PER_TICK = 0.25F;

    /** Стихия и крик текущего заклинания. */
    static Vec3d focus = Vec3d.ZERO;
    static Element element;

    private static final Set<Spell> SELF = EnumSet.of(Spell.SHIELD, Spell.LEAP, Spell.DASH, Spell.BLINK,
            Spell.INVISIBILITY, Spell.DOME, Spell.WAVE, Spell.FLATTEN, Spell.TIME_STOP, Spell.GUARDIAN,
            Spell.BERSERK, Spell.NOVA, Spell.FLASH, Spell.WOLVES, Spell.GROW, Spell.MIRROR, Spell.MAGNET,
            Spell.SANCTUARY, Spell.BLADE);
    private static final Set<Spell> SUPPORT = EnumSet.of(Spell.SHIELD, Spell.LEAP, Spell.DASH, Spell.BLINK,
            Spell.INVISIBILITY, Spell.DOME, Spell.GUARDIAN, Spell.BERSERK, Spell.WOLVES, Spell.HEAL);
    private static final Set<Spell> MOVE = EnumSet.of(Spell.LEAP, Spell.DASH, Spell.BLINK);
    /** Заклинания, которые сами рисуют луч. */
    private static final Set<Spell> BEAMS = EnumSet.of(Spell.WATER_JET, Spell.ICE, Spell.LIFT, Spell.HAND,
            Spell.DISPEL, Spell.LIGHTNING, Spell.ROCK, Spell.HEAL, Spell.CHAIN, Spell.SWAP, Spell.DRAIN,
            Spell.ROOTS, Spell.LASER, Spell.HOOK, Spell.VINE, Spell.SOULS, Spell.TSUNAMI);
    /** Стихия срабатывает позже или сама в процессе. */
    private static final Set<Spell> LATE = EnumSet.of(Spell.METEOR, Spell.STARFALL, Spell.BLACK_HOLE,
            Spell.TORNADO, Spell.ZONE, Spell.LASER, Spell.TSUNAMI, Spell.BLIZZARD, Spell.MINE, Spell.COLLAPSE,
            Spell.EARTH_HAND, Spell.VINE);
    private static final Map<UUID, Integer> SENT = new HashMap<>();

    static int manaOf(ServerPlayerEntity player, long now) {
        Mana stored = MANA.get(player.getUuid());
        int max = maxMana(player);
        if (player.isCreative() || stored == null) return max;
        return (int) Math.min(max, stored.value() + (now - stored.tick()) * MANA_PER_TICK * max / MAX_MANA);
    }

    private static final Map<WallBlock, BlockState> ORIGINAL = new HashMap<>();
    private static final Map<WallBlock, Block> PLACED = new HashMap<>();

    /** Ставит блок на время, потом возвращает то, что там было. */
    static void temporary(ServerWorld world, BlockPos pos, BlockState state, long until) {
        WallBlock key = new WallBlock(world, pos.toImmutable());
        if (!ORIGINAL.containsKey(key)) ORIGINAL.put(key, world.getBlockState(pos));
        PLACED.put(key, state.getBlock());
        world.setBlockState(pos, state);
        WALLS.put(key, until);
    }
    static boolean shouted;

    static void soak(Entity target, long until) {
        WET.put(target.getUuid(), until);
    }

    static void freeze(LivingEntity target, int ticks, long now) {
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, ticks, 4));
        target.setFrozenTicks(ticks + 140);
        FROZEN.put(target.getUuid(), now + ticks);
    }

    static boolean isFrozen(Entity target, long now) {
        return isActive(FROZEN, target, now);
    }

    /** Частицы на замороженных и мокрых, чтобы это было видно. */
    private static void showStates(net.minecraft.server.MinecraftServer server, long now) {
        FROZEN.values().removeIf(until -> until <= now);
        WET.values().removeIf(until -> until <= now);
        if (now % 3 != 0) return;
        for (ServerWorld world : server.getWorlds()) {
            for (UUID id : FROZEN.keySet()) {
                Entity e = world.getEntity(id);
                if (e == null) continue;
                Vec3d mid = e.getPos().add(0, e.getHeight() / 2, 0);
                spawn(world, ParticleTypes.SNOWFLAKE, mid, 8, e.getWidth() * 0.6);
                spawn(world, new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.ICE.getDefaultState()),
                        mid, 6, e.getWidth() * 0.5);
            }
            for (UUID id : WET.keySet()) {
                Entity e = world.getEntity(id);
                if (e != null) spawn(world, ParticleTypes.FALLING_WATER, e.getPos().add(0, e.getHeight(), 0), 3, 0.3);
            }
        }
    }

    private record Mana(float value, long tick) {}
    private record WallBlock(ServerWorld world, BlockPos pos) {}

    private static final Map<UUID, Mana> MANA = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    private static final Map<UUID, Long> WET = new HashMap<>();
    private static final Map<UUID, Long> FROZEN = new HashMap<>();
    private static final Map<WallBlock, Long> WALLS = new HashMap<>();

    public static void registerEvents() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long now = server.getOverworld().getTime();
            Abilities.tick(now);
            if (now % 5 == 0) {
                for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
                    int m = manaOf(p, now);
                    int max = maxMana(p);
                    Integer last = SENT.put(p.getUuid(), m + max * 1000);
                    if (last == null || last != m + max * 1000 || now % 100 == 0) {
                        ServerPlayNetworking.send(p, new ManaPayload(m, max));
                    }
                }
            }
            Visuals.tick(now);
            showStates(server, now);
            WALLS.entrySet().removeIf(entry -> {
                if (entry.getValue() > now) return false;
                removeWall(entry.getKey());
                return true;
            });
        });
        // Блоки стены не дают добычи
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            if (world instanceof ServerWorld serverWorld) {
                WallBlock block = new WallBlock(serverWorld, pos);
                if (WALLS.containsKey(block)) {
                    removeWall(block);
                    WALLS.remove(block);
                    return false;
                }
            }
            return true;
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            SENT.clear();
            EarthHand.releaseAll();
            Abilities.stopAll();
            Visuals.clear();
            WALLS.keySet().forEach(SpellCaster::removeWall);
            WALLS.clear();
            MANA.clear();
            COOLDOWN.clear();
            WET.clear();
            FROZEN.clear();
        });
    }

    private static void removeWall(WallBlock block) {
        BlockState original = ORIGINAL.remove(block);
        Block placed = PLACED.remove(block);
        if (original != null && placed != null && block.world().getBlockState(block.pos()).isOf(placed)) {
            block.world().setBlockState(block.pos(), original);
        }
    }

    public static void cast(ServerPlayerEntity player, String word, boolean shout) {
        if (!player.isAlive() || player.isSpectator()) return;
        String name = CustomSpells.normalize(word);
        Spell single = Spell.byWord(name);
        List<Constructor.Part> parts;
        if (single != null) {
            parts = List.of(new Constructor.Part(Form.FRONT, null, List.of(single)));
        } else {
            parts = Constructor.parse(ConstructorStorage.get(player.getServer()).of(player.getUuid())).spells.get(name);
            if (parts == null) {
                CustomSpells.Custom custom = CustomSpells.parse(SpellStorage.get(player.getServer())
                        .of(player.getUuid())).get(name);
                if (custom == null) return;
                parts = List.of(new Constructor.Part(Form.FRONT, custom.element(), custom.actions()));
            }
        }

        ItemStack main = player.getMainHandStack();
        ItemStack off = player.getOffHandStack();
        if (!main.isOf(Magica.MAGIC_STAFF) && !off.isOf(Magica.MAGIC_STAFF)) {
            player.sendMessage(Text.literal("Возьмите посох в руку"), true);
            return;
        }

        long now = player.getServer().getOverworld().getTime();
        // бросок из магической руки бесплатный
        if (single == Spell.HAND && Abilities.throwGrabbed(player)) {
            COOLDOWN.put(player.getUuid(), now + 20);
            return;
        }
        if (COOLDOWN.getOrDefault(player.getUuid(), 0L) > now) return;

        int max = maxMana(player);
        Mana stored = MANA.getOrDefault(player.getUuid(), new Mana(max, now));
        float mana = Math.min(max, stored.value() + (now - stored.tick()) * MANA_PER_TICK * max / MAX_MANA);
        float raw = 0;
        int actionCount = 0;
        for (Constructor.Part part : parts) {
            raw += part.actions().stream().mapToInt(s -> s.mana).sum() * part.form().emissions;
            actionCount += part.actions().size();
        }
        // даже самая дорогая связка должна помещаться в полную шкалу;
        // вырваться из магической руки можно бесплатно
        float cost = player.isCreative() || (single == Spell.DISPEL && Abilities.isGrabbed(player)) ? 0
                : Math.min(max, raw * (shout ? 1.3F : 1.0F));
        if (mana < cost) {
            player.sendMessage(Text.literal("Не хватает маны: " + (int) mana + "/" + (int) Math.ceil(cost)), true);
            return;
        }
        MANA.put(player.getUuid(), new Mana(mana - cost, now));
        COOLDOWN.put(player.getUuid(), now + 20L * (actionCount == 1 ? 1 : Math.min(6, actionCount + 1)));
        player.sendMessage(Text.literal((shout ? "§6" + name.toUpperCase() + "!" : "§b" + name)
                + " §7| мана " + (int) (mana - cost)), true);

        boolean worked = false;
        for (Constructor.Part part : parts) worked |= Constructs.run(player, part, shout, now);
        element = null;
        if (!worked) refund(player, cost);
    }

    /** Выполняет список действий; одно и то же действие несколько раз делает заклинание сильнее. */
    static boolean runActions(ServerPlayerEntity player, List<Spell> actions, Element elem, boolean shout, long now) {
        boolean worked = false;
        shouted = shout;
        Map<Spell, Integer> counts = new LinkedHashMap<>();
        for (Spell spell : actions) counts.merge(spell, 1, Integer::sum);
        for (Map.Entry<Spell, Integer> entry : counts.entrySet()) {
            Spell spell = entry.getKey();
            float power = (shout ? 1.5F : 1.0F) * (1 + 0.6F * (entry.getValue() - 1));
            element = elem;
            Vec3d start = player.getPos();
            focus = SELF.contains(spell) ? start : player.raycast(40, 1.0F, false).getPos();
            flourish(player, spell);
            boolean ok = perform(player, spell, power, now);
            worked |= ok;
            if (ok) aftermath(player, spell, power, now, start);
        }
        element = null;
        return worked;
    }

    static ParticleEffect defaultParticle(Spell spell) {
        return switch (spell) {
            case FIREBALL, FLAME, BLAST, METEOR, STARFALL -> ParticleTypes.FLAME;
            case WATER_JET, WAVE -> ParticleTypes.SPLASH;
            case ICE, SPIKES -> ParticleTypes.SNOWFLAKE;
            case GUST, LEAP, DASH, TORNADO -> ParticleTypes.CLOUD;
            case LIGHTNING, CHAIN -> ParticleTypes.ELECTRIC_SPARK;
            case ROCK, WALL, HILL, PIT, DRILL, BRIDGE, FLATTEN, QUAKE, ROOTS, PILLAR -> ParticleTypes.COMPOSTER;
            case BLACK_HOLE, SWAP, BLINK, GRAVITY -> ParticleTypes.PORTAL;
            case POISON, DRAIN, ZONE, HAND -> ParticleTypes.WITCH;
            case HEAL, GROW -> ParticleTypes.HAPPY_VILLAGER;
            case NOVA, LASER, FLASH, LIFT, DISPEL, TIME_STOP, DOME -> ParticleTypes.END_ROD;
            case HOOK, BLADE -> ParticleTypes.CRIT;
            case TSUNAMI -> ParticleTypes.SPLASH;
            case BLIZZARD -> ParticleTypes.SNOWFLAKE;
            case VINE, COLLAPSE, EARTH_HAND -> ParticleTypes.COMPOSTER;
            case MIRROR, SANCTUARY -> ParticleTypes.END_ROD;
            case MAGNET -> ParticleTypes.PORTAL;
            case SOULS -> ParticleTypes.SOUL_FIRE_FLAME;
            case WOLVES -> ParticleTypes.POOF;
            case BERSERK -> ParticleTypes.ANGRY_VILLAGER;
            default -> ParticleTypes.ENCHANT;
        };
    }

    /** Частицы в точке цели, линия до неё, кольцо волны и действие стихии. */
    private static void aftermath(ServerPlayerEntity player, Spell spell, float power, long now, Vec3d start) {
        ServerWorld world = player.getServerWorld();
        Vec3d at = SELF.contains(spell) ? player.getPos() : focus;
        ParticleEffect particle = element != null ? element.particle() : defaultParticle(spell);
        double radius = Impact.radius(spell, power);
        spawn(world, particle, at.add(0, 0.6, 0), 30, 0.5);
        for (int i = 0; i < 20; i++) {
            double angle = i * Math.PI / 10;
            spawn(world, particle, at.add(Math.cos(angle) * radius * 0.7, 0.2, Math.sin(angle) * radius * 0.7), 1, 0.05);
        }
        if (!SELF.contains(spell) && !BEAMS.contains(spell)) {
            Vec3d from = player.getEyePos().add(0, -0.2, 0);
            Vec3d step = at.subtract(from);
            int points = (int) Math.min(60, step.length() * 2);
            for (int i = 2; i <= points; i++) spawn(world, particle, from.add(step.multiply((double) i / points)), 1, 0.05);
        }
        if (spell == Spell.WAVE || spell == Spell.FLATTEN || spell == Spell.QUAKE) {
            Abilities.ring(world, particle, at, radius + 1, 10, now);
        }
        if (element == null) return;
        if (SUPPORT.contains(spell)) Impact.buff(player, element, (int) (200 * power));
        if (MOVE.contains(spell)) {
            Impact.apply(player, element, start, 1.5, power, now);
        } else if (!SUPPORT.contains(spell) && !LATE.contains(spell)) {
            Impact.apply(player, element, at, radius, power, now);
        }
    }

    /** Кольца частиц вокруг заклинателя при любом действии. */
    private static void flourish(ServerPlayerEntity player, Spell spell) {
        ParticleEffect particle = element != null ? element.particle() : defaultParticle(spell);
        for (int i = 0; i < 24; i++) {
            double angle = i * Math.PI / 12;
            spawn(player.getServerWorld(), particle,
                    player.getPos().add(Math.cos(angle) * 1.1, 0.2 + i * 0.06, Math.sin(angle) * 1.1), 2, 0.05);
        }
    }

    private static boolean perform(ServerPlayerEntity player, Spell spell, float power, long now) {
        ServerWorld world = player.getServerWorld();
        Vec3d look = player.getRotationVec(1.0F);

        switch (spell) {
            case FIREBALL -> {
                play(player, SoundEvents.ITEM_FIRECHARGE_USE);
                SmallFireballEntity fireball = new SmallFireballEntity(world, player, look);
                fireball.setPosition(player.getEyePos().add(look).subtract(0, 0.1, 0));
                world.spawnEntity(fireball);
            }
            case FLAME -> {
                play(player, SoundEvents.ENTITY_BLAZE_SHOOT);
                for (int i = 1; i <= 6; i++) {
                    spawn(world, ParticleTypes.FLAME, player.getEyePos().add(look.multiply(i)), i * 6, i * 0.15);
                }
                for (LivingEntity target : around(player, player.getEyePos(), 6)) {
                    Vec3d to = target.getBoundingBox().getCenter().subtract(player.getEyePos()).normalize();
                    if (to.dotProduct(look) > 0.75 && player.canSee(target)) burn(player, target, 4 * power, now);
                }
            }
            case BLAST -> {
                HitResult hit = player.raycast(24, 1.0F, false);
                Vec3d pos = hit.getPos().subtract(look.multiply(0.5));
                play(player, SoundEvents.ENTITY_GENERIC_EXPLODE.value());
                Terrain.explode(player, pos, 3.0F * power);
                spawn(world, ParticleTypes.EXPLOSION_EMITTER, pos, 1, 0);
                for (LivingEntity target : around(player, pos, 4)) {
                    burn(player, target, 8 * power, now);
                    push(target, target.getPos().subtract(pos), 1.0 * power);
                }
            }
            case WATER_JET -> {
                player.extinguish();
                LivingEntity target = beam(player, 16, ParticleTypes.SPLASH, SoundEvents.ENTITY_PLAYER_SPLASH);
                if (target != null) {
                    target.extinguish();
                    WET.put(target.getUuid(), now + 200);
                    damage(player, target, 3 * power);
                    push(target, look, 0.6 * power);
                }
            }
            case ICE -> {
                Terrain.freezeWater(player, player.raycast(20, 1.0F, true).getPos(), 3);
                LivingEntity target = beam(player, 20, ParticleTypes.SNOWFLAKE, SoundEvents.BLOCK_GLASS_BREAK);
                if (target != null) {
                    boolean wet = isActive(WET, target, now);
                    int ticks = (int) ((wet ? 160 : 60) * power);
                    damage(player, target, (wet ? 8 : 3) * power);
                    target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, ticks, wet ? 6 : 2));
                    target.setFrozenTicks(ticks + 140);
                    FROZEN.put(target.getUuid(), now + ticks);
                    if (wet) combo(player, "Заморозка");
                    WET.remove(target.getUuid());
                }
            }
            case WAVE -> {
                play(player, SoundEvents.ENTITY_PLAYER_SPLASH_HIGH_SPEED);
                Abilities.wave(player, power, now);
                spawn(world, ParticleTypes.SPLASH, player.getPos().add(0, 0.5, 0), 400, 3);
                player.extinguish();
                for (LivingEntity target : around(player, player.getPos(), 6)) {
                    target.extinguish();
                    WET.put(target.getUuid(), now + 200);
                    damage(player, target, 3 * power);
                    push(target, target.getPos().subtract(player.getPos()), 1.2 * power);
                }
            }
            case GUST -> {
                play(player, SoundEvents.ENTITY_BREEZE_SHOOT);
                for (int i = 1; i <= 8; i++) {
                    spawn(world, ParticleTypes.CLOUD, player.getEyePos().add(look.multiply(i)), 4, i * 0.1);
                }
                for (LivingEntity target : around(player, player.getEyePos(), 8)) {
                    Vec3d to = target.getBoundingBox().getCenter().subtract(player.getEyePos()).normalize();
                    if (to.dotProduct(look) < 0.7) continue;
                    if (target.isOnFire()) {
                        target.setOnFireFor(10);
                        damage(player, target, 5 * power);
                        combo(player, "Раздуть пламя");
                    }
                    push(target, look, 1.8 * power);
                }
            }
            case LEAP -> {
                play(player, SoundEvents.ENTITY_BREEZE_JUMP);
                spawn(world, ParticleTypes.CLOUD, player.getPos(), 30, 0.5);
                player.addVelocity(look.x * 0.8 * power, 0.9 * power, look.z * 0.8 * power);
                player.velocityModified = true;
                player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 120, 0));
            }
            case LIGHTNING -> {
                LivingEntity target = beam(player, 32, ParticleTypes.ELECTRIC_SPARK,
                        SoundEvents.ENTITY_LIGHTNING_BOLT_IMPACT);
                Vec3d pos = target != null ? target.getPos() : player.raycast(32, 1.0F, false).getPos();
                LightningEntity bolt = EntityType.LIGHTNING_BOLT.create(world);
                if (bolt != null) {
                    bolt.refreshPositionAfterTeleport(pos);
                    bolt.setCosmetic(true);
                    world.spawnEntity(bolt);
                }
                if (target != null) {
                    boolean wet = isActive(WET, target, now);
                    damage(player, target, (wet ? 18 : 9) * power);
                    if (wet) combo(player, "Электрошок");
                    WET.remove(target.getUuid());
                }
            }
            case ROCK -> {
                Abilities.boulder(player);
                LivingEntity target = beam(player, 24,
                        new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.STONE.getDefaultState()),
                        SoundEvents.BLOCK_STONE_BREAK);
                if (target != null) {
                    boolean frozen = isActive(FROZEN, target, now);
                    damage(player, target, (frozen ? 14 : 7) * power);
                    push(target, look, 0.8 * power);
                    if (isActive(WET, target, now)) {
                        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 120, 3));
                        combo(player, "Грязь");
                        WET.remove(target.getUuid());
                    }
                    if (frozen) combo(player, "Раскол льда");
                    FROZEN.remove(target.getUuid());
                }
            }
            case SHIELD -> {
                play(player, SoundEvents.ITEM_SHIELD_BLOCK);
                spawn(world, ParticleTypes.ENCHANT, player.getPos().add(0, 1, 0), 80, 0.8);
                int ticks = (int) (160 * power);
                player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, ticks, 1));
                player.addStatusEffect(new StatusEffectInstance(StatusEffects.ABSORPTION, ticks, 1));
            }
            case WALL -> {
                play(player, SoundEvents.BLOCK_STONE_PLACE);
                Direction facing = player.getHorizontalFacing();
                BlockPos center = player.getBlockPos().offset(facing, 3);
                for (int side = -2; side <= 2; side++) {
                    for (int up = 0; up < 3; up++) {
                        BlockPos pos = center.offset(facing.rotateYClockwise(), side).up(up);
                        if (world.getBlockState(pos).isAir() && world.canPlayerModifyAt(player, pos)
                                && player.canModifyBlocks()) {
                            temporary(world, pos.toImmutable(), Impact.wallState(element), now + (long) (200 * power));
                        }
                    }
                }
            }
            case LIFT -> Abilities.lift(player, power);
            case HAND -> {
                return Abilities.grab(player, now);
            }
            case DISPEL -> Abilities.dispel(player);
            case BLINK -> {
                return Abilities.blink(player);
            }
            case BLACK_HOLE -> Abilities.blackHole(player, power, now);
            case METEOR -> Abilities.meteor(player, power, now);
            case TIME_STOP -> Abilities.timeStop(player, power, now);
            case HEAL -> Abilities.heal(player, power);
            case NOVA -> Abilities.nova(player, power, now);
            case LASER -> Abilities.laser(player, power, now);
            case ZONE -> Abilities.zone(player, power, now);
            case HOOK -> {
                return Abilities.hook(player, power);
            }
            case PILLAR -> Abilities.pillar(player, power, now);
            case WOLVES -> Abilities.wolves(player, power, now);
            case BERSERK -> Abilities.berserk(player, power);
            case FLASH -> Abilities.flash(player, power);
            case GROW -> Abilities.grow(player, power);
            case TSUNAMI -> MoreSpells.tsunami(player, power, now);
            case BLIZZARD -> MoreSpells.blizzard(player, power, now);
            case VINE -> MoreSpells.vine(player, power, now);
            case MIRROR -> MoreSpells.mirror(player, power, now);
            case MAGNET -> MoreSpells.magnet(player, power, now);
            case SANCTUARY -> MoreSpells.sanctuary(player, power, now);
            case SOULS -> {
                return MoreSpells.souls(player, power, now);
            }
            case MINE -> MoreSpells.mine(player, power, now);
            case BLADE -> MoreSpells.blade(player, power, now);
            case COLLAPSE -> MoreSpells.collapse(player, power, now);
            case EARTH_HAND -> {
                return EarthHand.cast(player, power, now);
            }
            case DASH -> Abilities.dash(player, power);
            case SPIKES -> Abilities.spikes(player, power);
            case CHAIN -> {
                return Abilities.chain(player, power);
            }
            case INVISIBILITY -> Abilities.invisibility(player, power);
            case GUARDIAN -> {
                return Abilities.guardian(player, power, now);
            }
            case SWAP -> {
                return Abilities.swap(player);
            }
            case DRAIN -> {
                return Abilities.drain(player, power);
            }
            case ROOTS -> {
                return Abilities.roots(player, power);
            }
            case POISON -> Abilities.poison(player, power);
            case DOME -> Abilities.dome(player, power, now);
            case HILL -> Terrain.hill(player, power);
            case PIT -> Terrain.pit(player, power);
            case DRILL -> Terrain.drill(player, power);
            case BRIDGE -> Terrain.bridge(player, power);
            case FLATTEN -> Terrain.flatten(player);
            case QUAKE -> Terrain.quake(player, power);
            case STARFALL -> Abilities.starfall(player, power, now);
            case TORNADO -> Abilities.tornado(player, power, now);
            case GRAVITY -> Abilities.gravity(player, power);
        }
        return true;
    }

    private static void refund(ServerPlayerEntity player, float cost) {
        Mana mana = MANA.get(player.getUuid());
        MANA.put(player.getUuid(), new Mana(mana.value() + cost, mana.tick()));
    }

    static void forget(Entity entity) {
        WET.remove(entity.getUuid());
        FROZEN.remove(entity.getUuid());
    }

    private static void burn(ServerPlayerEntity caster, LivingEntity target, float amount, long now) {
        if (isActive(WET, target, now)) {
            amount += 5;
            WET.remove(target.getUuid());
            spawn(caster.getServerWorld(), ParticleTypes.CLOUD, target.getPos().add(0, 1, 0), 50, 0.6);
            combo(caster, "Пар");
        } else {
            target.setOnFireFor(5);
        }
        FROZEN.remove(target.getUuid());
        target.setFrozenTicks(0);
        damage(caster, target, amount);
    }

    static void damage(ServerPlayerEntity caster, LivingEntity target, float amount) {
        // сброс неуязвимости, чтобы комбо проходили сразу
        if (element != null) {
            element.apply(target, caster.getServer().getOverworld().getTime());
            if (element == Element.LIGHTNING) amount += 4;
            spawn((ServerWorld) target.getWorld(), element.particle(), target.getPos().add(0, 1, 0), 30, 0.5);
        }
        spawn((ServerWorld) target.getWorld(), ParticleTypes.ENCHANTED_HIT, target.getPos().add(0, 1, 0), 12, 0.4);
        target.timeUntilRegen = 0;
        target.damage(caster.getDamageSources().indirectMagic(caster, caster), amount);
    }

    private static boolean isActive(Map<UUID, Long> map, Entity target, long now) {
        return map.getOrDefault(target.getUuid(), 0L) > now;
    }

    private static void combo(ServerPlayerEntity caster, String name) {
        caster.sendMessage(Text.literal("§d§lКомбо: " + name + "!"), true);
    }

    static void push(LivingEntity target, Vec3d direction, double strength) {
        Vec3d flat = new Vec3d(direction.x, 0, direction.z).normalize();
        target.addVelocity(flat.x * strength, 0.3 + strength * 0.15, flat.z * strength);
        target.velocityModified = true;
    }

    static List<LivingEntity> around(ServerPlayerEntity player, Vec3d center, double radius) {
        return player.getServerWorld().getEntitiesByClass(LivingEntity.class,
                Box.of(center, radius * 2, radius * 2, radius * 2),
                e -> e != player && e.isAlive() && !e.isSpectator()
                        && e.getBoundingBox().getCenter().distanceTo(center) <= radius);
    }

    /** Луч из глаз: рисует частицы и возвращает первое существо на пути. */
    static LivingEntity beam(ServerPlayerEntity player, double range, ParticleEffect particle,
                                     SoundEvent sound) {
        play(player, sound);
        Vec3d start = player.getEyePos();
        Vec3d end = player.raycast(range, 1.0F, false).getPos();
        EntityHitResult hit = ProjectileUtil.raycast(player, start, end,
                new Box(start, end).expand(1.0),
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator(),
                start.squaredDistanceTo(end));
        Vec3d stop = hit != null ? hit.getEntity().getBoundingBox().getCenter() : end;
        focus = stop;
        Vec3d step = stop.subtract(start);
        int points = (int) (step.length() * 2);
        for (int i = 2; i <= points; i++) {
            spawn(player.getServerWorld(), particle, start.add(step.multiply((double) i / points)), 3, 0.08);
        }
        return hit != null ? (LivingEntity) hit.getEntity() : null;
    }

    static void spawn(ServerWorld world, ParticleEffect particle, Vec3d pos, int count, double spread) {
        if (element != null && particle != element.particle() && count > 1) {
            world.spawnParticles(element.particle(), pos.x, pos.y, pos.z, Math.max(1, count / 3),
                    spread, spread, spread, 0.02);
        }
        world.spawnParticles(particle, pos.x, pos.y, pos.z, count, spread, spread, spread, 0.02);
    }

    static void play(ServerPlayerEntity player, SoundEvent sound) {
        if (sound == null) return;
        World world = player.getWorld();
        world.playSound(null, player.getX(), player.getY(), player.getZ(), sound, SoundCategory.PLAYERS, 1.0F, 1.0F);
    }

    private SpellCaster() {}
}
