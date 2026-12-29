package cobblecrown.dungeon;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Someone the Builders left in a trial. Each waits for one player, and gives way when that player wins a battle. */
public final class Keeper extends PathfinderMob {
    private static final EntityDataAccessor<String> TYPE =
            SynchedEntityData.defineId(Keeper.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> WARDEN =
            SynchedEntityData.defineId(Keeper.class, EntityDataSerializers.BOOLEAN);
    /** Which of the trial's keepers it is. */
    private static final EntityDataAccessor<Integer> INDEX =
            SynchedEntityData.defineId(Keeper.class, EntityDataSerializers.INT);
    /** The player it waits for. */
    UUID owner;

    boolean greeted;

    public Keeper(EntityType<? extends Keeper> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.MOVEMENT_SPEED, 0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(TYPE, "normal");
        builder.define(WARDEN, false);
        builder.define(INDEX, 0);
    }

    // ---- Wardens are large ----
    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        return warden() ? EntityDimensions.scalable(2, 4).withEyeHeight(3.2F) : super.getDefaultDimensions(pose);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (WARDEN.equals(key)) refreshDimensions();
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return warden() ? getBoundingBox().inflate(3) : super.getBoundingBoxForCulling();
    }

    void become(String type, boolean warden, int index, UUID owner) {
        entityData.set(TYPE, type);
        entityData.set(WARDEN, warden);
        entityData.set(INDEX, index);
        this.owner = owner;
    }

    public String look() {
        return entityData.get(TYPE);
    }

    public boolean warden() {
        return entityData.get(WARDEN);
    }

    public int index() {
        return entityData.get(INDEX);
    }

    public UUID owner() {
        return owner;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide() || owner == null) return;
        Player player = level().getPlayerByUUID(owner);
        if (player == null || distanceToSqr(player) > 400) return;
        getLookControl().setLookAt(player, 30, 30);
        // Its whole body turns too, like a statue that follows you.
        double dx = player.getX() - getX(), dz = player.getZ() - getZ();
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90;
        setYRot(Mth.approachDegrees(getYRot(), yaw, 4));
        yBodyRot = getYRot();
        if (!greeted && player instanceof ServerPlayer one && distanceToSqr(player) < 100 && hasLineOfSight(player)) {
            greeted = true;
            Trials.greet(one, this);
        }
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer one) Trials.challenge(one, this);
        return InteractionResult.sidedSuccess(level().isClientSide());
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean shouldShowName() {
        return hasCustomName();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("look", look());
        tag.putBoolean("warden", warden());
        tag.putInt("index", index());
        tag.putBoolean("greeted", greeted);
        if (owner != null) tag.putUUID("owner", owner);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("look")) entityData.set(TYPE, tag.getString("look"));
        entityData.set(WARDEN, tag.getBoolean("warden"));
        entityData.set(INDEX, tag.getInt("index"));
        greeted = tag.getBoolean("greeted");
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
    }
}
