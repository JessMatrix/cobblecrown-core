package cobblecrown.dungeon;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** An Unown letter that players press in the dungeon's puzzles: the two halves of a standing stone, or a plaque on a wall. */
public final class RuneBlock extends Block {
    public enum Form implements StringRepresentable {
        BASE,
        STONE,
        PLATE;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** The colours of the stone and of its glow. */
    public enum Hue implements StringRepresentable {
        DEEP(0xAEB4C0, 0x7FF0E0),
        EMBER(0x8A7A80, 0xFFA63C),
        CRIMSON(0xA8686A, 0xFF5A48),
        VOID(0xD9DDA0, 0xD77BFF),
        SEA(0x86B8AC, 0x66E8FF),
        SAND(0xDCC48E, 0xFFD24A),
        FROST(0xB4C6DA, 0x9AD8FF),
        WILD(0xA4B48C, 0x9CFF66);
        public final int stone, glow;

        Hue(int stone, int glow) {
            this.stone = stone;
            this.glow = glow;
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Hue of(String name) {
            for (Hue hue : values()) if (hue.getSerializedName().equals(name)) return hue;
            return DEEP;
        }
    }

    public static final IntegerProperty GLYPH =
            IntegerProperty.create("glyph", 0, Puzzle.LETTERS.length() + Puzzle.LOST.length() - 1);
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    public static final EnumProperty<Form> FORM = EnumProperty.create("form", Form.class);
    public static final EnumProperty<Hue> HUE = EnumProperty.create("hue", Hue.class);
    /** Where it looks, in steps of 45 degrees from south. */
    public static final IntegerProperty ROTATION = IntegerProperty.create("rotation", 0, 7);

    private static final VoxelShape STANDING = box(2, 0, 2, 14, 16, 14);
    private static final VoxelShape[] PLATES = {
        box(1, 1, 0, 15, 15, 3), box(13, 1, 1, 16, 15, 15), box(1, 1, 13, 15, 15, 16), box(0, 1, 1, 3, 15, 15)
    };

    public RuneBlock(Properties properties) {
        super(properties.lightLevel(s -> s.getValue(LIT) && s.getValue(FORM) != Form.BASE ? 13 : 0));
        registerDefaultState(defaultBlockState()
                .setValue(GLYPH, 0)
                .setValue(LIT, false)
                .setValue(FORM, Form.STONE)
                .setValue(HUE, Hue.DEEP)
                .setValue(ROTATION, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(GLYPH, LIT, FORM, HUE, ROTATION);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FORM) == Form.PLATE ? PLATES[state.getValue(ROTATION) / 2] : STANDING;
    }

    @Override
    protected VoxelShape getCollisionShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FORM) == Form.PLATE ? Shapes.empty() : STANDING;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server && player instanceof ServerPlayer user)
            Dungeons.press(server, state.getValue(FORM) == Form.BASE ? pos.above() : pos, user);
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(LIT) || state.getValue(FORM) == Form.BASE) return;
        for (int i = 0; i < 2; i++)
            level.addParticle(
                    ParticleTypes.END_ROD,
                    pos.getX() + random.nextDouble() * 1.4 - 0.2,
                    pos.getY() + random.nextDouble(),
                    pos.getZ() + random.nextDouble() * 1.4 - 0.2,
                    0,
                    0.02 + random.nextDouble() * 0.03,
                    0);
    }
}
