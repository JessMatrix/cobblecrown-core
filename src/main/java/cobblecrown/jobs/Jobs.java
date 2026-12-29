package cobblecrown.jobs;

import cobblecrown.Config;
import cobblecrown.Config.JobOptions;
import cobblecrown.Content;
import cobblecrown.FarmData;
import cobblecrown.farm.Crops;
import com.cobblemon.mod.common.CobblemonMemories;
import com.cobblemon.mod.common.api.pokemon.stats.Stats;
import com.cobblemon.mod.common.block.entity.BerryBlockEntity;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Jobs for pastured Pokemon near a Poke Chest. See jobs.json for which type does what.
 * Dual types do the first job in the job order that has work right now, and ranch only if they have no job here.
 * Speed depends on the level and on the IV and EV of the job's stat.
 */
public final class Jobs {
    enum Kind {
        CROP,
        STEM,
        ORE,
        BURNER,
        ACCUMULATOR,
        DEPOT
    }

    /** Something to work on, found by a chest's scan. */
    static final class Target {
        final Kind kind;
        final BlockPos pos;
        boolean ripe, thirsty;

        Target(Kind kind, BlockPos pos) {
            this.kind = kind;
            this.pos = pos;
        }
    }

    /** What lay on a depot, and since when. */
    record Settling(ItemStack stack, long since) {}

    private record Route(List<BlockPos> from, List<BlockPos> to) {}

    private record Found(IItemHandler handler, int slot) {}

    private record Picks(Level level, Map<BlockPos, Boolean> points) {}

    /** A walk to one block. Each job remembers its own, so trying one job does not reset another's. */
    private static final class Trip {
        BlockPos target, workSpot;
        long since, workSince;
        int skip;
    }

    /** A Pokemon at work. Not saved: losing it on a restart just makes the Pokemon start its current trip again. */
    private static final class Worker {
        final GlobalPos hub;
        long seen;
        String name = "", job = "", note = "";
        double speed;
        /** Only waiting, so another job may run and it does not get hungry. */
        boolean idle;

        Trip trip = new Trip();
        final Map<String, Trip> trips = new HashMap<>();
        /** Blocks that could not be reached, and until when to leave them alone. */
        final Map<BlockPos, Long> bad = new HashMap<>();
        // Carriers
        Route route;
        int slot = -1, turn;
        BlockPos depot;
        // Guards
        final List<Integer> loot = new ArrayList<>();
        final Map<Integer, Long> badFoes = new HashMap<>();
        int foe = -1;
        long foeSince;
        // Earliest time of the next action
        long waterAt, harvestAt, heatAt;

        Worker(GlobalPos hub) {
            this.hub = hub;
        }

        boolean handsFull() {
            return slot >= 0 || !loot.isEmpty();
        }
    }

    /** One Pokemon's turn. */
    private static final class Turn {
        PokeChestBlockEntity chest;
        ServerLevel level;
        BlockPos home;
        PokemonEntity entity;
        Pokemon pokemon;
        UUID id;
        Worker worker;
        long now;
        List<Entity> around;
        double score, speed;
    }

    private static final Map<UUID, Worker> workers = new HashMap<>();
    /** Guards on duty, and the game time until which nothing can hurt them. */
    private static final Map<UUID, Long> guards = new HashMap<>();
    /** Blocks a player has chosen with the whistle. True: take from it. */
    private static final Map<UUID, Picks> picks = new HashMap<>();
    /** While a guard hits a mob, that mob's drops go here instead of on the ground. */
    private static Entity victim;

    private static List<ItemStack> victimDrops;

    private Jobs() {}

    // ---- Scanning ----
    private static Kind kindOf(BlockState state) {
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        if (state.is(AllBlocks.DEPOT.get())) return Kind.DEPOT;
        if (state.is(AllBlocks.BLAZE_BURNER.get())) return Kind.BURNER;
        if (id.equals("createaddition:modular_accumulator")) return Kind.ACCUMULATOR;
        // Straight from the config, so harvesting works even with watering turned off.
        if (Config.CropOptions.crops.contains(id)) return Kind.CROP;
        if (state.is(Blocks.ATTACHED_MELON_STEM) || state.is(Blocks.ATTACHED_PUMPKIN_STEM)) return Kind.STEM;
        if (id.endsWith("_ore") || state.is(Blocks.ANCIENT_DEBRIS)) return Kind.ORE;
        return null;
    }

    // Scans one layer per second, so it stays cheap.
    private static void scanLayer(ServerLevel level, PokeChestBlockEntity chest) {
        int height = JobOptions.rangeVertical * 2 + 1;
        // The range can shrink when the configs are reloaded.
        chest.layers.keySet().removeIf(layer -> layer >= height);
        if (chest.layer >= height) chest.layer = 0;
        BlockPos middle = chest.getBlockPos().above(chest.layer - JobOptions.rangeVertical);
        List<Target> found = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                middle.offset(-JobOptions.range, 0, -JobOptions.range),
                middle.offset(JobOptions.range, 0, JobOptions.range))) {
            if (!level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;
            Kind kind = kindOf(state);
            if (kind == null) continue;
            Target target = new Target(kind, pos.immutable());
            if (kind == Kind.CROP) {
                target.ripe = ripe(state);
                target.thirsty = Crops.thirsty(level, target.pos);
            } else if (kind == Kind.STEM) target.ripe = true;
            found.add(target);
        }
        chest.layers.put(chest.layer, found);
        chest.layer = (chest.layer + 1) % height;
    }

    /** Ready to pick. Torchflowers and pitcher plants are left for the player. */
    private static boolean ripe(BlockState state) {
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        if (id.equals("farmersdelight:rice")
                || state.is(Blocks.PITCHER_CROP)
                || Crops.property(state, "half").equals("upper")) return false;
        int last = Crops.lastAge(state);
        return last > 0 && Crops.age(state) >= last;
    }

    private static List<Target> targets(Turn c, Kind kind, Predicate<Target> filter) {
        return c.chest.layers.values().stream()
                .flatMap(List::stream)
                .filter(t -> t.kind == kind && filter.test(t))
                .toList();
    }

    // ---- Items ----
    static IItemHandler itemHandler(Level level, BlockPos pos) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        return handler != null ? handler : level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.UP);
    }

    private static boolean fits(Turn c, Collection<ItemStack> stacks) {
        return stacks.stream()
                .allMatch(stack -> ItemHandlerHelper.insertItemStacked(c.chest.inventory, stack, true)
                        .isEmpty());
    }

    // Anything that does not fit drops next to the chest, so nothing is lost.
    private static void store(Turn c, Collection<ItemStack> stacks) {
        for (ItemStack stack : stacks) {
            ItemStack rest = ItemHandlerHelper.insertItemStacked(c.chest.inventory, stack, false);
            if (!rest.isEmpty()) Block.popResource(c.level, c.home, rest);
        }
    }

    private static boolean eat(PokeChestBlockEntity chest) {
        for (int i = 0; i < chest.getContainerSize(); i++) {
            if (!isFood(chest.getItem(i))) continue;
            chest.removeItem(i, 1);
            return true;
        }
        return false;
    }

    private static boolean isFood(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Config.item(JobOptions.food));
    }

    private static int freeCargo(Turn c) {
        for (int i = 0; i < c.chest.cargo.size(); i++) if (c.chest.cargo.get(i).isEmpty()) return i;
        return -1;
    }

    private static void show(PokemonEntity entity, ItemStack stack) {
        entity.setDropChance(EquipmentSlot.MAINHAND, 0);
        entity.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
    }

    // ---- Walking and acting ----
    /** 0 for an untrained level 1, 1 for level 100 with a perfect IV and full EVs in the job's stat. */
    private static double score(Pokemon pokemon, String job) {
        Stats stat = Stats.valueOf(JobOptions.jobStats.getOrDefault(job, "HP"));
        double iv = pokemon.getIvs().getOrDefault(stat) / 31.0;
        double ev = pokemon.getEvs().getOrDefault(stat) / 252.0;
        return Math.min(1, pokemon.getLevel() / 100.0 * 0.5 + iv * 0.25 + ev * 0.25);
    }

    private static void keepFromWandering(Turn c) {
        // Cobblemon does not start a random wander while this is set.
        c.entity.getBrain().setMemoryWithExpiry(CobblemonMemories.PATH_COOLDOWN, true, 40);
    }

    /** Returns true once the Pokemon is next to its target; otherwise keeps it walking. Clears the target when giving up. */
    private static boolean travel(Turn c, BlockPos target) {
        Trip trip = c.worker.trip;
        keepFromWandering(c);
        if (!target.equals(trip.target)) {
            trip.target = target;
            trip.since = c.now;
        }
        double reach = 2.5 + c.entity.getBbWidth();
        if (c.entity.distanceToSqr(Vec3.atCenterOf(target)) <= reach * reach) {
            trip.since = c.now;
            return true;
        }
        if (c.now - trip.since > JobOptions.walkTimeout * 20L) {
            trip.skip++;
            trip.target = null;
            return false;
        }
        BehaviorUtils.setWalkAndLookTargetMemories(c.entity, target, (float) (0.35 + 0.4 * c.score), 1);
        return false;
    }

    /** Travel that forgets a target for a minute when it cannot be reached. */
    private static boolean travelOrSkip(Turn c, BlockPos target) {
        if (travel(c, target)) return true;
        if (c.worker.trip.target == null) c.worker.bad.put(target, c.now + 1200);
        return false;
    }

    /** Like travel, but then stays and faces the block. The first 2 seconds let it finish walking up close. */
    private static boolean workAt(Turn c, BlockPos target) {
        Trip trip = c.worker.trip;
        if (!travel(c, target)) {
            trip.workSpot = null;
            return false;
        }
        if (!target.equals(trip.workSpot)) {
            trip.workSpot = target;
            trip.workSince = c.now;
        }
        if (c.now - trip.workSince >= 40) {
            float yaw = (float) Math.toDegrees(
                    Math.atan2(c.entity.getX() - (target.getX() + 0.5), target.getZ() + 0.5 - c.entity.getZ()));
            BehaviorUtils.setWalkAndLookTargetMemories(c.entity, target, 0.35f, 1);
            c.entity.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            c.entity.setYRot(yaw);
            c.entity.setXRot(0);
            c.entity.setYBodyRot(yaw);
            c.entity.setYHeadRot(yaw);
        }
        return true;
    }

    private static void attackMove(Turn c, double x, double z) {
        String species =
                c.pokemon.getSpecies().getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (JobOptions.attackAnimated.contains(species)) {
            c.entity.playAnimation("physical", List.of());
            return;
        }
        double dx = x - c.entity.getX(), dz = z - c.entity.getZ(), far = Math.sqrt(dx * dx + dz * dz);
        if (far < 0.4 || !c.entity.onGround()) return;
        c.entity.setDeltaMovement(dx / far * 0.35, 0.22, dz / far * 0.35);
    }

    private static void particles(Turn c, ParticleOptions particle, BlockPos pos, int count, double speed) {
        c.level.sendParticles(
                particle, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, count, 0.3, 0.3, 0.3, speed);
    }

    /** Other Pokemon at work right now. */
    private static List<Worker> others(Turn c, Predicate<Worker> filter) {
        return workers.entrySet().stream()
                .filter(e -> !e.getKey().equals(c.id) && c.now - e.getValue().seen < 60 && filter.test(e.getValue()))
                .map(Map.Entry::getValue)
                .toList();
    }

    /** Spreads workers over the targets, and moves on when one cannot be reached. */
    private static Target pick(Turn c, List<Target> targets) {
        return targets.get(Math.floorMod(c.id.hashCode() + c.worker.trip.skip, targets.size()));
    }

    /** The closest target no colleague is already heading for. Keeps the current one while it is still valid. */
    private static Target nearest(Turn c, List<Target> targets) {
        Set<BlockPos> taken = new HashSet<>();
        for (Worker o : others(c, o -> o.hub.equals(c.worker.hub) && o.job.equals(c.worker.job)))
            if (o.trip.target != null) taken.add(o.trip.target);
        Target best = null;
        double bestFar = Double.MAX_VALUE;
        for (Target t : targets) {
            if (c.worker.bad.getOrDefault(t.pos, 0L) > c.now) continue;
            if (t.pos.equals(c.worker.trip.target)) return t;
            double far = c.entity.distanceToSqr(Vec3.atCenterOf(t.pos));
            if (taken.contains(t.pos) || far >= bestFar) continue;
            best = t;
            bestFar = far;
        }
        return best;
    }

    /** Saves up work in the chest, and pays out items once enough is done. */
    private static void makeGoods(Turn c, String product, double seconds, Supplier<List<ItemStack>> make) {
        String key = product + "/" + c.id;
        double work = c.chest.work.getOrDefault(key, 0.0) + c.speed;
        if (work >= seconds) {
            List<ItemStack> stacks = make.get();
            if (!fits(c, stacks)) {
                wait(c, "waiting, the chest is full");
                return;
            }
            store(c, stacks);
            work -= seconds;
        }
        c.chest.work.put(key, work);
    }

    private static boolean wait(Turn c, String note) {
        c.worker.note = note;
        c.worker.idle = true;
        return true;
    }

    private static String name(ItemStack stack) {
        return stack.getHoverName().getString();
    }

    // ---- Jobs ----
    /** Returns false if there is nothing to do, so a dual type can try its other job. */
    private static boolean work(Turn c, String job) {
        return switch (job) {
            case "guard" -> guard(c);
            case "water" -> water(c);
            case "harvest" -> harvest(c);
            case "heat" -> heat(c);
            case "carry" -> carry(c);
            case "power" -> power(c);
            case "mine" -> mine(c);
            default -> false;
        };
    }

    private static boolean guard(Turn c) {
        Worker w = c.worker;
        LivingEntity foe = w.loot.size() < JobOptions.guardLootStacks ? pickFoe(c) : null;
        if (foe == null) {
            w.foe = -1;
            return !w.loot.isEmpty() && deliverLoot(c);
        }
        if (w.foe != foe.getId()) {
            w.foe = foe.getId();
            w.foeSince = c.now;
        }
        w.note = "fighting " + foe.getType().getDescription().getString();
        w.trip.target = null;
        if (JobOptions.guardsInvulnerable) guards.put(c.id, c.now + 100);
        keepFromWandering(c);
        double reach = 2 + (c.entity.getBbWidth() + foe.getBbWidth()) / 2;
        if (c.entity.distanceToSqr(foe) > reach * reach) {
            BehaviorUtils.setWalkAndLookTargetMemories(c.entity, foe.blockPosition(), (float) (0.6 + 0.4 * c.score), 1);
            // Cannot get to it. Leave it for half a minute.
            if (c.now - w.foeSince > 200) w.badFoes.put(foe.getId(), c.now + 600);
            return true;
        }
        w.foeSince = c.now;
        attackMove(c, foe.getX(), foe.getZ());
        List<ItemStack> drops = hit(foe, c.entity, (float)
                (JobOptions.guardDamageBase + c.pokemon.getAttack() * JobOptions.guardDamagePerAttack));
        for (ItemStack stack : drops) {
            int free = freeCargo(c);
            if (free < 0) {
                store(c, List.of(stack));
                continue;
            }
            c.chest.cargo.set(free, stack);
            w.loot.add(free);
        }
        if (!drops.isEmpty()) show(c.entity, drops.getFirst());
        return true;
    }

    private static LivingEntity pickFoe(Turn c) {
        LivingEntity best = null;
        double bestFar = Double.MAX_VALUE;
        for (Entity e : c.around) {
            if (!(e instanceof Enemy) || !(e instanceof LivingEntity foe) || !foe.isAlive() || foe.hasCustomName())
                continue;
            if (foe.getMaxHealth() > JobOptions.guardMaxHealth
                    || Config.bossDrops.containsKey(
                            BuiltInRegistries.ENTITY_TYPE.getKey(foe.getType()).toString())
                    || c.worker.badFoes.getOrDefault(foe.getId(), 0L) > c.now) continue;
            // Endermen and zombified piglins only count once they are after someone.
            if (foe instanceof NeutralMob neutral && neutral.getTarget() == null) continue;
            if (Math.abs(foe.getX() - c.home.getX()) > JobOptions.guardRange
                    || Math.abs(foe.getZ() - c.home.getZ()) > JobOptions.guardRange
                    || Math.abs(foe.getY() - c.home.getY()) > JobOptions.guardRangeVertical) continue;
            double far = c.entity.distanceToSqr(foe);
            // Skips mobs in caves below, which it could never reach.
            if (far >= bestFar || (!c.entity.hasLineOfSight(foe) && !c.level.canSeeSky(foe.blockPosition()))) continue;
            best = foe;
            bestFar = far;
        }
        return best;
    }

    /** Hits a mob. If that kills it, returns its drops instead of letting them fall. */
    private static List<ItemStack> hit(LivingEntity foe, PokemonEntity guard, float damage) {
        List<ItemStack> drops = new ArrayList<>();
        victim = foe;
        victimDrops = drops;
        try {
            foe.hurt(foe.damageSources().mobAttack(guard), damage);
        } finally {
            victim = null;
            victimDrops = null;
        }
        return drops;
    }

    private static boolean deliverLoot(Turn c) {
        Worker w = c.worker;
        w.note = "carrying loot to the chest";
        if (!travel(c, c.home)) {
            // If it cannot get there, the chest takes the load back by itself.
            if (w.trip.target == null) {
                w.loot.clear();
                show(c.entity, ItemStack.EMPTY);
            }
            return true;
        }
        w.loot.removeIf(slot -> {
            ItemStack rest = ItemHandlerHelper.insertItemStacked(
                    c.chest.inventory, c.chest.cargo.get(slot).copy(), false);
            c.chest.cargo.set(slot, rest);
            return rest.isEmpty();
        });
        w.trip.target = null;
        if (!w.loot.isEmpty()) return wait(c, "waiting, the chest is full");
        show(c.entity, ItemStack.EMPTY);
        return true;
    }

    private static boolean water(Turn c) {
        Worker w = c.worker;
        int radius = JobOptions.waterRadiusMin
                + (int) Math.round(
                        (JobOptions.waterRadiusMax - JobOptions.waterRadiusMin) * (c.pokemon.getLevel() - 1) / 99.0);
        Predicate<BlockPos> inside =
                pos -> Math.abs(pos.getX() - c.home.getX()) <= radius && Math.abs(pos.getZ() - c.home.getZ()) <= radius;
        Target t = nearest(
                c, targets(c, Kind.CROP, o -> o.thirsty && inside.test(o.pos) && !Crops.wateredToday(c.level, o.pos)));
        if (t == null) return false;
        w.note = "watering crops, radius " + radius;
        if (!travelOrSkip(c, t.pos) || c.now < w.waterAt) return true;
        Crops.waterSquare(c.level, t.pos, 1, inside);
        w.waterAt = c.now + (long) (JobOptions.fieldSeconds * 20 / c.speed);
        w.trip.target = null;
        c.entity.playAnimation("special", List.of());
        c.level.playSound(null, t.pos, SoundEvents.BUCKET_EMPTY, SoundSource.NEUTRAL, 0.4f, 1.5f);
        return true;
    }

    private static boolean harvest(Turn c) {
        Worker w = c.worker;
        List<Target> ripe = new ArrayList<>(targets(c, Kind.CROP, o -> o.ripe));
        ripe.addAll(targets(c, Kind.STEM, o -> o.ripe));
        Target t = nearest(c, ripe);
        if (t == null) return false;
        w.note = "harvesting";
        if (!travelOrSkip(c, t.pos) || c.now < w.harvestAt) return true;
        if (!harvestCrop(c, t)) return wait(c, "waiting, the chest is full");
        // The next scan notices when it is ripe again.
        t.ripe = false;
        w.harvestAt = c.now + (long) (JobOptions.fieldSeconds * 20 / c.speed);
        w.trip.target = null;
        particles(c, ParticleTypes.HAPPY_VILLAGER, t.pos, 5, 0);
        return true;
    }

    /** Picks one ripe crop and replants it. Returns false if the chest is full. */
    private static boolean harvestCrop(Turn c, Target t) {
        ServerLevel level = c.level;
        BlockPos pos = t.pos;
        BlockState state = level.getBlockState(pos);
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        List<ItemStack> drops = new ArrayList<>();
        if (t.kind == Kind.STEM) {
            if (!state.is(Blocks.ATTACHED_MELON_STEM) && !state.is(Blocks.ATTACHED_PUMPKIN_STEM)) return true;
            BlockPos fruit = pos.relative(state.getValue(HorizontalDirectionalBlock.FACING));
            BlockState fruitState = level.getBlockState(fruit);
            if (!fruitState.is(Blocks.MELON) && !fruitState.is(Blocks.PUMPKIN)) return true;
            drops.addAll(drops(level, fruit, Items.NETHERITE_HOE.getDefaultInstance()));
            if (!fits(c, drops)) return false;
            level.setBlock(fruit, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        } else if (!Config.CropOptions.crops.contains(id) || !ripe(state)) {
            return true;
        } else if (level.getBlockEntity(pos) instanceof BerryBlockEntity berries) {
            // Picking changes the tree at once, so check for space first.
            if (c.chest.getItems().stream().noneMatch(ItemStack::isEmpty)) return false;
            drops.addAll(berries.harvest(level, state, pos));
        } else if (id.endsWith("tomatoes")) {
            drops.add(Config.stack("farmersdelight:tomato", 1 + level.random.nextInt(2)));
            if (!fits(c, drops)) return false;
            replant(level, pos, state);
        } else if (id.equals("farmersdelight:rice_panicles")) {
            drops.addAll(drops(level, pos, Items.NETHERITE_HOE.getDefaultInstance()));
            if (!fits(c, drops)) return false;
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        } else {
            ItemStack seed = state.getBlock().getCloneItemStack(level, pos, state);
            boolean tall = !Crops.property(state, "half").isEmpty()
                    && level.getBlockState(pos.above()).is(state.getBlock());
            drops.addAll(drops(level, pos, Items.NETHERITE_HOE.getDefaultInstance()));
            if (tall) drops.addAll(drops(level, pos.above(), Items.NETHERITE_HOE.getDefaultInstance()));
            drops.stream().filter(stack -> stack.is(seed.getItem())).findFirst().ifPresent(stack -> stack.shrink(1));
            drops.removeIf(ItemStack::isEmpty);
            if (!fits(c, drops)) return false;
            // No neighbour updates and no drops, so the lower half does not break.
            if (tall)
                level.setBlock(
                        pos.above(),
                        Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
            replant(level, pos, state);
        }
        store(c, drops);
        return true;
    }

    private static List<ItemStack> drops(ServerLevel level, BlockPos pos, ItemStack tool) {
        return Block.getDrops(level.getBlockState(pos), level, pos, level.getBlockEntity(pos), null, tool).stream()
                .filter(s -> !s.isEmpty())
                .map(ItemStack::copy)
                .toList();
    }

    private static void replant(ServerLevel level, BlockPos pos, BlockState state) {
        // Mulch mutations on Revival Herbs are for one harvest only.
        level.setBlock(pos, Crops.with(Crops.with(state, "age", "0"), "mutation", "none"), Block.UPDATE_ALL);
    }

    private static boolean mine(Turn c) {
        List<Target> ores = targets(c, Kind.ORE, o -> true);
        if (ores.isEmpty()) return false;
        BlockPos pos = pick(c, ores).pos;
        BlockState state = c.level.getBlockState(pos);
        if (kindOf(state) != Kind.ORE) return false;
        c.worker.note = "mining " + state.getBlock().getName().getString();
        if (!workAt(c, pos)) return true;
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        double seconds = JobOptions.oreSeconds.entrySet().stream()
                .filter(e -> id.contains(e.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(JobOptions.oreSecondsDefault);
        if (c.now % 40 < 20) {
            if (c.now - c.worker.trip.workSince >= 40) attackMove(c, pos.getX() + 0.5, pos.getZ() + 0.5);
            particles(c, ParticleTypes.CRIT, pos, 6, 0.05);
        }
        makeGoods(c, id, seconds, () -> drops(c.level, pos, Items.NETHERITE_PICKAXE.getDefaultInstance()));
        return true;
    }

    private static boolean heat(Turn c) {
        boolean strong = c.score >= JobOptions.superheatScore;
        // Tend the burner that needs it most.
        List<Target> burners = targets(c, Kind.BURNER, o -> true);
        BlockPos best = null;
        int lowest = 500;
        for (Target t : burners) {
            if (!(c.level.getBlockEntity(t.pos) instanceof BlazeBurnerBlockEntity burner) || burner.isCreative())
                continue;
            int left = strong && burner.getActiveFuel() != BlazeBurnerBlockEntity.FuelType.SPECIAL
                    ? 0
                    : burner.getRemainingBurnTime();
            if (left >= lowest
                    || !others(c, o -> o.job.equals("heat") && t.pos.equals(o.trip.target))
                            .isEmpty()) continue;
            lowest = left;
            best = t.pos;
        }
        if (best == null) {
            c.worker.trip.target = null;
            return !burners.isEmpty() && wait(c, "watching the burners");
        }
        c.worker.note = strong ? "superheating a burner" : "heating a burner";
        if (!workAt(c, best) || c.now < c.worker.heatAt) return true;
        ItemStack fuel = strong ? AllItems.BLAZE_CAKE.asStack() : Items.CHARCOAL.getDefaultInstance();
        BlazeBurnerBlock.tryInsert(c.level.getBlockState(best), c.level, best, fuel, true, false, false);
        c.worker.heatAt = c.now + (long) (JobOptions.heatSeconds * 20 / c.speed);
        c.worker.trip.target = null;
        c.entity.playAnimation("special", List.of());
        particles(c, ParticleTypes.FLAME, best, 10, 0.02);
        return true;
    }

    private static boolean power(Turn c) {
        List<Target> cells = targets(c, Kind.ACCUMULATOR, o -> true);
        if (cells.isEmpty()) return false;
        BlockPos cell = pick(c, cells).pos;
        IEnergyStorage energy = c.level.getCapability(Capabilities.EnergyStorage.BLOCK, cell, null);
        if (energy == null) return false;
        int rate = (int) (JobOptions.fePerTick * c.speed);
        c.worker.note = "generating " + rate + " FE/t";
        if (!workAt(c, cell)) return true;
        if (energy.receiveEnergy(rate * 20, false) <= 0) return wait(c, "waiting, the accumulator is full");
        if (c.now % 60 < 20) particles(c, ParticleTypes.ELECTRIC_SPARK, cell, 6, 0.05);
        return true;
    }

    // ---- Carriers ----
    private static boolean carry(Turn c) {
        Worker w = c.worker;
        List<Worker> crew = others(c, o -> o.hub.equals(w.hub));
        Route route = w.route;
        if (route == null) {
            // Default: chest to any depot that is not part of someone's route.
            Set<BlockPos> reserved = new HashSet<>();
            for (Worker o : crew)
                if (o.route != null) {
                    reserved.addAll(o.route.from);
                    reserved.addAll(o.route.to);
                }
            List<BlockPos> depots = targets(c, Kind.DEPOT, t -> !reserved.contains(t.pos)).stream()
                    .map(t -> t.pos)
                    .toList();
            if (depots.isEmpty() && w.slot < 0) return false;
            route = new Route(List.of(c.home), depots);
        }
        return w.slot >= 0 ? deliver(c, route, crew) : fetch(c, route, crew);
    }

    private static List<BlockPos> usable(Turn c, List<BlockPos> list) {
        return list.stream()
                .filter(pos -> c.worker.bad.getOrDefault(pos, 0L) <= c.now)
                .toList();
    }

    private static boolean isDepot(Turn c, BlockPos pos) {
        return c.level.getBlockState(pos).is(AllBlocks.DEPOT.get());
    }

    private static boolean accepts(Turn c, List<Worker> crew, BlockPos pos, ItemStack stack) {
        // Only one Pokemon heads for a given depot at a time.
        if (isDepot(c, pos) && crew.stream().anyMatch(o -> pos.equals(o.depot))) return false;
        IItemHandler handler = itemHandler(c.level, pos);
        return handler != null
                && ItemHandlerHelper.insertItem(handler, stack, true).getCount() < stack.getCount();
    }

    private static boolean deliver(Turn c, Route route, List<Worker> crew) {
        Worker w = c.worker;
        ItemStack held = c.chest.cargo.get(w.slot);
        if (held.isEmpty()) {
            w.slot = -1;
            show(c.entity, ItemStack.EMPTY);
            return true;
        }
        if (w.depot == null || !accepts(c, crew, w.depot, held)) {
            List<BlockPos> options = usable(c, route.to).stream()
                    .filter(pos -> accepts(c, crew, pos, held))
                    .toList();
            w.turn++;
            w.depot = options.isEmpty() ? null : options.get(w.turn % options.size());
        }
        if (w.depot == null) {
            w.trip.target = null;
            return wait(c, "holding " + name(held) + ", nowhere to put it");
        }
        w.note = "delivering " + name(held);
        if (!travel(c, w.depot)) {
            if (w.trip.target == null) {
                w.bad.put(w.depot, c.now + 1200);
                w.depot = null;
            }
            return true;
        }
        ItemStack rest = ItemHandlerHelper.insertItem(itemHandler(c.level, w.depot), held.copy(), false);
        c.chest.cargo.set(w.slot, rest);
        w.depot = null;
        w.trip.target = null;
        if (rest.isEmpty()) w.slot = -1;
        show(c.entity, rest);
        return true;
    }

    private static boolean fetch(Turn c, Route route, List<Worker> crew) {
        Worker w = c.worker;
        int size = JobOptions.carryMin + (int) (Math.max(0, JobOptions.carryMax - JobOptions.carryMin) * c.score);
        List<BlockPos> sources = usable(c, route.from);
        BlockPos source = null;
        // Finish the current trip rather than switching source halfway.
        if (w.trip.target != null
                && sources.contains(w.trip.target)
                && findIn(c, route, crew, w.trip.target, size) != null) source = w.trip.target;
        for (int n = 0; n < sources.size() && source == null; n++) {
            BlockPos pos = sources.get((n + w.turn) % sources.size());
            if (findIn(c, route, crew, pos, size) != null) source = pos;
        }
        if (source == null) {
            w.trip.target = null;
            return wait(c, "waiting for items or a free spot");
        }
        w.note = "fetching items";
        if (!travel(c, source)) {
            if (w.trip.target == null) w.bad.put(source, c.now + 1200);
            return true;
        }
        Found found = findIn(c, route, crew, source, size);
        int free = freeCargo(c);
        w.trip.target = null;
        if (found == null || free < 0) return true;
        ItemStack taken = found.handler.extractItem(found.slot, size, false);
        if (taken.isEmpty()) return true;
        c.chest.cargo.set(free, taken);
        w.slot = free;
        w.turn++;
        show(c.entity, taken);
        return true;
    }

    /** Something in this block that also has somewhere to go. */
    private static Found findIn(Turn c, Route route, List<Worker> crew, BlockPos pos, int size) {
        IItemHandler handler = itemHandler(c.level, pos);
        if (handler == null) return null;
        boolean depot = isDepot(c, pos), chest = c.level.getBlockState(pos).is(Content.POKE_CHEST.get());
        int slots = handler.getSlots();
        for (int n = 0; n < slots; n++) {
            int slot = depot ? slots - 1 - n : (n + c.worker.turn) % slots;
            ItemStack stack = handler.getStackInSlot(slot);
            if (stack.isEmpty() || (chest && isFood(stack))) continue;
            // Slot 0 of a depot may still be getting processed. Finished outputs are in the other slots.
            if (depot && slot == 0 && !settled(c, pos, stack)) continue;
            ItemStack got = handler.extractItem(slot, size, true);
            if (!got.isEmpty()
                    && usable(c, route.to).stream().anyMatch(to -> !to.equals(pos) && accepts(c, crew, to, got)))
                return new Found(handler, slot);
        }
        return null;
    }

    private static boolean settled(Turn c, BlockPos pos, ItemStack stack) {
        Settling seen = c.chest.depots.get(pos);
        if (seen == null || !ItemStack.matches(seen.stack, stack)) {
            seen = new Settling(stack.copy(), c.now);
            c.chest.depots.put(pos, seen);
        }
        return c.now - seen.since >= JobOptions.depotSettle * 20L;
    }

    // ---- Main loop, once per second per chest ----
    static List<String> types(Pokemon pokemon) {
        List<String> types =
                new ArrayList<>(List.of(pokemon.getPrimaryType().getName().toLowerCase(Locale.ROOT)));
        if (pokemon.getSecondaryType() != null)
            types.add(pokemon.getSecondaryType().getName().toLowerCase(Locale.ROOT));
        return types;
    }

    private static boolean run(Turn c, String job) {
        Worker w = c.worker;
        w.trip = w.trips.computeIfAbsent(job, j -> new Trip());
        c.score = score(c.pokemon, job);
        c.speed = JobOptions.speedMin + (JobOptions.speedMax - JobOptions.speedMin) * c.score;
        w.job = job;
        w.speed = c.speed;
        w.idle = false;
        return job.equals("ranch") ? ranch(c) : work(c, job);
    }

    // Runs the first job with work to do. A job that is only waiting lets the next one run, unless the Pokemon has its
    // hands full.
    private static boolean doJobs(Turn c) {
        Worker w = c.worker;
        List<String> types = types(c.pokemon);
        String waitingJob = null, waitingNote = "";
        double waitingSpeed = 0;
        for (String job : JobOptions.jobOrder) {
            if (types.stream().noneMatch(type -> job.equals(JobOptions.typeJobs.get(type))) || !run(c, job)) continue;
            if (!w.idle || w.handsFull()) return true;
            if (waitingJob != null) continue;
            waitingJob = job;
            waitingNote = w.note;
            waitingSpeed = w.speed;
        }
        if (waitingJob == null) return run(c, "ranch");
        w.job = waitingJob;
        w.trip = w.trips.get(waitingJob);
        w.note = waitingNote;
        w.speed = waitingSpeed;
        w.idle = true;
        return true;
    }

    private static boolean ranch(Turn c) {
        for (String type : types(c.pokemon)) {
            Config.Ranch goods = JobOptions.ranchGoods.get(type);
            ItemStack item = goods == null ? ItemStack.EMPTY : Config.stack(goods.item(), 1);
            if (item.isEmpty()) continue;
            c.worker.note = "making " + name(item);
            makeGoods(c, "ranch_" + type, goods.seconds(), () -> List.of(item));
            return true;
        }
        return false;
    }

    static void tickChest(PokeChestBlockEntity chest) {
        ServerLevel level = (ServerLevel) chest.getLevel();
        BlockPos home = chest.getBlockPos();
        GlobalPos hub = GlobalPos.of(level.dimension(), home);
        long now = level.getGameTime();
        scanLayer(level, chest);

        // A little wider than the job range, so workers standing beside an edge block still count. Guards need theirs
        // too.
        int across = Math.max(JobOptions.range + 3, JobOptions.guardRange),
                up = Math.max(JobOptions.rangeVertical + 3, JobOptions.guardRangeVertical);
        List<Entity> around = level.getEntities((Entity) null, new AABB(home).inflate(across, up, across), e -> true);
        for (Entity e : around) {
            if (!(e instanceof PokemonEntity entity) || entity.getTethering() == null || entity.isBattling()) continue;
            Pokemon pokemon = entity.getPokemon();
            UUID id = pokemon.getUuid();
            // One chest per Pokemon.
            Worker worker = workers.get(id);
            if (worker != null && !worker.hub.equals(hub) && now - worker.seen < 60) continue;
            if (worker == null || !worker.hub.equals(hub)) {
                worker = new Worker(hub);
                worker.route = route(level, id);
                workers.put(id, worker);
                show(entity, ItemStack.EMPTY);
            }
            worker.seen = now;
            worker.name = pokemon.getDisplayName(false).getString() + " §8Lv " + pokemon.getLevel();
            if (!feed(chest, level, entity, worker, id.toString(), now)) continue;

            Turn c = new Turn();
            c.chest = chest;
            c.level = level;
            c.home = home;
            c.entity = entity;
            c.pokemon = pokemon;
            c.id = id;
            c.worker = worker;
            c.now = now;
            c.around = around;
            if (doJobs(c)) {
                // Waiting around does not make them hungry.
                if (!worker.idle) chest.fed.merge(id.toString(), -1, Integer::sum);
            } else {
                worker.job = "";
                worker.note = "nothing to do here";
            }
        }

        // Return the load of any carrier that was recalled, fainted or lost to a restart.
        for (int i = 0; i < chest.cargo.size(); i++) {
            int slot = i;
            if (chest.cargo.get(i).isEmpty()) continue;
            boolean held = workers.values().stream()
                    .anyMatch(w -> w.hub.equals(hub) && (w.slot == slot || w.loot.contains(slot)) && now - w.seen < 60);
            if (!held)
                chest.cargo.set(
                        i,
                        ItemHandlerHelper.insertItemStacked(
                                chest.inventory, chest.cargo.get(i).copy(), false));
        }
        chest.setChanged();
    }

    /** Returns false if the Pokemon is hungry and there is nothing to eat. */
    private static boolean feed(
            PokeChestBlockEntity chest, ServerLevel level, PokemonEntity entity, Worker worker, String id, long now) {
        if (chest.fed.getOrDefault(id, 0) > 0) return true;
        double top = entity.getY() + entity.getBbHeight() + 0.3;
        if (eat(chest)) {
            chest.fed.put(id, JobOptions.foodSeconds);
            level.sendParticles(ParticleTypes.HEART, entity.getX(), top, entity.getZ(), 4, 0.3, 0.2, 0.3, 0.02);
            return true;
        }
        worker.note = "§chungry, needs " + name(Config.stack(JobOptions.food, 1));
        worker.job = "";
        worker.trip.target = null;
        // Anything it was carrying goes back into the chest.
        if (worker.handsFull()) {
            worker.slot = -1;
            worker.depot = null;
            worker.loot.clear();
            show(entity, ItemStack.EMPTY);
        }
        if (now % 100 < 20)
            level.sendParticles(ParticleTypes.SMOKE, entity.getX(), top, entity.getZ(), 5, 0.2, 0.1, 0.2, 0.01);
        return false;
    }

    static void report(Player player, PokeChestBlockEntity chest) {
        GlobalPos hub = GlobalPos.of(chest.getLevel().dimension(), chest.getBlockPos());
        long now = chest.getLevel().getGameTime();
        List<Worker> crew = workers.values().stream()
                .filter(w -> w.hub.equals(hub) && now - w.seen < 60)
                .toList();
        tell(player, "§6Poké Chest §7- " + crew.size() + (crew.size() == 1 ? " worker" : " workers"));
        for (Worker w : crew) {
            String speed = w.job.isEmpty()
                    ? ""
                    : String.format(
                            Locale.ROOT,
                            " §8(%.1fx%s)",
                            w.speed,
                            w.job.equals("carry") && w.route != null ? ", own route" : "");
            tell(player, "§f" + w.name + "§7: " + w.note + speed);
        }
        if (crew.isEmpty()) tell(player, "§7Put a pasture block within range and add Pokémon to it.");
    }

    private static void tell(Player player, String text) {
        player.sendSystemMessage(Component.literal(text));
    }

    // ---- Routes and the Job Whistle ----
    private static Route route(ServerLevel level, UUID pokemon) {
        List<FarmData.Stop> stops = FarmData.get(level.getServer()).routes.get(pokemon);
        if (stops == null) return null;
        return new Route(
                stops.stream()
                        .filter(FarmData.Stop::take)
                        .map(FarmData.Stop::pos)
                        .toList(),
                stops.stream().filter(s -> !s.take()).map(FarmData.Stop::pos).toList());
    }

    static Map<BlockPos, Boolean> picksFor(Player player) {
        Picks mine = picks.get(player.getUUID());
        if (mine == null || mine.level != player.level()) {
            mine = new Picks(player.level(), new HashMap<>());
            picks.put(player.getUUID(), mine);
        }
        return mine.points;
    }

    static void clearPicks(Player player) {
        picks.remove(player.getUUID());
    }

    private static String assignRoute(ServerPlayer player, PokemonEntity entity) {
        Pokemon pokemon = entity.getPokemon();
        UUID id = pokemon.getUuid();
        String name = pokemon.getDisplayName(false).getString();
        Worker worker = workers.get(id);
        FarmData data = FarmData.get(player.server);
        if (!player.getUUID().equals(entity.getOwnerUUID())) return "§cThat is not your Pokémon.";
        if (player.isShiftKeyDown()) {
            data.routes.remove(id);
            data.setDirty();
            if (worker != null) {
                worker.route = null;
                worker.depot = null;
            }
            return "§7" + name + " went back to the default route.";
        }
        if (types(pokemon).stream().noneMatch(type -> "carry".equals(JobOptions.typeJobs.get(type))))
            return "§c" + name + " is not a type that carries items.";
        if (worker == null || player.level().getGameTime() - worker.seen > 60)
            return "§c" + name + " must be in a pasture near a Poké Chest.";
        Map<BlockPos, Boolean> points = picksFor(player);
        long takes = points.values().stream().filter(take -> take).count();
        if (takes == 0 || takes == points.size())
            return "§cSelect at least one block to take from and one to deliver to.";
        BlockPos chest = worker.hub.pos();
        long far = points.keySet().stream()
                .filter(p -> Math.abs(p.getX() - chest.getX()) > JobOptions.range
                        || Math.abs(p.getZ() - chest.getZ()) > JobOptions.range
                        || Math.abs(p.getY() - chest.getY()) > JobOptions.rangeVertical)
                .count();
        if (far > 0) return "§c" + far + " selected block(s) are out of range of the Poké Chest.";
        List<FarmData.Stop> stops = new ArrayList<>();
        points.forEach((pos, take) -> stops.add(new FarmData.Stop(pos, take)));
        data.routes.put(id, stops);
        data.setDirty();
        worker.route = route(player.serverLevel(), id);
        worker.depot = null;
        worker.trip = new Trip();
        worker.trips.clear();
        worker.bad.clear();
        clearPicks(player);
        return "§a" + name + " got its route: " + takes + " to take from, " + (stops.size() - takes)
                + " to deliver to.";
    }

    private static boolean holdsWhistle(Player player) {
        return player.getMainHandItem().is(Content.JOB_WHISTLE.get());
    }

    // ---- Events ----
    @SubscribeEvent
    public static void onEntityClick(PlayerInteractEvent.EntityInteract event) {
        if (!holdsWhistle(event.getEntity()) || !(event.getTarget() instanceof PokemonEntity pokemon)) return;
        if (event.getHand() == InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer player)
            tell(player, assignRoute(player, pokemon));
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        Player player = event.getEntity();
        if (!holdsWhistle(player)) return;
        event.setCanceled(true);
        if (event.getLevel().isClientSide() || event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START)
            return;
        if (picksFor(player).remove(event.getPos()) != null)
            player.displayClientMessage(
                    Component.literal("§7Removed "
                            + event.getLevel()
                                    .getBlockState(event.getPos())
                                    .getBlock()
                                    .getName()
                                    .getString()),
                    true);
    }

    // While the whistle is held, selected blocks glow: blue = take from, orange = deliver to.
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 10 != 0 || !holdsWhistle(player))
            return;
        picksFor(player)
                .forEach((pos, take) -> player.serverLevel()
                        .sendParticles(
                                take ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME,
                                pos.getX() + 0.5,
                                pos.getY() + 1.1,
                                pos.getZ() + 0.5,
                                4,
                                0.25,
                                0.05,
                                0.25,
                                0));
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        if (victim != event.getEntity()) return;
        event.getDrops().forEach(drop -> victimDrops.add(drop.getItem().copy()));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof PokemonEntity entity
                && guards.getOrDefault(entity.getPokemon().getUuid(), 0L)
                        > entity.level().getGameTime()) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        workers.clear();
        guards.clear();
        picks.clear();
    }
}
