package cobblecrown.dungeon;

import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** What a hit by a monster of each type does on top of its damage. */
final class Powers {
    private static final List<String> ALL =
            List.of("fire", "water", "grass", "electric", "ice", "poison", "ground", "flying", "psychic", "dark");

    private Powers() {}

    static void hit(Creature by, LivingEntity target) {
        if (by.level() instanceof ServerLevel level)
            hit(level, by, target, by.info().type());
    }

    private static void hit(ServerLevel level, Creature by, LivingEntity target, String type) {
        by.combo++;
        boolean strong = by.role() == Creature.Role.BRUTE;
        int longer = strong ? 2 : 1;
        switch (type) {
            // The hearth gives the others courage.
            case "normal" -> others(level, by, one -> give(one, MobEffects.DAMAGE_BOOST, 80, 0));
            case "fire" -> target.igniteForSeconds(3 * longer);
            // Drags them closer.
            case "water" -> {
                target.clearFire();
                push(
                        target,
                        by.position()
                                .subtract(target.position())
                                .normalize()
                                .scale(0.55)
                                .add(0, 0.15, 0));
                give(target, MobEffects.DIG_SLOWDOWN, 80, 0);
            }
            case "grass" -> {
                give(target, MobEffects.MOVEMENT_SLOWDOWN, 25 * longer, 3);
                by.heal(2);
                level.sendParticles(
                        ParticleTypes.HAPPY_VILLAGER,
                        target.getX(),
                        target.getY() + 0.2,
                        target.getZ(),
                        8,
                        0.4,
                        0.1,
                        0.4,
                        0);
            }
            // Jumps on to everyone who stands close.
            case "electric" ->
                level.getEntitiesOfClass(
                                Player.class,
                                target.getBoundingBox().inflate(5),
                                p -> p != target && p.isAlive() && !p.isSpectator() && !p.isCreative())
                        .forEach(p -> {
                            p.hurt(
                                    by.damageSources().indirectMagic(by, by),
                                    (float) by.getAttributeValue(Attributes.ATTACK_DAMAGE) / 2);
                            Vec3 from = target.getEyePosition(),
                                    way = p.getEyePosition().subtract(from);
                            for (int i = 0; i <= 8; i++)
                                level.sendParticles(
                                        ParticleTypes.ELECTRIC_SPARK,
                                        from.x + way.x * i / 8,
                                        from.y + way.y * i / 8,
                                        from.z + way.z * i / 8,
                                        2,
                                        0.05,
                                        0.05,
                                        0.05,
                                        0);
                        });
            case "ice" -> {
                target.setTicksFrozen(
                        Math.min(target.getTicksRequiredToFreeze() + 60, target.getTicksFrozen() + 90 * longer));
                give(target, MobEffects.MOVEMENT_SLOWDOWN, 50 * longer, 1);
            }
            // Every third hit in a row throws them back.
            case "fighting" -> {
                if (by.combo % 3 == 0) {
                    push(
                            target,
                            target.position()
                                    .subtract(by.position())
                                    .normalize()
                                    .scale(1.1)
                                    .add(0, 0.35, 0));
                    level.playSound(
                            null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.HOSTILE, 1, 0.7F);
                }
            }
            case "poison" -> give(target, MobEffects.POISON, 60 * longer, strong ? 1 : 0);
            case "ground" -> push(target, new Vec3(0, strong ? 0.75 : 0.5, 0));
            case "flying" ->
                push(
                        target,
                        target.position()
                                .subtract(by.position())
                                .normalize()
                                .scale(strong ? 1.3 : 0.8)
                                .add(0, 0.25, 0));
            case "psychic" -> give(target, MobEffects.LEVITATION, 20 * longer, 0);
            // One bite calls the rest.
            case "bug" -> {
                give(target, MobEffects.WEAKNESS, 60, 0);
                others(level, by, one -> give(one, MobEffects.MOVEMENT_SPEED, 80, 0));
            }
            case "rock" -> {
                if (target instanceof Player player && player.isBlocking()) player.disableShield();
                give(by, MobEffects.DAMAGE_RESISTANCE, 60, 0);
            }
            case "ghost" -> {
                give(target, MobEffects.DIG_SLOWDOWN, 60, 0);
                by.heal(2);
            }
            // Its breath stays on the ground for a while.
            case "dragon" -> {
                AreaEffectCloud cloud = new AreaEffectCloud(level, target.getX(), target.getY(), target.getZ());
                cloud.setOwner(by);
                cloud.setParticle(ParticleTypes.DRAGON_BREATH);
                cloud.setRadius(strong ? 2.5F : 1.6F);
                cloud.setDuration(50);
                cloud.setWaitTime(10);
                cloud.addEffect(new MobEffectInstance(MobEffects.WITHER, 40));
                level.addFreshEntity(cloud);
            }
            case "dark" -> give(target, MobEffects.DARKNESS, 80, 0);
            // Steel pushes back whoever hits it, see Creature.
            case "steel" -> give(by, MobEffects.DAMAGE_RESISTANCE, 40, 0);
            case "fairy" -> {
                give(target, MobEffects.WEAKNESS, 60, 0);
                others(level, by, one -> one.heal(3));
                level.sendParticles(ParticleTypes.HEART, by.getX(), by.getY(1), by.getZ(), 3, 0.4, 0.2, 0.4, 0);
            }
            case "masters" -> hit(level, by, target, ALL.get(by.getRandom().nextInt(ALL.size())));
            default -> {}
        }
    }

    private static void others(ServerLevel level, Creature by, Consumer<Creature> what) {
        level.getEntitiesOfClass(Creature.class, by.getBoundingBox().inflate(8)).forEach(what);
    }

    private static void give(LivingEntity target, Holder<MobEffect> effect, int ticks, int strength) {
        target.addEffect(new MobEffectInstance(effect, ticks, strength));
    }

    private static void push(LivingEntity target, Vec3 way) {
        double left = 1 - target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE);
        target.push(way.x * left, way.y * left, way.z * left);
        // Players move on their own computer and have to be told.
        target.hurtMarked = true;
    }
}
