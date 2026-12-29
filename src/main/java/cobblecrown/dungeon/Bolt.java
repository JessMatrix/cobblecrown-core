package cobblecrown.dungeon;

import cobblecrown.Content;
import java.util.Map;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Vector3f;

/** What the casters among the monsters throw. It is only seen as a trail in the colour of its type. */
public final class Bolt extends ThrowableProjectile {
    private static final EntityDataAccessor<String> TYPE =
            SynchedEntityData.defineId(Bolt.class, EntityDataSerializers.STRING);
    private static final Map<String, Integer> COLOURS = Map.ofEntries(
            Map.entry("normal", 0xFFBE5A),
            Map.entry("fire", 0xFF7820),
            Map.entry("water", 0x4AB4FF),
            Map.entry("grass", 0x8CE650),
            Map.entry("electric", 0xFFF050),
            Map.entry("ice", 0xAAF0FF),
            Map.entry("fighting", 0xFF6446),
            Map.entry("poison", 0xB450DC),
            Map.entry("ground", 0xDCAA5A),
            Map.entry("flying", 0xD2E6FF),
            Map.entry("psychic", 0xFF6EDC),
            Map.entry("bug", 0xC8E646),
            Map.entry("rock", 0xAA9678),
            Map.entry("ghost", 0x9678FF),
            Map.entry("dragon", 0x6478FF),
            Map.entry("dark", 0xB42846),
            Map.entry("steel", 0xB4DCF0),
            Map.entry("fairy", 0xFFB4EB),
            Map.entry("masters", 0xFFD75F));

    public Bolt(EntityType<? extends Bolt> type, Level level) {
        super(type, level);
    }

    Bolt(Creature by, String type) {
        super(Content.BOLT.get(), by, by.level());
        entityData.set(TYPE, type);
    }

    static DustParticleOptions dust(String type, float size) {
        int c = COLOURS.getOrDefault(type, 0xFFFFFF);
        return new DustParticleOptions(
                new Vector3f((c >> 16 & 255) / 255F, (c >> 8 & 255) / 255F, (c & 255) / 255F), size);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(TYPE, "normal");
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            DustParticleOptions dust = dust(entityData.get(TYPE), 1.7F);
            for (int i = 0; i < 3; i++)
                level().addAlwaysVisibleParticle(
                                dust,
                                xo + (getX() - xo) * i / 3,
                                yo + (getY() - yo) * i / 3 + 0.12,
                                zo + (getZ() - zo) * i / 3,
                                0,
                                0,
                                0);
        } else if (tickCount > 80) discard();
    }

    @Override
    protected double getDefaultGravity() {
        return 0;
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        return super.canHitEntity(target)
                && !(target instanceof Creature)
                && !(target instanceof Keeper)
                && target != getOwner();
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        super.onHitEntity(hit);
        if (!(getOwner() instanceof Creature by) || !(hit.getEntity() instanceof LivingEntity target)) return;
        if (target.hurt(
                damageSources().mobProjectile(this, by), (float) by.getAttributeValue(Attributes.ATTACK_DAMAGE)))
            Powers.hit(by, target);
    }

    @Override
    protected void onHit(HitResult hit) {
        super.onHit(hit);
        if (!(level() instanceof ServerLevel level)) return;
        level.sendParticles(dust(entityData.get(TYPE), 1.7F), getX(), getY(), getZ(), 14, 0.25, 0.25, 0.25, 0);
        discard();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("look", entityData.get(TYPE));
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(TYPE, tag.getString("look"));
    }
}
