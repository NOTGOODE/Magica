package com.notgoode.magica;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;

/** Стихии: свои частицы, блоки для эффектов и то, что происходит с целью. */
public enum Element {
    FIRE("Огонь", "fire_magic"), WATER("Вода", "water_magic"), AIR("Воздух", "air_magic"),
    EARTH("Земля", "earth_magic"), LIGHTNING("Молния", "lightning_magic"), ICE("Лёд", "ice_magic"),
    SHADOW("Тьма", "shadow_magic"), MAGMA("Магма", "magma_magic"), NATURE("Природа", "nature_magic"),
    LIGHT("Свет", "light_magic");

    public final String title;
    public final String blockName;

    Element(String title, String blockName) {
        this.title = title;
        this.blockName = blockName;
    }

    public ParticleEffect particle() {
        return switch (this) {
            case FIRE -> ParticleTypes.FLAME;
            case WATER -> ParticleTypes.SPLASH;
            case AIR -> ParticleTypes.CLOUD;
            case EARTH -> ParticleTypes.COMPOSTER;
            case LIGHTNING -> ParticleTypes.ELECTRIC_SPARK;
            case ICE -> ParticleTypes.SNOWFLAKE;
            case SHADOW -> ParticleTypes.SQUID_INK;
            case MAGMA -> ParticleTypes.LAVA;
            case NATURE -> ParticleTypes.SPORE_BLOSSOM_AIR;
            case LIGHT -> ParticleTypes.END_ROD;
        };
    }

    void apply(LivingEntity target, long now) {
        switch (this) {
            case FIRE -> target.setOnFireFor(4);
            case WATER -> {
                target.extinguish();
                SpellCaster.soak(target, now + 200);
                target.setAir(Math.max(-19, target.getAir() - 100));
            }
            case AIR -> {
                target.addVelocity(0, 0.45, 0);
                target.velocityModified = true;
            }
            case EARTH -> target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 80, 3));
            case LIGHTNING -> target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 80, 0));
            case ICE -> SpellCaster.freeze(target, 80, now);
            case SHADOW -> {
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 100, 0));
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.WITHER, 60, 0));
            }
            case MAGMA -> {
                target.setOnFireFor(6);
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 40, 1));
            }
            case NATURE -> {
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 60, 2));
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.POISON, 60, 0));
            }
            case LIGHT -> {
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, 60, 0));
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 100, 0));
            }
        }
    }
}
