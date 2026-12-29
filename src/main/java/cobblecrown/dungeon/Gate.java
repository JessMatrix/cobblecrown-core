package cobblecrown.dungeon;

import cobblecrown.Content;
import cobblecrown.dungeon.GateStoneBlock.Look;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The shape of the dungeon gate: a stone gatehouse with two great doors and a veil of light behind them.
 * Everything is measured from the tome in front of it, with the gate to the south and its front facing north.
 */
public final class Gate {
    /** The doorway is this wide and high, in blocks. */
    public static final int WIDTH = 9, HEIGHT = 15;
    /** How long the doors take to swing, in ticks. */
    public static final int SWING = 60;
    /** From the tome to the doors, which hang in the front wall, and to the veil right behind them. */
    public static final int DOOR = 5, VEIL = DOOR + 1;
    /** The highest layer of the gate. The ground it stands on is below layer 0. */
    public static final int TOP = 29;

    private static final int BACK = DOOR + 3, WALL_TOP = 19, TOWER = 11, TOWER_TOP = 20;

    /** Every block of the gate, turned to each direction. */
    private static final Map<Direction, Map<BlockPos, BlockState>> BLOCKS = new HashMap<>();

    private Gate() {}

    /** Whether the doorway is open here. x is measured from its middle. The door textures have the same shape. */
    public static boolean inArch(int x, int row) {
        return row >= 0 && row < HEIGHT && Math.abs(x) <= (row <= 12 ? 4 : row == 13 ? 3 : 2);
    }

    /** Next to the doorway, or on its corner. */
    private static boolean aroundArch(int x, int row) {
        if (row < 0 || inArch(x, row)) return false;
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) if (inArch(x + dx, row + dy)) return true;
        return false;
    }

    /** Always the same number from 0 to 99 for the same spot. */
    static int chance(int x, int y, int z) {
        int h = x * 73428767 ^ y * 912931 ^ z * 42317861;
        h = (h ^ h >>> 13) * 1274126177;
        return Math.floorMod(h ^ h >>> 16, 100);
    }

    /** Old stone, with more moss near the ground. */
    private static Look stone(int x, int y, int z) {
        int n = chance(x, y, z), moss = 9 + Math.max(0, 16 - y * 2);
        return n < moss
                ? Look.MOSSY_STONE_BRICKS
                : n < moss + 17 ? Look.CRACKED_STONE_BRICKS : n < moss + 26 ? Look.ANDESITE : Look.STONE_BRICKS;
    }

    private static Map<BlockPos, Look> design() {
        Map<BlockPos, Look> d = new HashMap<>();
        // The gatehouse, hollow.
        for (int x = -8; x <= 8; x++)
            for (int z = DOOR; z <= BACK; z++) {
                boolean shell = Math.abs(x) == 8 || z == DOOR || z == BACK;
                for (int y = 0; y <= WALL_TOP; y++) {
                    if (inArch(x, y) && z < BACK) continue;
                    if (shell || aroundArch(x, y)) put(d, x, y, z, stone(x, y, z));
                }
                // A stepped roof.
                for (int y = WALL_TOP + 1; y <= WALL_TOP + 8; y++) {
                    int half = WALL_TOP + 8 - y;
                    if (Math.abs(x) == half) put(d, x, y, z, Look.DEEPSLATE_TILES);
                    else if (Math.abs(x) < half && (z == DOOR || z == BACK)) put(d, x, y, z, stone(x, y, z));
                }
            }
        put(d, 0, WALL_TOP + 9, DOOR, Look.STONE_BRICK_WALL_POST);
        put(d, 0, WALL_TOP + 9, BACK, Look.STONE_BRICK_WALL_POST);
        // In front of the wall: the door frame, pillars, a ledge, and a great Poke Ball.
        int front = DOOR - 1;
        for (int x = -8; x <= 8; x++) {
            for (int row = 0; row <= HEIGHT; row++)
                if (aroundArch(x, row)) put(d, x, row, front, Look.POLISHED_DEEPSLATE);
            put(d, x, WALL_TOP, front, Look.DEEPSLATE_TILES);
        }
        for (int side : new int[] {-7, 7})
            for (int y = 0; y < WALL_TOP; y++)
                put(
                        d,
                        side,
                        y,
                        front,
                        y == 0 || y == 9 || y == WALL_TOP - 1 ? Look.CHISELED_STONE_BRICKS : stone(side, y, front));
        for (int x = -3; x <= 3; x++)
            for (int y = -3; y <= 3; y++) {
                double far = Math.sqrt(x * x + y * y);
                if (far < 3.7)
                    put(
                            d,
                            x,
                            WALL_TOP + 1 + y,
                            front,
                            far < 0.5
                                    ? Look.SEA_LANTERN
                                    : far > 2.9 || y == 0 || far < 1.2
                                            ? Look.POLISHED_BLACKSTONE
                                            : y > 0 ? Look.RED_TERRACOTTA : Look.CALCITE);
            }
        // Two round towers. One has lost its top.
        for (int side : new int[] {-1, 1})
            for (int dx = -2; dx <= 2; dx++)
                for (int dz = -2; dz <= 2; dz++) {
                    int x = side * TOWER + dx,
                            z = DOOR + 1 + dz,
                            across = Math.abs(dx) + Math.abs(dz),
                            far = Math.max(Math.abs(dx), Math.abs(dz));
                    if (across == 4) continue;
                    if (far == 2) {
                        int top = side > 0 ? TOWER_TOP : 14 + chance(x, 0, z) % 4;
                        for (int y = 0; y <= top; y++) {
                            boolean slit = dx == 0 && dz == -2;
                            if (slit && (y == 7 || y == 13)) put(d, x, y, z, Look.SOUL_LANTERN);
                            else if (!slit || y != 8 && y != 14)
                                put(d, x, y, z, y == 0 || y == 10 ? Look.POLISHED_DEEPSLATE : stone(x, y, z));
                        }
                    } else {
                        // Behind the lanterns, and the broken tower's floor.
                        if (side < 0) put(d, x, 14, z, stone(x, 14, z));
                        if (dx == 0 && dz == -1)
                            for (int y : new int[] {7, 8, 13, 14}) put(d, x, y, z, Look.POLISHED_BLACKSTONE);
                    }
                    if (side < 0) continue;
                    put(d, x, TOWER_TOP + 1, z, Look.DEEPSLATE_TILES);
                    if (across <= 2) put(d, x, TOWER_TOP + 2, z, Look.DEEPSLATE_TILES);
                    if (far <= 1) put(d, x, TOWER_TOP + 3, z, Look.DEEPSLATE_TILES);
                    if (across <= 1) for (int y = 4; y <= 5; y++) put(d, x, TOWER_TOP + y, z, Look.DEEPSLATE_TILES);
                    if (far == 0) {
                        put(d, x, TOWER_TOP + 6, z, Look.DEEPSLATE_TILES);
                        put(d, x, TOWER_TOP + 7, z, Look.STONE_BRICK_WALL_POST);
                    }
                }
        // Stones that fell off it, and two lamps beside the doors.
        for (int[] at :
                new int[][] {{-11, 0, 2}, {-9, 0, 3}, {-10, 0, 3}, {-12, 0, 3}, {-11, 0, 3}, {-11, 1, 3}, {-13, 0, 2}})
            put(d, at[0], at[1], at[2], stone(at[0], at[1], at[2]));
        for (int side : new int[] {-6, 6}) {
            put(d, side, 0, 1, Look.CHISELED_STONE_BRICKS);
            put(d, side, 1, 1, Look.STONE_BRICK_WALL_POST);
            put(d, side, 2, 1, Look.SOUL_LANTERN);
        }
        return d;
    }

    private static void put(Map<BlockPos, Look> design, int x, int y, int z, Look look) {
        design.put(new BlockPos(x, y, z), look);
    }

    static Rotation rotation(Direction facing) {
        return switch (facing) {
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    /** A place measured from the tome of a gate that faces this way. */
    public static BlockPos at(BlockPos core, Direction facing, int x, int y, int z) {
        return core.offset(new BlockPos(x, y, z).rotate(rotation(facing)));
    }

    /** Every block of a gate that faces this way, measured from its tome: the stones, the veil and the closed doors. */
    public static synchronized Map<BlockPos, BlockState> blocks(Direction facing) {
        return BLOCKS.computeIfAbsent(facing, f -> {
            Map<BlockPos, BlockState> all = new HashMap<>();
            design().forEach((pos, look) -> all.put(
                    pos.rotate(rotation(f)),
                    Content.GATE_STONE.get().defaultBlockState().setValue(GateStoneBlock.LOOK, look)));
            for (int x = -4; x <= 4; x++)
                for (int row = 0; row < HEIGHT; row++)
                    if (inArch(x, row)) {
                        all.put(at(BlockPos.ZERO, f, x, row, DOOR), door(f, x, row));
                        all.put(at(BlockPos.ZERO, f, x, row, VEIL), veil(f, x, row));
                    }
            return Map.copyOf(all);
        });
    }

    static BlockState door(Direction facing, int x, int row) {
        return Content.GATE_DOOR
                .get()
                .defaultBlockState()
                .setValue(GateDoorBlock.FACING, facing)
                .setValue(GateDoorBlock.COL, 4 - x)
                .setValue(GateDoorBlock.ROW, row);
    }

    static BlockState veil(Direction facing, int x, int row) {
        return Content.GATE_VEIL
                .get()
                .defaultBlockState()
                .setValue(GateVeilBlock.FACING, facing)
                .setValue(GateVeilBlock.COL, 4 - x & 3)
                .setValue(GateVeilBlock.ROW, row & 3);
    }

    /** Where the closed doors are. */
    static List<BlockPos> doorway(BlockPos core, Direction facing) {
        List<BlockPos> all = new ArrayList<>();
        for (int x = -4; x <= 4; x++)
            for (int row = 0; row < HEIGHT; row++) if (inArch(x, row)) all.add(at(core, facing, x, row, DOOR));
        return all;
    }

    /** The room the doors swing through, which has to be clear as well. */
    static List<BlockPos> swingRoom(BlockPos core, Direction facing) {
        List<BlockPos> all = new ArrayList<>();
        for (int x = -4; x <= 4; x++)
            for (int row = 0; row < HEIGHT; row++)
                for (int z = 1; z < DOOR; z++) if (inArch(x, row)) all.add(at(core, facing, x, row, z));
        return all;
    }

    static boolean ours(BlockState state) {
        return state.is(Content.GATE_STONE.get())
                || state.is(Content.GATE_DOOR.get())
                || state.is(Content.GATE_VEIL.get());
    }
}
