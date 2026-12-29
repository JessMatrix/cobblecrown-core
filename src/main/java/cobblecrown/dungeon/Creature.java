package cobblecrown.dungeon;

import cobblecrown.Config;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LeapAtTargetGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RangedAttackGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The monsters of the trials: five for each type. */
public final class Creature extends Monster implements RangedAttackMob {
    /** BRUTE leads the last wave, STALKER is fast, CASTER shoots, SWARM is small and FLYER flies. */
    public enum Role {
        BRUTE,
        STALKER,
        CASTER,
        SWARM,
        FLYER
    }

    public record Info(String key, String type, Role role, float width, float height) {}

    public static final Map<String, Info> ROSTER = roster();

    private static Map<String, Info> roster() {
        try (var in = Creature.class.getResourceAsStream("/creatures.json");
                var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            Map<String, Info> all = new LinkedHashMap<>();
            JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(e -> {
                JsonObject o = e.getValue().getAsJsonObject();
                all.put(
                        e.getKey(),
                        new Info(
                                e.getKey(),
                                o.get("type").getAsString(),
                                Role.valueOf(o.get("role").getAsString().toUpperCase(Locale.ROOT)),
                                o.get("width").getAsFloat(),
                                o.get("height").getAsFloat()));
            });
            return all;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** How many hits it has landed, for the powers that grow. */
    int combo;

    private int slam = 60, unseen;

    public Creature(EntityType<? extends Creature> type, Level level) {
        super(type, level);
        xpReward = role() == Role.BRUTE ? 12 : role() == Role.SWARM ? 2 : 5;
        if (role() == Role.FLYER) moveControl = new FlyingMoveControl(this, 20, true);
    }

    /** Also needed while Mob's own constructor runs, so it is not a field. */
    public Info info() {
        return ROSTER.get(BuiltInRegistries.ENTITY_TYPE.getKey(getType()).getPath());
    }

    public Role role() {
        return info().role();
    }

    public static AttributeSupplier.Builder attributes(Info info) {
        Role role = info.role();
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.ATTACK_DAMAGE, 4)
                .add(Attributes.FOLLOW_RANGE, 48)
                .add(
                        Attributes.MOVEMENT_SPEED,
                        switch (role) {
                            case BRUTE -> 0.24;
                            case STALKER -> 0.33;
                            case CASTER -> 0.25;
                            case SWARM -> 0.3;
                            case FLYER -> 0.3;
                        })
                .add(Attributes.FLYING_SPEED, 0.55)
                .add(Attributes.STEP_HEIGHT, role == Role.SWARM ? 0.6 : 1.1)
                .add(
                        Attributes.ARMOR,
                        info.type().equals("steel") ? 10 : info.type().equals("rock") ? 6 : role == Role.BRUTE ? 4 : 0)
                .add(Attributes.ATTACK_KNOCKBACK, info.type().equals("fighting") ? 1 : 0)
                .add(
                        Attributes.KNOCKBACK_RESISTANCE,
                        role == Role.BRUTE ? 0.8 : info.type().equals("rock") ? 0.5 : 0);
    }

    /** Health and damage from the settings, more of both the higher the dungeon's level is. */
    void strengthen(int level) {
        String role = role().name().toLowerCase(Locale.ROOT);
        double more = Math.clamp((level - 16) / 84.0, 0, 1);
        getAttribute(Attributes.MAX_HEALTH)
                .setBaseValue(Config.DungeonOptions.creatureHealth.getOrDefault(role, 20.0)
                        * (1 + more * Config.DungeonOptions.creatureHealthAtHundred));
        getAttribute(Attributes.ATTACK_DAMAGE)
                .setBaseValue(Config.DungeonOptions.creatureDamage.getOrDefault(role, 4.0)
                        * (1 + more * Config.DungeonOptions.creatureDamageAtHundred));
        setHealth(getMaxHealth());
    }

    @Override
    public SpawnGroupData finalizeSpawn(
            ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, SpawnGroupData data) {
        strengthen(0);
        return super.finalizeSpawn(level, difficulty, reason, data);
    }

    // ---- What it does ----
    @Override
    protected void registerGoals() {
        Role role = role();
        goalSelector.addGoal(0, new FloatGoal(this));
        if (role == Role.STALKER) goalSelector.addGoal(2, new LeapAtTargetGoal(this, 0.42F));
        if (role == Role.CASTER) goalSelector.addGoal(3, new RangedAttackGoal(this, 1, 40, 60, 14));
        else goalSelector.addGoal(3, new MeleeAttackGoal(this, role == Role.SWARM ? 1.15 : 1, true));
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.7));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 10));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this, Creature.class));
        // They know where the players are, so nobody has to look for them.
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, false, false, null) {
            {
                targetConditions.ignoreLineOfSight();
            }
        });
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        if (role() != Role.FLYER) return super.createNavigation(level);
        FlyingPathNavigation fly = new FlyingPathNavigation(this, level);
        fly.setCanOpenDoors(false);
        fly.setCanFloat(true);
        return fly;
    }

    @Override
    public void performRangedAttack(LivingEntity target, float power) {
        Bolt bolt = new Bolt(this, info().type());
        Vec3 way = target.getEyePosition().subtract(0, 0.4, 0).subtract(bolt.position());
        bolt.shoot(way.x, way.y, way.z, 0.85F, 3);
        level().addFreshEntity(bolt);
        swing(InteractionHand.MAIN_HAND);
        playSound(SoundEvents.ILLUSIONER_CAST_SPELL, 0.8F, 1.3F);
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof LivingEntity living) Powers.hit(this, living);
        return hit;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        LivingEntity target = getTarget();
        if (role() == Role.BRUTE) {
            if (slam > 0) slam--;
            else if (target != null && onGround() && distanceToSqr(target) < 16) slam();
        }
        if (!info().type().equals("ghost") || target == null) return;
        // Ghosts go straight through the rock when they cannot see anybody.
        boolean stuck = !level().noCollision(this, getBoundingBox().deflate(0.05));
        unseen = hasLineOfSight(target) ? 0 : unseen + 1;
        noPhysics = unseen > 40 || noPhysics && stuck;
        if (noPhysics) {
            getNavigation().stop();
            setDeltaMovement(target.position()
                    .add(0, 0.3, 0)
                    .subtract(position())
                    .normalize()
                    .scale(0.22));
            if (tickCount % 4 == 0)
                ((ServerLevel) level())
                        .sendParticles(ParticleTypes.SOUL, getX(), getY(0.5), getZ(), 1, 0.2, 0.3, 0.2, 0.01);
        }
    }

    /** Hits everyone around it at once. */
    private void slam() {
        slam = 140 + random.nextInt(80);
        ServerLevel level = (ServerLevel) level();
        level.sendParticles(Bolt.dust(info().type(), 2.2F), getX(), getY() + 0.3, getZ(), 60, 1.8, 0.2, 1.8, 0);
        playSound(SoundEvents.GENERIC_EXPLODE.value(), 0.7F, 0.7F);
        swing(InteractionHand.MAIN_HAND);
        for (LivingEntity one : level.getEntitiesOfClass(
                LivingEntity.class,
                new AABB(blockPosition()).inflate(3.5, 1.5, 3.5),
                e -> e instanceof Player && e.isAlive() && hasLineOfSight(e)))
            if (one.hurt(damageSources().mobAttack(this), (float) getAttributeValue(Attributes.ATTACK_DAMAGE) * 0.7F)) {
                one.push((one.getX() - getX()) * 0.25, 0.35, (one.getZ() - getZ()) * 0.25);
                one.hurtMarked = true;
                Powers.hit(this, one);
            }
    }

    // ---- What does not hurt it ----
    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        // Steel gives a little of it back.
        if (hurt
                && info().type().equals("steel")
                && source.getDirectEntity() instanceof Player player
                && !source.is(DamageTypes.THORNS)) player.hurt(damageSources().thorns(this), 1);
        return hurt;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return super.isInvulnerableTo(source)
                || source.is(DamageTypes.IN_WALL)
                || source.is(DamageTypes.CACTUS)
                || source.is(DamageTypes.SWEET_BERRY_BUSH)
                || source.getEntity() instanceof Creature
                || info().type().equals("electric") && source.is(DamageTypeTags.IS_LIGHTNING)
                || info().type().equals("ice") && source.is(DamageTypeTags.IS_FREEZING);
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        return !(info().type().equals("poison") && effect.is(MobEffects.POISON))
                && !(info().type().equals("dragon") && effect.is(MobEffects.WITHER))
                && super.canBeAffected(effect);
    }

    @Override
    public boolean isAlliedTo(Entity other) {
        return other instanceof Creature || super.isAlliedTo(other);
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return role() != Role.FLYER && role() != Role.STALKER && super.causeFallDamage(distance, multiplier, source);
    }

    @Override
    protected void checkFallDamage(double y, boolean ground, BlockState state, BlockPos pos) {
        if (role() != Role.FLYER) super.checkFallDamage(y, ground, state, pos);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(1);
    }

    // ---- Sounds, borrowed and made higher or lower ----
    @Override
    protected SoundEvent getAmbientSound() {
        return switch (info().type()) {
            case "fire" -> SoundEvents.BLAZE_AMBIENT;
            case "water" -> SoundEvents.DROWNED_AMBIENT;
            case "grass", "fairy" -> SoundEvents.ALLAY_AMBIENT_WITHOUT_ITEM;
            case "electric", "flying" -> SoundEvents.BREEZE_IDLE_GROUND;
            case "ice" -> SoundEvents.STRAY_AMBIENT;
            case "poison", "bug" -> SoundEvents.SPIDER_AMBIENT;
            case "psychic", "masters" -> SoundEvents.ILLUSIONER_AMBIENT;
            case "ghost" -> SoundEvents.VEX_AMBIENT;
            case "dragon", "dark" -> SoundEvents.RAVAGER_AMBIENT;
            default -> SoundEvents.HOGLIN_AMBIENT;
        };
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return switch (info().type()) {
            case "rock", "ground" -> SoundEvents.STONE_HIT;
            case "steel", "electric" -> SoundEvents.IRON_GOLEM_HURT;
            case "ice" -> SoundEvents.GLASS_HIT;
            case "ghost", "fairy", "psychic" -> SoundEvents.VEX_HURT;
            case "bug", "poison" -> SoundEvents.SPIDER_HURT;
            default -> SoundEvents.HOGLIN_HURT;
        };
    }

    @Override
    protected SoundEvent getDeathSound() {
        return switch (info().type()) {
            case "rock", "ground" -> SoundEvents.DECORATED_POT_SHATTER;
            case "steel", "electric" -> SoundEvents.IRON_GOLEM_DEATH;
            case "ice" -> SoundEvents.GLASS_BREAK;
            case "ghost", "fairy", "psychic" -> SoundEvents.VEX_DEATH;
            case "bug", "poison" -> SoundEvents.SPIDER_DEATH;
            default -> SoundEvents.HOGLIN_DEATH;
        };
    }

    @Override
    public float getVoicePitch() {
        return switch (role()) {
                    case BRUTE -> 0.6F;
                    case SWARM -> 1.6F;
                    case FLYER -> 1.4F;
                    default -> 1;
                }
                + (random.nextFloat() - 0.5F) * 0.15F;
    }

    @Override
    protected float getSoundVolume() {
        return 0.6F;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("combo", combo);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        combo = Mth.clamp(tag.getInt("combo"), 0, 100);
    }
}
