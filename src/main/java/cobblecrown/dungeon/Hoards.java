package cobblecrown.dungeon;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.Content;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Treasure in the structures that lost their boss. */
public final class Hoards {
    private static final Map<ServerLevel, ArrayDeque<ChunkPos>> WAITING = new WeakHashMap<>();

    private Hoards() {}

    @SubscribeEvent
    public static void onChunk(ChunkEvent.Load event) {
        if (!event.isNewChunk()
                || !Config.BossOptions.onlyInDungeons
                || !(event.getLevel() instanceof ServerLevel level)
                || !event.getChunk().hasAnyStructureReferences()) return;
        // The world must not be touched while a chunk loads.
        synchronized (WAITING) {
            WAITING.computeIfAbsent(level, l -> new ArrayDeque<>())
                    .add(event.getChunk().getPos());
        }
    }

    @SubscribeEvent
    public static void onTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ChunkPos chunk;
        synchronized (WAITING) {
            ArrayDeque<ChunkPos> waiting = WAITING.get(level);
            chunk = waiting == null ? null : waiting.poll();
        }
        if (chunk == null || level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) return;
        var ids = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (StructureStart start : level.structureManager()
                .startsForStructure(
                        chunk, s -> Config.BossOptions.hoardStructures.contains(String.valueOf(ids.getKey(s)))))
            if (start.isValid() && new ChunkPos(start.getBoundingBox().getCenter()).equals(chunk))
                place(level, chunk, start.getBoundingBox(), String.valueOf(ids.getKey(start.getStructure())));
    }

    /** On a floor as close to the middle of the structure as there is one in this chunk. */
    public static BlockPos place(ServerLevel level, ChunkPos chunk, BoundingBox box, String structure) {
        BlockPos middle = box.getCenter(), best = null;
        for (BlockPos pos : BlockPos.betweenClosed(
                chunk.getMinBlockX(),
                Math.max(box.minY(), level.getMinBuildHeight() + 1),
                chunk.getMinBlockZ(),
                chunk.getMaxBlockX(),
                Math.min(box.maxY() + 1, level.getMaxBuildHeight() - 2),
                chunk.getMaxBlockZ())) {
            if (!box.inflatedBy(1).isInside(pos) || best != null && best.distSqr(middle) <= pos.distSqr(middle))
                continue;
            if (empty(level.getBlockState(pos))
                    && empty(level.getBlockState(pos.above()))
                    && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP))
                best = pos.immutable();
        }
        if (best == null) {
            CobbleCrown.LOG.warn("No room for the treasure in {} at {}", structure, middle);
            return null;
        }
        chest(level, best, Direction.Plane.HORIZONTAL.getRandomDirection(level.random), Config.BossOptions.hoardLoot);
        CobbleCrown.LOG.debug("Treasure in {} at {}", structure, best);
        return best;
    }

    private static boolean empty(BlockState state) {
        return state.isAir() || state.is(Blocks.WATER) && state.getFluidState().isSource();
    }

    /** A chest with this loot. With Lootr every player gets their own. */
    public static void chest(ServerLevel level, BlockPos pos, Direction facing, String loot) {
        Block block = Content.altarBlock(Config.BossOptions.chest);
        BlockState state = (block == Blocks.AIR ? Blocks.CHEST : block).defaultBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        if (state.hasProperty(BlockStateProperties.WATERLOGGED))
            state = state.setValue(
                    BlockStateProperties.WATERLOGGED, level.getFluidState(pos).is(Fluids.WATER));
        level.setBlock(pos, state, Block.UPDATE_ALL);
        RandomizableContainer.setBlockEntityLootTable(
                level, level.random, pos, ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.parse(loot)));
    }
}
