package com.notgoode.magica;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.block.Blocks;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Вся серверная логика: мана, заклинания и комбо между стихиями. */
public final class SpellCaster {
    private static final int MAX_MANA = 100;
    private static final float MANA_PER_TICK = 0.25F;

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
            Abilities.stopAll();
            WALLS.keySet().forEach(SpellCaster::removeWall);
            WALLS.clear();
            MANA.clear();
            COOLDOWN.clear();
            WET.clear();
            FROZEN.clear();
        });
    }

    private static void removeWall(WallBlock block) {
        if (block.world().getBlockState(block.pos()).isOf(Blocks.COBBLESTONE)) {
            block.world().setBlockState(block.pos(), Blocks.AIR.getDefaultState());
        }
    }

    public static void cast(ServerPlayerEntity player, String word, boolean shout) {
        if (!player.isAlive() || player.isSpectator()) return;
        String name = CustomSpells.normalize(word);
        Spell single = Spell.byWord(name);
        List<Spell> actions = single != null ? List.of(single)
                : CustomSpells.parse(SpellStorage.get(player.getServer()).of(player.getUuid())).get(name);
        if (actions == null) return;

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

        Mana stored = MANA.getOrDefault(player.getUuid(), new Mana(MAX_MANA, now));
        float mana = Math.min(MAX_MANA, stored.value() + (now - stored.tick()) * MANA_PER_TICK);
        // даже самая дорогая связка должна помещаться в полную шкалу
        float cost = player.isCreative() ? 0 : Math.min(MAX_MANA,
                actions.stream().mapToInt(s -> s.mana).sum() * (shout ? 1.3F : 1.0F));
        if (mana < cost) {
            player.sendMessage(Text.literal("Не хватает маны: " + (int) mana + "/" + (int) Math.ceil(cost)), true);
            return;
        }
        MANA.put(player.getUuid(), new Mana(mana - cost, now));
        COOLDOWN.put(player.getUuid(), now + 20L * (actions.size() == 1 ? 1 : 3));
        player.sendMessage(Text.literal((shout ? "§6" + name.toUpperCase() + "!" : "§b" + name)
                + " §7| мана " + (int) (mana - cost)), true);

        boolean worked = false;
        for (Spell spell : actions) {
            worked |= perform(player, spell, shout ? 1.5F : 1.0F, now);
        }
        if (!worked) refund(player, cost);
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
                            world.setBlockState(pos, Blocks.COBBLESTONE.getDefaultState());
                            WALLS.put(new WallBlock(world, pos.toImmutable()), now + (long) (200 * power));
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
        Vec3d step = stop.subtract(start);
        int points = (int) (step.length() * 2);
        for (int i = 2; i <= points; i++) {
            spawn(player.getServerWorld(), particle, start.add(step.multiply((double) i / points)), 3, 0.08);
        }
        return hit != null ? (LivingEntity) hit.getEntity() : null;
    }

    static void spawn(ServerWorld world, ParticleEffect particle, Vec3d pos, int count, double spread) {
        world.spawnParticles(particle, pos.x, pos.y, pos.z, count, spread, spread, spread, 0.02);
    }

    static void play(ServerPlayerEntity player, SoundEvent sound) {
        World world = player.getWorld();
        world.playSound(null, player.getX(), player.getY(), player.getZ(), sound, SoundCategory.PLAYERS, 1.0F, 1.0F);
    }

    private SpellCaster() {}
}
