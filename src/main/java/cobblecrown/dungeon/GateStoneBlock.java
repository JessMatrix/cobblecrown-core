package cobblecrown.dungeon;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The gate's stonework. It looks like ordinary blocks, but nobody can take it: the gate is only a visitor. */
public final class GateStoneBlock extends Block {
    public enum Look implements StringRepresentable {
        STONE_BRICKS,
        MOSSY_STONE_BRICKS,
        CRACKED_STONE_BRICKS,
        ANDESITE,
        CHISELED_STONE_BRICKS,
        STONE_BRICK_WALL_POST,
        POLISHED_DEEPSLATE,
        DEEPSLATE_TILES,
        RED_TERRACOTTA,
        CALCITE,
        POLISHED_BLACKSTONE,
        SEA_LANTERN,
        SOUL_LANTERN;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final EnumProperty<Look> LOOK = EnumProperty.create("look", Look.class);
    private static final VoxelShape POST = box(4, 0, 4, 12, 16, 12), LANTERN = box(5, 0, 5, 11, 9, 11);

    public GateStoneBlock(Properties properties) {
        super(properties.lightLevel(
                s -> s.getValue(LOOK) == Look.SEA_LANTERN ? 15 : s.getValue(LOOK) == Look.SOUL_LANTERN ? 10 : 0));
        registerDefaultState(defaultBlockState().setValue(LOOK, Look.STONE_BRICKS));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LOOK);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(LOOK)) {
            case STONE_BRICK_WALL_POST -> POST;
            case SOUL_LANTERN -> LANTERN;
            default -> Shapes.block();
        };
    }

    @Override
    protected boolean useShapeForLightOcclusion(BlockState state) {
        return state.getValue(LOOK) == Look.STONE_BRICK_WALL_POST || state.getValue(LOOK) == Look.SOUL_LANTERN;
    }
}
