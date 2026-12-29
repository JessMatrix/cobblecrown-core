package cobblecrown.dungeon;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.ConfigSync;
import cobblecrown.Content;
import cobblecrown.FarmData;
import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.pokemon.Pokemon;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SpreadingSnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Opens gates, takes players into the dungeon behind them and back out, and removes both when the run is over. */
public final class Dungeons {
    public static final ResourceKey<Level> DIMENSION =
            ResourceKey.create(Registries.DIMENSION, CobbleCrown.id("dungeons"));
    private static final int SET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** Ticks for each layer of the gate, how far the ground may drop under it, and the wait before the doors open. */
    private static final int LAYER = 2, DEEPEST = 6, PAUSE = 15;

    private Dungeons() {}

    static void say(Player player, String text) {
        player.displayClientMessage(Component.literal(text), false);
    }

    private static List<Run> runs(MinecraftServer server) {
        return FarmData.get(server).runs;
    }

    public static Run at(ServerLevel level, BlockPos core) {
        GlobalPos at = GlobalPos.of(level.dimension(), core);
        return runs(level.getServer()).stream()
                .filter(r -> r.core.equals(at))
                .findFirst()
                .orElse(null);
    }

    static Run of(ServerPlayer player) {
        return runs(player.server).stream()
                .filter(r -> r.inside.contains(player.getUUID()))
                .findFirst()
                .orElse(null);
    }

    // ---- Opening ----
    /** A player reads the tome. */
    static void read(ServerLevel level, BlockPos core, Player user) {
        if (!(user instanceof ServerPlayer player) || user instanceof FakePlayer) return;
        BlockState state = level.getBlockState(core);
        Run run = at(level, core);
        if (run == null) {
            if (player.connection.hasChannel(ConfigSync.ReadTome.TYPE))
                PacketDistributor.sendToPlayer(player, new ConfigSync.ReadTome(core));
            return;
        }
        say(
                player,
                run.phase == Run.Phase.OPEN
                        ? "The gate is open for another " + time(run.left) + "."
                        : run.phase == Run.Phase.RISE ? "The page is still turning." : "The gate is closing.");
    }

    /** A player has chosen a dungeon in the tome. Opens it if they can pay and there is room for the gate. */
    public static void request(ServerPlayer player, BlockPos core, String key) {
        ServerLevel level = player.serverLevel();
        Config.Dungeon dungeon = Config.dungeon(key);
        if (dungeon == null || !level.isLoaded(core)) return;
        BlockState state = level.getBlockState(core);
        if (!state.is(Content.GATE_CORE.get()) || at(level, core) != null) return;
        // Sable keeps the blocks of a ship at a hidden place, far away from the player.
        if (!player.blockPosition().closerThan(core, 32)) {
            say(player, "The gate needs solid ground, not a ship.");
            return;
        }
        if (level.dimension().equals(DIMENSION)) return;
        Direction facing = state.getValue(GateCoreBlock.FACING);
        if (core.getY() + Gate.TOP >= level.getMaxBuildHeight()) {
            say(player, "The gate does not fit in the world at this height.");
            return;
        }
        Map<BlockPos, BlockState> blocks = Gate.blocks(facing);
        List<BlockPos> room = new ArrayList<>(Gate.swingRoom(core, facing));
        blocks.keySet().forEach(pos -> room.add(core.offset(pos)));
        List<BlockPos> blocked =
                room.stream().filter(pos -> !free(level.getBlockState(pos))).toList();
        if (!blocked.isEmpty()) {
            blocked.stream()
                    .limit(200)
                    .forEach(pos -> level.sendParticles(
                            player,
                            ParticleTypes.FLAME,
                            true,
                            pos.getX() + 0.5,
                            pos.getY() + 0.5,
                            pos.getZ() + 0.5,
                            4,
                            0.2,
                            0.2,
                            0.2,
                            0));
            say(
                    player,
                    "The gate cannot rise. " + blocked.size() + (blocked.size() == 1 ? " block is" : " blocks are")
                            + " in the way (marked with flames). It needs 27 blocks across, 9 deep and 30 high behind"
                            + " the tome.");
            return;
        }
        Badges badges = Badges.of(level.getServer(), player.getUUID());
        String locked = player.isCreative() ? "" : badges.locked(Config.badgeRules, dungeon, Badges.today());
        if (!locked.isEmpty()) {
            say(player, dungeon.name() + ": " + locked);
            return;
        }
        if (dungeon.trial() != null && !Trials.ready()) {
            say(player, "The trials need the mod Radical Cobblemon Trainers API.");
            return;
        }
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            say(player, "Nothing stirs behind the gate on Peaceful. Choose a higher difficulty first.");
            return;
        }
        if (!canPay(player, dungeon)) {
            say(player, "You do not have everything that " + dungeon.name() + " asks for.");
            return;
        }
        AABB space = AABB.encapsulatingFullBlocks(
                Gate.at(core, facing, -13, 0, 1), Gate.at(core, facing, 13, Gate.TOP, Gate.DOOR + 3));
        if (!level.getEntitiesOfClass(ServerPlayer.class, space, p -> !p.isSpectator())
                .isEmpty()) {
            say(player, "Stand in front of the tome first. Somebody is where the gate will rise.");
            return;
        }
        BlockPos front = Gate.at(core, facing, 0, 0, -2);
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, space))
            entity.teleportTo(front.getX() + 0.5, front.getY(), front.getZ() + 0.5);
        if (!player.isCreative())
            dungeon.cost()
                    .forEach((item, count) -> player.getInventory()
                            .clearOrCountMatchingItems(
                                    s -> s.is(Config.item(item)), count, player.inventoryMenu.getCraftSlots()));
        player.inventoryMenu.broadcastChanges();
        Run run = open(level, core, facing, room, dungeon);
        if (dungeon.trial() == null) return;
        run.level = badges.level(Config.badgeRules, key);
        // A heart is judged alone.
        if (!badges.earned.contains(key)) run.owner = player.getUUID();
        run.rooms(new Random(run.seed));
    }

    public static boolean canPay(Player player, Config.Dungeon dungeon) {
        return player.isCreative()
                || dungeon.cost().entrySet().stream()
                        .allMatch(e -> Config.item(e.getKey()) != null
                                && player.getInventory().countItem(Config.item(e.getKey())) >= e.getValue());
    }

    /** Air, or a small plant that comes back afterwards. */
    private static boolean free(BlockState state) {
        return state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty() && !state.hasBlockEntity();
    }

    private static Run open(
            ServerLevel level, BlockPos core, Direction facing, List<BlockPos> room, Config.Dungeon dungeon) {
        FarmData data = FarmData.get(level.getServer());
        int slot = 0;
        for (int i = 0; i < data.runs.size(); i++)
            if (data.runs.get(i).slot == slot) {
                slot++;
                i = -1;
            }
        Run run = new Run(
                slot,
                GlobalPos.of(level.dimension(), core.immutable()),
                facing,
                Config.DungeonOptions.minutes * 60 * 20);
        run.dungeon = dungeon.key();
        run.seed = level.random.nextLong();
        run.rooms(new Random(run.seed));
        run.letters = Config.LoreOptions.letters;
        for (BlockPos pos : room) if (!level.getBlockState(pos).isAir()) run.before.put(pos, level.getBlockState(pos));
        // Stand on the ground, also where it is lower.
        Gate.blocks(facing).forEach((at, block) -> {
            if (at.getY() != 0 || !block.is(Content.GATE_STONE.get())) return;
            List<BlockPos> below = new ArrayList<>();
            BlockPos pos = core.offset(at).below();
            for (int i = 0; i < DEEPEST && free(level.getBlockState(pos)); i++, pos = pos.below()) below.add(pos);
            for (BlockPos one : below) {
                if (!level.getBlockState(one).isAir()) run.before.put(one, level.getBlockState(one));
                run.foundation.add(one);
            }
            // Grass dies under stone.
            if (level.getBlockState(pos).getBlock() instanceof SpreadingSnowyDirtBlock)
                run.before.put(pos, level.getBlockState(pos));
        });
        data.runs.add(run);
        data.setDirty();
        BlockState state = level.getBlockState(core);
        level.setBlock(core, state.setValue(GateCoreBlock.ACTIVE, true), Block.UPDATE_ALL);
        // The room for the doors has to be empty.
        for (BlockPos pos : Gate.swingRoom(core, facing))
            if (run.before.containsKey(pos)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET);
        level.playSound(null, core, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 1, 0.7F);
        level.playSound(null, core, SoundEvents.END_PORTAL_SPAWN, SoundSource.BLOCKS, 0.6F, 0.5F);
        return run;
    }

    // ---- Running ----
    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        FarmData data = FarmData.get(server);
        if (data.runs.isEmpty()) return;
        data.setDirty();
        for (Run run : List.copyOf(data.runs)) {
            ServerLevel level = server.getLevel(run.core.dimension());
            if (level == null) {
                sendHome(server, run, "The gate is gone.");
                remove(server, run);
            } else tick(server, level, run);
        }
    }

    private static void tick(MinecraftServer server, ServerLevel level, Run run) {
        BlockPos core = run.core.pos();
        run.age++;
        run.left--;
        // Nobody is there to watch, so do not take time over it.
        boolean seen = level.isLoaded(core);
        ServerLevel dungeon = server.getLevel(DIMENSION);
        switch (run.phase) {
            case RISE -> {
                layers(level, run, seen, true);
                // A little at a time, so the server does not stop for it. The doors wait until it is done.
                boolean building = dungeon != null && Progress.build(dungeon, run);
                if (!building && (!seen || run.age >= (Gate.TOP + 1) * LAYER + PAUSE)) {
                    for (BlockPos pos : Gate.doorway(core, run.facing))
                        if (Gate.ours(level.getBlockState(pos)))
                            level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET);
                    turn(level, run, true);
                    run.enter(Run.Phase.OPEN);
                }
            }
            case OPEN -> watch(server, run);
            case CLOSE -> {
                if (seen && run.age < Gate.SWING) return;
                for (int x = -4; x <= 4; x++)
                    for (int row = 0; row < Gate.HEIGHT; row++) {
                        BlockPos pos = Gate.at(core, run.facing, x, row, Gate.DOOR);
                        // Not on top of somebody who stands there. The doors are about to go anyway.
                        if (Gate.inArch(x, row)
                                && level.getBlockState(pos).isAir()
                                && level.getEntitiesOfClass(LivingEntity.class, new AABB(pos))
                                        .isEmpty()) level.setBlock(pos, Gate.door(run.facing, x, row), SET);
                    }
                run.enter(Run.Phase.SINK);
            }
            case SINK -> {
                layers(level, run, seen, false);
                if (dungeon != null && run.age % 2 == 0) Progress.clear(dungeon, run);
                if (!seen || run.age > (Gate.TOP + 1) * LAYER) {
                    restore(level, run);
                    remove(server, run);
                    BlockState state = level.getBlockState(core);
                    if (state.is(Content.GATE_CORE.get()))
                        level.setBlock(
                                core,
                                state.setValue(GateCoreBlock.ACTIVE, false).setValue(GateCoreBlock.OPEN, false),
                                Block.UPDATE_ALL);
                }
            }
        }
    }

    /** The next layer whenever it is time for one, or all of them at once. */
    private static void layers(ServerLevel level, Run run, boolean slowly, boolean place) {
        int step = (run.age - 1) / LAYER;
        if (!slowly) for (int y = 0; y <= Gate.TOP; y++) layer(level, run, place ? y : Gate.TOP - y, place);
        else if ((run.age - 1) % LAYER == 0 && step <= Gate.TOP)
            layer(level, run, place ? step : Gate.TOP - step, place);
    }

    /** Places or removes one layer of the gate. */
    private static void layer(ServerLevel level, Run run, int y, boolean place) {
        BlockPos core = run.core.pos();
        if (y == 0 && place)
            for (BlockPos pos : run.foundation)
                level.setBlock(
                        pos,
                        Content.GATE_STONE
                                .get()
                                .defaultBlockState()
                                .setValue(GateStoneBlock.LOOK, GateStoneBlock.Look.MOSSY_STONE_BRICKS),
                        SET);
        int n = 0;
        for (var entry : Gate.blocks(run.facing).entrySet()) {
            if (entry.getKey().getY() != y) continue;
            BlockPos pos = core.offset(entry.getKey());
            BlockState now = level.getBlockState(pos);
            if (place ? !free(now) : !Gate.ours(now)) continue;
            level.setBlock(pos, place ? entry.getValue() : Blocks.AIR.defaultBlockState(), SET);
            if (n++ % 4 == 0)
                level.sendParticles(
                        ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        pos.getX() + 0.5,
                        pos.getY() + 0.5,
                        pos.getZ() + 0.5,
                        1,
                        0.4,
                        0.3,
                        0.4,
                        0.01);
        }
        BlockPos middle = Gate.at(core, run.facing, 0, y, Gate.DOOR);
        if (y % 3 == 0) level.playSound(null, middle, SoundEvents.DEEPSLATE_BRICKS_PLACE, SoundSource.BLOCKS, 3, 0.5F);
        if (y % 6 == 0) level.playSound(null, middle, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 2, 0.5F);
    }

    private static void restore(ServerLevel level, Run run) {
        for (BlockPos pos : run.foundation)
            if (Gate.ours(level.getBlockState(pos))) level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET);
        // From the ground up, so tall plants find their lower half.
        run.before.entrySet().stream()
                .sorted(Comparator.comparingInt(e -> e.getKey().getY()))
                .forEach(e -> {
                    BlockState now = level.getBlockState(e.getKey());
                    if (e.getValue().getBlock() instanceof SpreadingSnowyDirtBlock ? now.is(Blocks.DIRT) : now.isAir())
                        level.setBlock(e.getKey(), e.getValue(), SET);
                });
    }

    private static void turn(ServerLevel level, Run run, boolean open) {
        BlockPos core = run.core.pos(), middle = Gate.at(core, run.facing, 0, 4, Gate.DOOR);
        BlockState state = level.getBlockState(core);
        if (state.is(Content.GATE_CORE.get()))
            level.setBlock(core, state.setValue(GateCoreBlock.OPEN, open), Block.UPDATE_ALL);
        level.playSound(
                null,
                middle,
                open ? SoundEvents.FENCE_GATE_OPEN : SoundEvents.FENCE_GATE_CLOSE,
                SoundSource.BLOCKS,
                3,
                0.5F);
        level.playSound(null, middle, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 3, 0.5F);
        level.playSound(null, middle, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 3, 0.5F);
    }

    /** Ends the run when the time is up or everybody has left. */
    private static void watch(MinecraftServer server, Run run) {
        List<ServerPlayer> online = new ArrayList<>();
        for (UUID id : List.copyOf(run.inside)) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) continue;
            // Left some other way, such as a command.
            if (!player.level().dimension().equals(DIMENSION)) left(run, player);
            else online.add(player);
        }
        run.empty = online.isEmpty() ? run.empty + 1 : 0;
        ServerLevel dungeon = server.getLevel(DIMENSION);
        if (dungeon != null && !online.isEmpty()) Progress.tick(dungeon, run, online);
        if (run.left <= 0) end(server, run, "The ink has dried. The dungeon has closed.");
        else if (run.entered && (run.inside.isEmpty() || run.empty > Config.DungeonOptions.offlineMinutes * 60 * 20))
            end(server, run, "Everyone has left, so the dungeon has closed.");
        else if (run.left % 20 == 0) {
            Config.Dungeon of = Config.dungeon(run.dungeon);
            int rooms = run.layout() == null ? 0 : run.layout().stages.size();
            run.clock.setName(Component.literal((of == null ? "Dungeon" : of.name())
                    + (run.level > 0 ? "   Level " + run.level : "") + "   "
                    + (rooms == 0
                            ? ""
                            : run.stage < rooms ? "Room " + (run.stage + 1) + "/" + rooms + "   " : "Vault open   ")
                    + time(run.left)));
            run.clock.setProgress(Math.clamp(run.left / (Config.DungeonOptions.minutes * 1200F), 0, 1));
            run.clock.setColor(run.left < 5 * 1200 ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.BLUE);
        }
    }

    static String time(int ticks) {
        int seconds = Math.max(0, ticks / 20);
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    /** A player presses a rune. */
    static void press(ServerLevel level, BlockPos pos, ServerPlayer player) {
        Run run = of(player);
        if (run != null && level.dimension().equals(DIMENSION) && Lore.press(level, run, pos, player)) return;
        Room room = run == null || !level.dimension().equals(DIMENSION) ? null : run.room();
        if (room == null || room.puzzle == null || !run.ready || !room.puzzle.press(level, pos)) return;
        Progress.finish(
                level,
                run,
                run.inside.stream()
                        .map(player.server.getPlayerList()::getPlayer)
                        .filter(Objects::nonNull)
                        .toList());
    }

    public static void end(MinecraftServer server, Run run, String why) {
        if (run.phase == Run.Phase.CLOSE || run.phase == Run.Phase.SINK) return;
        sendHome(server, run, why);
        ServerLevel level = server.getLevel(run.core.dimension());
        if (level == null) return;
        turn(level, run, false);
        run.enter(Run.Phase.CLOSE);
        FarmData.get(server).setDirty();
    }

    private static void remove(MinecraftServer server, Run run) {
        ServerLevel dungeon = server.getLevel(DIMENSION);
        while (dungeon != null && Progress.clear(dungeon, run)) {}
        run.clock.removeAllPlayers();
        runs(server).remove(run);
        FarmData.get(server).setDirty();
    }

    /** The tome was broken or blown up: everything goes at once. */
    static void coreRemoved(ServerLevel level, BlockPos core) {
        Run run = at(level, core);
        if (run == null) return;
        sendHome(level.getServer(), run, "The tome is gone, and every word in it. The dungeon went too.");
        for (int y = Gate.TOP; y >= 0; y--) layer(level, run, y, false);
        restore(level, run);
        remove(level.getServer(), run);
    }

    // ---- Players ----
    /** Someone walks into a veil. */
    public static void touch(ServerPlayer player, BlockPos veil) {
        if (player.isSpectator()
                || player.isOnPortalCooldown()
                || BattleRegistry.getBattleByParticipatingPlayer(player) != null) return;
        if (player.level().dimension().equals(DIMENSION)) {
            Run run = of(player);
            if (run == null) return;
            home(player);
            left(run, player);
            return;
        }
        ServerLevel level = player.serverLevel(), dungeon = player.server.getLevel(DIMENSION);
        Run run = runs(player.server).stream()
                .filter(r -> r.phase == Run.Phase.OPEN
                        && r.core.dimension().equals(level.dimension())
                        && r.core.pos().closerThan(veil, 24)
                        && Gate.blocks(r.facing)
                                .getOrDefault(veil.subtract(r.core.pos()), Blocks.AIR.defaultBlockState())
                                .is(Content.GATE_VEIL.get()))
                .findFirst()
                .orElse(null);
        if (run == null || dungeon == null) return;
        Config.Dungeon of = Config.dungeon(run.dungeon);
        // Someone who was inside before may come back.
        if (of != null && !player.isCreative() && !run.deaths.containsKey(player.getUUID())) {
            String locked = run.owner == null
                    ? Badges.of(player.server, player.getUUID()).locked(Config.badgeRules, of, Badges.today())
                    : run.owner.equals(player.getUUID())
                            ? ""
                            : "The first time, everyone has to go alone. This gate rose for somebody else.";
            if (!locked.isEmpty()) {
                player.setPortalCooldown(60);
                say(player, locked);
                return;
            }
        }
        if (run.deaths.getOrDefault(player.getUUID(), 0) >= run.attempts()) {
            player.setPortalCooldown(40);
            say(player, "You have no attempts left in this dungeon.");
            return;
        }
        player.stopRiding();
        recall(player);
        // In front of the tome, looking at the gate.
        BlockPos front = Gate.at(run.core.pos(), run.facing, 0, 0, -2);
        FarmData data = FarmData.get(player.server);
        data.homes.put(
                player.getUUID(),
                new FarmData.Home(
                        GlobalPos.of(level.dimension(), front),
                        run.facing.getOpposite().toYRot()));
        run.inside.add(player.getUUID());
        run.deaths.putIfAbsent(player.getUUID(), 0);
        run.entered = true;
        data.setDirty();
        toStart(player, dungeon, run);
        run.clock.addPlayer(player);
        say(player, "You have " + time(run.left) + " left. Walk back through the light to leave.");
    }

    static void toStart(ServerPlayer player, ServerLevel dungeon, Run run) {
        Vec3 start = DungeonHall.start(run.slot);
        player.setPortalCooldown(40);
        player.teleportTo(dungeon, start.x, start.y, start.z, 0, 0);
        player.resetFallDistance();
        dungeon.playSound(null, player.blockPosition(), SoundEvents.PORTAL_TRAVEL, SoundSource.PLAYERS, 0.2F, 1.4F);
    }

    private static void left(Run run, ServerPlayer player) {
        run.inside.remove(player.getUUID());
        run.clock.removePlayer(player);
        FarmData data = FarmData.get(player.server);
        data.homes.remove(player.getUUID());
        data.setDirty();
    }

    /** Back to where they came from. */
    private static void home(ServerPlayer player) {
        FarmData data = FarmData.get(player.server);
        FarmData.Home home = data.homes.get(player.getUUID());
        ServerLevel level =
                home == null ? null : player.server.getLevel(home.at().dimension());
        player.stopRiding();
        recall(player);
        player.setPortalCooldown(60);
        if (level == null) {
            ServerLevel overworld = player.server.overworld();
            BlockPos spawn = overworld.getSharedSpawnPos();
            player.teleportTo(overworld, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, 0, 0);
        } else {
            BlockPos at = home.at().pos();
            player.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, home.yaw(), 0);
        }
        player.resetFallDistance();
    }

    private static void sendHome(MinecraftServer server, Run run, String why) {
        for (UUID id : List.copyOf(run.inside)) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            // Offline players go home when they come back, see onLogin.
            if (player == null) continue;
            var battle = BattleRegistry.getBattleByParticipatingPlayer(player);
            if (battle != null) battle.stop();
            if (player.level().dimension().equals(DIMENSION)) home(player);
            left(run, player);
            say(player, why);
        }
        run.inside.clear();
        run.clock.removeAllPlayers();
    }

    static void expel(ServerPlayer player, Run run) {
        home(player);
        left(run, player);
        say(player, "The book has no room left for your name. The dungeon has thrown you out.");
    }

    private static void recall(ServerPlayer player) {
        for (Pokemon pokemon : Cobblemon.INSTANCE.getStorage().getParty(player)) pokemon.recall();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !player.level().dimension().equals(DIMENSION)) return;
        Run run = of(player);
        if (run != null) {
            run.clock.addPlayer(player);
            return;
        }
        home(player);
        FarmData data = FarmData.get(player.server);
        data.homes.remove(player.getUUID());
        data.setDirty();
        say(player, "The dungeon closed while you were away.");
    }

    /** Nobody dies in the dungeon and loses their things there: they start again from the entrance. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !player.level().dimension().equals(DIMENSION)) return;
        Run run = of(player);
        if (run == null) return;
        event.setCanceled(true);
        player.removeAllEffects();
        player.setHealth(player.getMaxHealth());
        player.clearFire();
        int left = run.attempts() - run.deaths.merge(player.getUUID(), 1, Integer::sum);
        if (left <= 0) {
            expel(player, run);
            return;
        }
        toStart(player, player.serverLevel(), run);
        say(
                player,
                "The book writes you back at the entrance. " + left + (left == 1 ? " attempt" : " attempts")
                        + " left.");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMobDeath(LivingDeathEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level
                && level.dimension().equals(DIMENSION))
            runs(level.getServer()).forEach(run -> Progress.died(run, event.getEntity()));
    }

    // ---- The dungeon stays as it is ----
    private static boolean kept(LevelAccessor level, Player player) {
        return level instanceof Level l && l.dimension().equals(DIMENSION) && (player == null || !player.isCreative());
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (kept(event.getLevel(), event.getPlayer())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (kept(event.getLevel(), event.getEntity() instanceof Player player ? player : null)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onBucket(PlayerInteractEvent.RightClickItem event) {
        if (event.getItemStack().getItem() instanceof BucketItem && kept(event.getLevel(), event.getEntity()))
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (kept(event.getLevel(), null)) event.getAffectedBlocks().clear();
    }
}
