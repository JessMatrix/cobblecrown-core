package cobblecrown.dungeon;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** Builds the rooms of a run, and leads the players through them: fights, puzzles, the boss and the vault. */
final class Progress {
    /** Ticks between waves, until a mob that cannot be found counts as gone, and until a boss without anybody to fight heals. */
    private static final int BREAK = 40, LOST = 100, ALONE = 200;

    private Progress() {}

    // ---- Building ----
    /** Builds the next part. Returns whether there was one. */
    static boolean build(ServerLevel dungeon, Run run) {
        Layout rooms = run.layout();
        if (run.built > (rooms == null ? 0 : rooms.all.size())) return false;
        if (run.built == 0) DungeonHall.build(dungeon, run.slot);
        else if (!rooms.all.get(run.built - 1).build(dungeon, run.part++)) return true;
        run.part = 0;
        run.built++;
        return true;
    }

    /** Clears the last part that still stands. Returns whether there was one. */
    static boolean clear(ServerLevel dungeon, Run run) {
        if (run.built <= 0) return false;
        // The one that was still being built.
        if (run.part > 0) run.built++;
        run.part = 0;
        run.built--;
        Layout rooms = run.layout();
        if (run.built == 0) {
            DungeonHall.clear(dungeon, run.slot);
            // Its rooms are no longer in the config, so nobody knows where they are. Look everywhere around.
            if (rooms == null) empty(dungeon, DungeonHall.box(run.slot).inflatedBy(400));
        } else if (rooms != null) empty(dungeon, rooms.all.get(run.built - 1).box());
        return true;
    }

    /** Takes out everything there, also above and below: some bosses leave pillars and holes. */
    private static void empty(ServerLevel level, BoundingBox box) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int cx = SectionPos.blockToSectionCoord(box.minX());
                cx <= SectionPos.blockToSectionCoord(box.maxX());
                cx++)
            for (int cz = SectionPos.blockToSectionCoord(box.minZ());
                    cz <= SectionPos.blockToSectionCoord(box.maxZ());
                    cz++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                for (int i = 0; i < chunk.getSectionsCount(); i++) {
                    if (chunk.getSection(i).hasOnlyAir()) continue;
                    int bottom = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
                    for (int y = bottom + 15; y >= bottom; y--)
                        for (int x = Math.max(box.minX(), cx << 4); x <= Math.min(box.maxX(), (cx << 4) + 15); x++)
                            for (int z = Math.max(box.minZ(), cz << 4); z <= Math.min(box.maxZ(), (cz << 4) + 15); z++)
                                if (!level.getBlockState(pos.set(x, y, z)).isAir())
                                    level.setBlock(
                                            pos,
                                            Blocks.AIR.defaultBlockState(),
                                            Block.UPDATE_CLIENTS
                                                    | Block.UPDATE_KNOWN_SHAPE
                                                    | Block.UPDATE_SUPPRESS_DROPS);
                }
            }
        level.getEntities((Entity) null, AABB.of(box).inflate(2, 30, 2), e -> !(e instanceof Player))
                .forEach(Entity::discard);
    }

    // ---- Playing ----
    static void tick(ServerLevel level, Run run, List<ServerPlayer> players) {
        Layout rooms = run.layout();
        if (rooms == null) return;
        for (ServerPlayer player : players) keep(level, run, rooms, player);
        Room room = run.room();
        if (room == null) return;
        List<ServerPlayer> here = players.stream()
                .filter(p -> !p.isSpectator() && room.inside(p.blockPosition()))
                .toList();
        if (room.puzzle == null && !level.isPositionEntityTicking(room.pos(0, 1, room.length - 2))) return;
        if (room.kind == Room.Kind.ARENA && run.fighting) run.alone = here.isEmpty() ? run.alone + 1 : 0;
        if (room.puzzle != null) {
            if (!run.ready && !here.isEmpty()) {
                room.puzzle.reset(level);
                tell(here, room.puzzle.hint());
                run.ready = true;
            }
            if (!here.isEmpty() && room.puzzle.tick(level, here)) finish(level, run, players);
            return;
        }
        if (room.dungeon.trial() != null && !room.kind.monsters()) {
            Trials.tick(level, run, room, players, here);
            return;
        }
        if (!run.fighting) {
            if (here.isEmpty()) return;
            run.fighting = true;
            run.fallen = false;
            run.wave = 0;
            next(level, run, room, players);
            return;
        }
        if (room.kind == Room.Kind.ARENA) boss(level, run, room, players, here);
        else if (room.kind == Room.Kind.SURVIVAL) survive(level, run, room, players, here);
        else fight(level, run, room, players, here);
    }

    /** Nobody drowns, falls out of the world or skips a room. */
    private static void keep(ServerLevel level, Run run, Layout rooms, ServerPlayer player) {
        if (player.isSpectator()) return;
        BlockPos at = player.blockPosition();
        for (int i = 0; i < rooms.stages.size(); i++) {
            Room room = rooms.stages.get(i);
            if (!room.box().isInside(at)) continue;
            if (i > run.stage && !player.isCreative()) to(player, level, rooms.stages.get(run.stage));
            else if (room.pit() && room.local(at).getY() < -3) {
                to(player, level, room);
                if (i == run.stage) room.puzzle.fell(level);
            } else if (room.water && player.isInWater())
                player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 300, 0, true, false));
            return;
        }
        if (run.stage < rooms.stages.size() && rooms.vault.box().isInside(at) && !player.isCreative())
            to(player, level, rooms.stages.get(run.stage));
        else if (at.getY() < 5) Dungeons.toStart(player, level, run);
    }

    private static void to(ServerPlayer player, ServerLevel level, Room room) {
        Vec3 start = room.start();
        player.stopRiding();
        player.teleportTo(level, start.x, start.y, start.z, room.yaw(), 0);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    private static void fight(
            ServerLevel level, Run run, Room room, List<ServerPlayer> players, List<ServerPlayer> here) {
        if (run.mobs.isEmpty()) {
            if (++run.pause < BREAK) return;
            if (run.wave >= run.waves()) finish(level, run, players);
            else if (!here.isEmpty()) next(level, run, room, players);
            return;
        }
        if (level.getGameTime() % 20 != 0) return;
        find(level, run, room, here);
        // Nobody has to search the whole cave for the last one.
        if (run.mobs.size() == 1 && level.getEntity(run.mobs.iterator().next()) instanceof LivingEntity last)
            last.addEffect(new MobEffectInstance(MobEffects.GLOWING, 60, 0, true, false));
    }

    /** Monsters keep coming until the time is up. It stands still while nobody is here. */
    private static void survive(
            ServerLevel level, Run run, Room room, List<ServerPlayer> players, List<ServerPlayer> here) {
        if (here.stream().noneMatch(LivingEntity::isAlive)) return;
        int all = Config.DungeonOptions.survivalSeconds * 20, every = Config.DungeonOptions.survivalEvery * 20;
        run.time++;
        if (run.time >= all) {
            for (UUID id : List.copyOf(run.mobs))
                if (level.getEntity(id) instanceof Entity mob) {
                    level.sendParticles(
                            ParticleTypes.POOF, mob.getX(), mob.getY(0.5), mob.getZ(), 12, 0.3, 0.4, 0.3, 0.03);
                    mob.discard();
                }
            tell(players, "The cave falls silent. You are still standing.");
            finish(level, run, players);
            return;
        }
        if (run.time % 20 == 0) {
            find(level, run, room, here);
            for (ServerPlayer player : here)
                player.displayClientMessage(
                        Component.literal(
                                (all - run.time <= 600 ? "§c" : "§6") + "Survive " + Dungeons.time(all - run.time)),
                        true);
        }
        // The strong one comes once a minute.
        if (run.time % every == 0) group(level, run, room, players.size(), run.time / 1200 > (run.time - every) / 1200);
        else if (run.mobs.isEmpty() && run.time % 40 == 0) group(level, run, room, players.size(), false);
    }

    /** Some monsters at once. */
    private static void group(ServerLevel level, Run run, Room room, int players, boolean elite) {
        Config.Dungeon of = room.dungeon;
        int count = (of.trial() == null
                        ? Config.DungeonOptions.mobs
                        : Config.badgeRules.stage(run.level).mobs())
                + Config.DungeonOptions.mobsPerPlayer * (players - 1);
        count = Math.min(
                count, room.kind == Room.Kind.SURVIVAL ? Config.DungeonOptions.survivalAlive - run.mobs.size() : 40);
        if (count <= 0) return;
        for (int i = 0; i < count; i++) {
            Mob mob = spawn(
                    level,
                    room,
                    elite && i == 0 && !of.elite().isEmpty()
                            ? of.elite()
                            : of.mobs().get(level.random.nextInt(of.mobs().size())),
                    "{}",
                    null);
            if (mob == null) continue;
            if (mob instanceof Creature creature) creature.strengthen(of.trial() == null ? 100 : run.level);
            run.mobs.add(mob.getUUID());
        }
        level.playSound(
                null,
                room.pos(0, 2, room.length / 2),
                SoundEvents.TRIAL_SPAWNER_SPAWN_MOB,
                SoundSource.HOSTILE,
                2,
                0.7F);
    }

    /** Brings back mobs that got out, and forgets the ones that no longer exist. Returns whether any is missing. */
    private static boolean find(ServerLevel level, Run run, Room room, List<ServerPlayer> here) {
        boolean lost = false;
        for (UUID id : List.copyOf(run.mobs)) {
            Entity mob = level.getEntity(id);
            if (mob == null || mob.isRemoved()) lost = true;
            else if (!room.inside(mob.blockPosition())) {
                BlockPos middle = room.pos(0, 1, room.length / 2);
                mob.teleportTo(middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5);
                mob.setDeltaMovement(Vec3.ZERO);
            }
        }
        // They are also missing while nobody is near and their chunks are not loaded.
        run.missing = lost && !here.isEmpty() ? run.missing + 20 : 0;
        if (run.missing >= LOST) {
            run.mobs.removeIf(id -> level.getEntity(id) == null);
            run.missing = 0;
        }
        return lost;
    }

    /** The next wave, or the boss. */
    private static void next(ServerLevel level, Run run, Room room, List<ServerPlayer> team) {
        int players = team.size();
        run.wave++;
        run.time = run.pause = run.missing = run.alone = 0;
        run.mobs.clear();
        Config.Dungeon of = room.dungeon;
        if (room.kind == Room.Kind.ARENA) {
            Mob boss = spawn(level, room, of.boss(), of.data(), room.pos(0, room.water ? -6 : 1, room.length * 2 / 3));
            if (boss == null) return;
            var health = boss.getAttribute(Attributes.MAX_HEALTH);
            if (health != null && players > 1)
                health.addOrReplacePermanentModifier(new AttributeModifier(
                        CobbleCrown.id("dungeon_team"),
                        Config.DungeonOptions.bossHealthPerPlayer * (players - 1),
                        AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            boss.setHealth(boss.getMaxHealth());
            run.mobs.add(boss.getUUID());
            return;
        }
        if (room.kind == Room.Kind.SURVIVAL) {
            tell(
                    team,
                    "They will not stop coming. Stay alive for "
                            + Dungeons.time(Config.DungeonOptions.survivalSeconds * 20) + ".");
            group(level, run, room, players, false);
            return;
        }
        int waves = run.waves();
        for (ServerPlayer player : team)
            player.displayClientMessage(Component.literal("§6Wave " + run.wave + " of " + waves), true);
        // The strong one leads the last wave.
        group(level, run, room, players, run.wave == waves);
    }

    /** @param at where, or null for any free place in the back of the room */
    static Mob spawn(ServerLevel level, Room room, String id, String data, BlockPos at) {
        var type = BuiltInRegistries.ENTITY_TYPE
                .getOptional(ResourceLocation.parse(id))
                .orElse(null);
        if (type == null || !(type.create(level) instanceof Mob mob)) {
            CobbleCrown.LOG.error("The dungeon {} cannot spawn {}", room.dungeon.key(), id);
            return null;
        }
        for (int i = 0; i < 40; i++) {
            BlockPos pos = at != null
                    ? at
                    : room.pos(
                            level.random.nextInt(room.half * 2 - 3) - room.half + 2,
                            1,
                            8 + level.random.nextInt(room.length - 13));
            mob.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, room.yaw() + 180, 0);
            if (at != null
                    || level.noCollision(mob)
                            && level.getBlockState(pos.below()).blocksMotion()) break;
        }
        try {
            CompoundTag more = TagParser.parseTag(data);
            if (!more.isEmpty()) {
                CompoundTag tag = mob.saveWithoutId(new CompoundTag());
                mob.load(tag.merge(more));
            }
        } catch (CommandSyntaxException e) {
            CobbleCrown.LOG.error("The dungeon {} has broken boss_data: {}", room.dungeon.key(), e.getMessage());
        }
        // Some Cataclysm bosses only wake up by themselves when a command spawns them.
        EventHooks.finalizeMobSpawn(
                mob, level, level.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.COMMAND, null);
        mob.setPersistenceRequired();
        if (!level.tryAddFreshEntityWithPassengers(mob)) {
            CobbleCrown.LOG.warn("The dungeon {} could not add {}", room.dungeon.key(), id);
            return null;
        }
        return mob;
    }

    private static void boss(
            ServerLevel level, Run run, Room room, List<ServerPlayer> players, List<ServerPlayer> here) {
        Entity boss =
                run.mobs.isEmpty() ? null : level.getEntity(run.mobs.iterator().next());
        boolean gone = boss == null || boss.isRemoved();
        if (gone && (run.fallen || !here.isEmpty() && room.dungeon.leaving() && run.missing > 0)) {
            finish(level, run, players);
            return;
        }
        // Its death can take a while, but not forever.
        if (run.fallen) {
            if (++run.pause > 600) {
                boss.discard();
                finish(level, run, players);
            }
            return;
        }
        if (gone && !here.isEmpty()) {
            if (++run.missing > LOST) next(level, run, room, players);
            return;
        }
        if (gone) return;
        run.missing = 0;
        if (level.getGameTime() % 20 == 0) find(level, run, room, here);
        if (level.getGameTime() % 100 == 0 && !here.isEmpty()) room.repair(level);
        if (run.alone >= ALONE
                && boss instanceof LivingEntity living
                && living.isAlive()
                && living.getHealth() < living.getMaxHealth()) living.setHealth(living.getMaxHealth());
    }

    /** Something died that belongs to this run. */
    static void died(Run run, Entity mob) {
        if (!run.mobs.contains(mob.getUUID())) return;
        Room room = run.room();
        if (room != null && room.kind == Room.Kind.ARENA) {
            run.fallen = true;
            run.pause = 0;
        } else {
            run.mobs.remove(mob.getUUID());
            run.pause = 0;
        }
    }

    /** Opens the way out of this room. */
    static void finish(ServerLevel level, Run run, List<ServerPlayer> players) {
        Room room = run.room();
        if (room == null) return;
        if (room.puzzle != null) {
            room.puzzle.solve();
            if (Config.DungeonOptions.parkourBridge) room.puzzle.bridge(level);
        }
        if (room.puzzle != null && !room.puzzle.word.isEmpty())
            tell(players, "The runes spell " + room.puzzle.word + ", and for a moment it is true.");
        boolean trial = room.dungeon.trial() != null;
        if (room.kind == Room.Kind.ARENA && !trial) room.repair(level);
        room.open(level);
        run.stage++;
        run.fighting = run.ready = run.fallen = false;
        run.wave = run.time = run.pause = run.missing = run.alone = 0;
        run.mobs.clear();
        run.beaten.clear();
        int left = run.layout().stages.size() - run.stage;
        if (left == 0) {
            run.left = Math.min(run.left, Config.DungeonOptions.vaultMinutes * 60 * 20);
            Lore.reward(level, run);
            if (trial) Trials.finished(level, run, players);
            tell(
                    players,
                    (trial
                                    ? "§6The trial is over, and the vault is open!§r It closes in "
                                    : "§6The boss has fallen, and the vault is open!§r The dungeon closes in ")
                            + Dungeons.time(run.left) + ". The light in the vault leads home.");
            for (ServerPlayer player : players)
                level.playSound(
                        null,
                        player.blockPosition(),
                        SoundEvents.UI_TOAST_CHALLENGE_COMPLETE,
                        SoundSource.PLAYERS,
                        1,
                        1);
        } else
            tell(
                    players,
                    "The way on is open. "
                            + (left == 1
                                    ? "Only the " + (trial ? "warden" : "boss") + " is left."
                                    : left - 1 + (left == 2 ? " room" : " rooms") + " and the "
                                            + (trial ? "warden" : "boss") + " are left."));
    }

    private static void tell(List<ServerPlayer> players, String text) {
        for (ServerPlayer player : players) player.displayClientMessage(Component.literal(text), false);
    }
}
