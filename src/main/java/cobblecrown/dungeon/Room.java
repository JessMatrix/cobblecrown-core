package cobblecrown.dungeon;

import cobblecrown.Config;
import cobblecrown.Content;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * One cave, or the tunnel to the next one. It is planned in its own coordinates: z runs from the entrance (0) to the far end, x to the right, and the floor is y 0.
 * The rock is hollowed out by a few round chambers with rough walls. Whatever a puzzle needs is always kept free.
 * Its shape is one of a few, dealt out by Layout so that neighbours differ, and it gets a few kinds of scenery on top.
 * A cave with side caves is one puzzle together with them.
 * Everything random in it comes from its seed, so it is the same again after a restart.
 */
public final class Room {
    public enum Kind {
        /** The way from one room to the next, or to a side cave. */
        TUNNEL(8, 26),
        /** In a boss dungeon waves of monsters, in a badge trial a battle against a keeper. */
        FIGHT(11, 30),
        /** The last room: the boss, or the warden. */
        ARENA(20, 46),
        /** The chests and the way home. */
        VAULT(4, 11),
        /** A side cave. */
        DEN(7, 17),
        /** Waves of monsters in a badge trial. */
        COMBAT(11, 30),
        /** Monsters keep coming until the time is up. */
        SURVIVAL(16, 42),
        /** Repeat the order in which the runes light up. */
        ECHO(11, 30),
        /** Light all runes. Each one also changes its neighbours. */
        LIGHTS(11, 30),
        /** Jump from pillar to pillar. */
        JUMP(10, 44),
        /** Balance along narrow beams. */
        BEAMS(10, 44),
        /** Jump over stones that fall soon after. */
        CRUMBLE(10, 44),
        /** Find all runes. */
        SEEK(11, 30),
        /** Find the rune in a maze. */
        MAZE(10, 34),
        /** Remember which tiles hold. */
        PATH(10, 34),
        /** Press the runes by the height of their crystals. */
        ORDER(11, 30),
        /** Press the runes that are shown in the side caves. */
        CODE(11, 30),
        /** Press the runes in pairs. */
        TWINS(11, 30);

        /** How far it reaches to each side and to the back, more or less. */
        public final int half, length;

        Kind(int half, int length) {
            this.half = half;
            this.length = length;
        }

        public boolean puzzle() {
            return ordinal() >= ECHO.ordinal();
        }

        /** Whether its runes stand anywhere in the cave. */
        boolean scattered() {
            return puzzle() && !parkour() && this != MAZE && this != PATH;
        }

        /** Whether it is about jumping. */
        public boolean parkour() {
            return this == JUMP || this == BEAMS || this == CRUMBLE;
        }

        /** Whether monsters come here. In a badge trial a FIGHT is a battle against a keeper instead. */
        public boolean monsters() {
            return this == COMBAT || this == SURVIVAL;
        }

        /** Two rooms with the same number feel alike. */
        int sort() {
            return parkour() ? -1 : monsters() ? -2 : ordinal();
        }

        /** Whether the puzzle can reach into side caves. */
        public boolean wide() {
            return this == SEEK || this == ORDER || this == CODE || this == TWINS;
        }
    }

    /** The shape of a cave: round, a high crack, low with many pillars, with an opening far above, or with steps along the walls. */
    private enum Form {
        GROTTO,
        CANYON,
        HALLS,
        SHAFT,
        TERRACES
    }

    /** The shape of a tunnel: winding, steep, with a wider middle, high and narrow, or around a few pillars. */
    private enum Way {
        WINDING,
        STEEP,
        WIDENING,
        CRACK,
        PILLARS
    }

    private enum Scenery {
        STREAM,
        CRYSTALS,
        BOULDERS,
        STALAGMITES,
        RIBS,
        RUINS,
        LEDGES,
        MOUNDS
    }

    public static final int FORMS = 5;

    /** A place in a cave, and which way it looks. */
    record Spot(Room room, BlockPos at, int dx, int dz) {}

    private record Chamber(double x, double z, double wide, double deep, double high) {}

    private static final int SET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE,
            DOOR = 2,
            DOOR_HEIGHT = 5,
            WATER = 14,
            PIT = 9,
            MARGIN = 5,
            PART = 1500;

    public final Kind kind;
    public final Config.Dungeon dungeon;
    public final int half, length, height, exit;
    public final boolean water, tall;
    /** Blocks that belong to the puzzle. */
    public final Map<BlockPos, BlockState> things = new HashMap<>();
    /** Null in rooms without a puzzle, and before carve(). */
    public Puzzle puzzle;

    private final BlockPos at;
    private final Direction dir, right;
    private final long seed;
    /** How much higher the end of a tunnel is than its beginning. */
    private final int climb;

    private final Form form;
    private final Way way;
    private final Set<Scenery> scenery = EnumSet.noneOf(Scenery.class);
    /** Where side caves begin: left, right. */
    private final boolean[] branch = new boolean[2];
    /** The tunnels and side caves that belong to this one. */
    public final List<Room> dens = new ArrayList<>();
    /** Whether this side cave is not part of a puzzle, but holds a chest for those who look around. */
    boolean secret;
    /** Whether the way to a side cave is walled up, until a player presses the mark on the wall. */
    private final boolean[] closed = new boolean[2];
    /** The mark, and the rock behind it that goes away. Null and empty in most rooms. */
    public BlockPos mark;

    public final List<BlockPos> plug = new ArrayList<>();
    /** The lost letter in this side cave as a glyph, or -1. */
    public int letter = -1;
    /** The cave that this one belongs to, or null. */
    private Room hub;
    /** Scenery that has replaced air, and the stream, which has replaced the floor. */
    private final Map<BlockPos, BlockState> decor = new HashMap<>();
    /** The rock most of the walls are made of. */
    private final int common;

    private final List<Chamber> chambers = new ArrayList<>();
    private BitSet open;
    private volatile boolean done;
    /** Every block of it, except air. */
    private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();

    private List<Map.Entry<BlockPos, BlockState>> order;
    /** The middle of a tunnel, from its beginning to its end. */
    private final List<BlockPos> path = new ArrayList<>();

    /** @param exit where the way on is: -1 left, 0 ahead, 1 right */
    public Room(Kind kind, Config.Dungeon dungeon, BlockPos at, Direction dir, int length, int exit, long seed) {
        this.kind = kind;
        this.dungeon = dungeon;
        this.at = at;
        this.dir = dir;
        this.exit = exit;
        this.length = length;
        this.seed = seed;
        right = dir.getClockWise();
        // A bend needs room to the side.
        half = kind == Kind.TUNNEL && exit != 0 ? 12 : kind.half;
        water = kind == Kind.ARENA && dungeon.arena().equals("water");
        tall = kind == Kind.ARENA && dungeon.arena().equals("tall");
        int shape = (int) Math.floorMod(seed, (long) FORMS), dice = (int) Math.floorMod(seed >>> 16, 1000L);
        way = Way.values()[shape];
        // Whatever needs height or the whole floor is not put under a low roof or in a narrow crack.
        Form wish = Form.values()[shape];
        boolean strict = kind.parkour() || kind == Kind.PATH || kind == Kind.MAZE || kind == Kind.ARENA;
        form = kind == Kind.VAULT || water || tall
                ? Form.GROTTO
                : wish == Form.CANYON && (strict || kind == Kind.DEN)
                        ? Form.SHAFT
                        : wish == Form.HALLS && (strict || kind == Kind.ORDER) ? Form.TERRACES : wish;
        // Mostly deeper into the earth, and only sometimes level or up again.
        int up = way == Way.STEEP ? Math.min(8 + dice % 7, length * 2 / 5) : dice % 5 == 0 ? 0 : 2 + dice % 5;
        climb = kind != Kind.TUNNEL ? 0 : at.getY() > 165 || at.getY() > 65 && dice / 10 % 10 < 7 ? -up : up;
        common = dungeon.theme().walls().size() > 1 && dice % 3 == 0 ? 1 : 0;
        height = switch (kind) {
            case TUNNEL -> 14 + Math.max(0, climb);
            case VAULT -> 7;
            case ARENA -> tall ? 78 : form == Form.SHAFT ? 34 : 22;
            default ->
                switch (form) {
                    case CANYON -> 24;
                    case SHAFT -> 30;
                    case HALLS -> 10;
                    default -> 13 + dice % 4;
                };
        };
    }

    // ---- Places ----
    public BlockPos pos(int x, int y, int z) {
        return at.relative(dir, z).relative(right, x).above(y);
    }

    public BlockPos pos(BlockPos local) {
        return pos(local.getX(), local.getY(), local.getZ());
    }

    public BlockPos local(BlockPos pos) {
        BlockPos d = pos.subtract(at);
        return new BlockPos(
                d.getX() * right.getStepX() + d.getZ() * right.getStepZ(),
                d.getY(),
                d.getX() * dir.getStepX() + d.getZ() * dir.getStepZ());
    }

    /** Whether this place is in the cave or in one of its side caves. */
    public boolean inside(BlockPos pos) {
        for (Room den : dens) if (den.inside(pos)) return true;
        BlockPos l = local(pos);
        return Math.abs(l.getX()) < wall()
                && l.getZ() >= 1
                && l.getZ() <= length
                && l.getY() > bottom()
                && l.getY() <= height;
    }

    /** Just inside the entrance. */
    public Vec3 start() {
        return Vec3.atBottomCenterOf(pos(0, 1, 2));
    }

    public float yaw() {
        return dir.toYRot();
    }

    /** Whether falling under the floor puts players back at the entrance. */
    public boolean pit() {
        return kind.parkour() || kind == Kind.PATH;
    }

    /** Whether there is no floor here: the drop under the jumps, or the pool. */
    private boolean hollow(int z) {
        return (pit() || water) && z > 5 && z < length - 4;
    }

    /** The last x and the lowest y, where there is always rock. */
    private int wall() {
        return half + MARGIN;
    }

    private int bottom() {
        return water ? -WATER : pit() ? -PIT : kind == Kind.TUNNEL ? Math.min(0, climb) - 1 : -2;
    }

    private int last() {
        return kind == Kind.TUNNEL && exit == 0 ? length - 1 : length + 1;
    }

    public BoundingBox box() {
        return BoundingBox.fromCorners(pos(-wall(), bottom(), 0), pos(wall(), height + 1, last()));
    }

    /** Where the next cave or tunnel begins, and which way it runs. */
    public BlockPos next() {
        return kind == Kind.TUNNEL && exit == 0
                ? pos(0, climb, length)
                : exit == 0 ? pos(0, 0, length + 2) : pos(exit * (wall() + 1), climb, length - 3);
    }

    public Direction nextDir() {
        return exit == 0 ? dir : exit < 0 ? right.getOpposite() : right;
    }

    /** Adds a side cave on the left (0) or right (1), at the end of a tunnel of its own. Only before carve(). */
    public List<Room> branch(int side, int tunnel, int bend, long seed) {
        branch[side] = true;
        Direction way = side == 0 ? right.getOpposite() : right;
        Room to = new Room(
                Kind.TUNNEL, dungeon, pos((side * 2 - 1) * (wall() + 1), 0, middle()), way, tunnel, bend, seed);
        Room den = new Room(Kind.DEN, dungeon, to.next(), to.nextDir(), Kind.DEN.length, 0, seed / 7);
        to.hub = this;
        den.hub = this;
        dens.add(to);
        dens.add(den);
        return List.of(to, den);
    }

    /** The same, but nobody can see it, and there is a lost letter in it. */
    List<Room> hide(int side, int tunnel, int bend, int glyph, long seed) {
        closed[side] = true;
        List<Room> parts = branch(side, tunnel, bend, seed);
        dens.getLast().letter = glyph;
        return parts;
    }

    private int middle() {
        return length / 2;
    }

    /** Inside the short passage at the entrance or the exit. It is five wide with round corners. */
    private boolean passage(int x, int y, int z) {
        if (kind == Kind.TUNNEL || y < 1 || y > DOOR_HEIGHT) return false;
        int wide = y == DOOR_HEIGHT ? DOOR - 1 : DOOR;
        if (z <= 5 && Math.abs(x) <= wide) return true;
        if (kind == Kind.DEN) return false;
        if (branch[x < 0 ? 0 : 1] && x != 0 && Math.abs(z - middle()) <= wide) return true;
        if (kind == Kind.VAULT) return z < length && Math.abs(x) <= wide || z == length && Math.abs(x) <= 1 && y <= 4;
        return exit == 0 ? z >= length - 6 && Math.abs(x) <= wide : x * exit >= 0 && Math.abs(z - (length - 3)) <= wide;
    }

    /** The bars, or the stones around them. */
    private boolean gate(int x, int z) {
        return kind != Kind.TUNNEL
                && kind != Kind.VAULT
                && kind != Kind.DEN
                && (exit == 0 ? z == length + 1 : x == exit * wall());
    }

    private boolean frame(int x, int y, int z) {
        return gate(x, z) && y >= 0 && y <= DOOR_HEIGHT + 1 && Math.abs(exit == 0 ? x : z - (length - 3)) <= DOOR + 1;
    }

    // ---- Carving ----
    private int index(int x, int y, int z) {
        int wide = wall() * 2 + 1;
        return ((y - bottom()) * (last() + 1) + z) * wide + x + wall();
    }

    private boolean open(int x, int y, int z) {
        return Math.abs(x) <= wall()
                && y >= bottom()
                && y <= height + 1
                && z >= 0
                && z <= last()
                && open.get(index(x, y, z));
    }

    /** Smooth noise from -1 to 1. Bumps are about as large as size. */
    private double noise(double x, double y, double z, double size, int salt) {
        x /= size;
        y /= size;
        z /= size;
        int ix = Mth.floor(x), iy = Mth.floor(y), iz = Mth.floor(z);
        double fx = Mth.smoothstep(x - ix), fy = Mth.smoothstep(y - iy), fz = Mth.smoothstep(z - iz), sum = 0;
        for (int i = 0; i < 8; i++) {
            int dx = i & 1, dy = i >> 1 & 1, dz = i >> 2;
            sum += dice(ix + dx, iy + dy, iz + dz, salt)
                    * (dx == 1 ? fx : 1 - fx)
                    * (dy == 1 ? fy : 1 - fy)
                    * (dz == 1 ? fz : 1 - fz);
        }
        return sum * 2 - 1;
    }

    /** From 0 to 1, always the same for the same place. */
    private double dice(int x, int y, int z, int salt) {
        long n = x * 0x9E3779B97F4A7C15L
                + y * 0xC2B2AE3D27D4EB4FL
                + z * 0x165667B19E3779F9L
                + salt * 0xD6E8FEB86659FD93L
                + seed;
        n = (n ^ n >>> 30) * 0xBF58476D1CE4E5B9L;
        n = (n ^ n >>> 27) * 0x94D049BB133111EBL;
        return (n >>> 40) / (double) (1 << 24);
    }

    /** What the puzzle needs, so nothing may stand there. */
    private boolean needed(int x, int y, int z) {
        int side = Math.abs(x);
        if (y < 1) return false;
        return switch (kind) {
            case MAZE -> side <= 10 && z >= 1 && z <= length - 3 && y <= 5;
            case JUMP, BEAMS, CRUMBLE, PATH -> side <= 9 && z >= 4 && z <= length - 2 && y <= 9;
            case ARENA -> side <= 12 && z >= 6 && z <= length - 6 && y <= 9;
            case VAULT -> side <= 3 && z >= 2 && z < length && y <= 4;
            case DEN -> side <= 2 && z <= 11 && y <= 4;
            default ->
                (side <= 3 && z >= 3 && z <= length - 3
                                || dens.size() > 0 && Math.abs(z - middle()) <= 2 && side <= half)
                        && y <= 4;
        };
    }

    private void plan(Random random) {
        double middle = length / 2.0 + 0.5, high = height - 1;
        if (kind == Kind.VAULT) {
            chambers.add(new Chamber(0, 6, 6.5, 6, 6));
            return;
        }
        double wide = half + (kind == Kind.MAZE || pit() ? 4 : form == Form.TERRACES ? 3.5 : 2.5);
        chambers.add(
                new Chamber(0, middle, wide, length / 2.0 + (kind == Kind.MAZE || pit() ? 3 : 1), tall ? 120 : high));
        if (tall || water) return;
        // More chambers that run into the first one, so no two caves have the same outline.
        for (int i = 0; i < 3 + random.nextInt(3); i++) {
            double r = half * (0.45 + random.nextDouble() * 0.4);
            chambers.add(new Chamber(
                    (random.nextInt(2) * 2 - 1) * half * (0.5 + random.nextDouble() * 0.35),
                    5 + random.nextDouble() * (length - 10),
                    r,
                    r * (0.8 + random.nextDouble() * 0.6),
                    high * (0.5 + random.nextDouble() * 0.5)));
        }
    }

    /** Above 0 in the open, and larger the farther from the walls. */
    private double space(int x, int y, int z) {
        double best = -9, up = Math.max(0, y - 1);
        if (form == Form.CANYON) {
            double calm = Math.min(1, Math.min(z, length - z) / 6.0);
            double middle = Math.sin(z * 0.24 + dice(3, 0, 0, 7) * 6) * 3.5 * calm;
            best = Math.min(
                    1 - Math.abs(x - middle) / (8.5 - 5.5 * y / height),
                    Math.min(Math.min(z - 0.5, length + 0.5 - z) / 4.0, (height - y) / 5.0));
        } else if (form == Form.HALLS) {
            for (Chamber c : chambers)
                best = Math.max(best, 1 - Math.hypot((x - c.x) / (c.wide + 1), (z - c.z) / (c.deep + 1)));
            best = Math.min(best, (6.5 + noise(x, 0, z, 7, 12) * 2.5 - y) / 4);
        } else
            for (Chamber c : chambers) {
                double dx = (x - c.x) / c.wide, dy = up / c.high, dz = (z - c.z) / c.deep;
                if (form == Form.SHAFT && !tall) dy = up / 13.0;
                best = Math.max(best, 1 - Math.sqrt(dx * dx + dy * dy + dz * dz));
            }
        if (form == Form.SHAFT && y > 4)
            best = Math.max(
                    best, Math.min(1 - Math.hypot(x - shaftX(), z - middle()) / (half * 0.42 + 1), (height - y) / 2.0));
        return best + noise(x, y, z, 6, 1) * (tall ? 0.1 : 0.17) + noise(x, y, z, 2.7, 2) * 0.05;
    }

    private double shaftX() {
        return (dice(4, 0, 0, 7) - 0.5) * half * 0.6;
    }

    /** How high the ground is along the walls. */
    private double ground(int x, int z) {
        double top = 0;
        if (form == Form.TERRACES) top = Math.floor((Math.abs(x) - 5.5 + noise(x, 0, z, 8, 14) * 2) / 1.9);
        if (scenery.contains(Scenery.MOUNDS)) top = Math.max(top, noise(x, 0, z, 6, 15) * 4.5 - 0.6);
        return Math.min(top, form == Form.TERRACES ? 4 : 3);
    }

    private void hollowOut(Random random) {
        for (int x = -wall() + 1; x < wall(); x++)
            for (int z = 0; z <= last(); z++) {
                boolean pit = hollow(z), any = false;
                for (int y = 1; y <= height; y++) {
                    boolean free = passage(x, y, z) || needed(x, y, z);
                    if (!free && z >= 2 && z < length) {
                        double space = space(x, y, z);
                        free = space > 0;
                        // Rubble along the walls, but never a way around a drop.
                        if (free && !pit && y <= 2 && space < 0.3 && noise(x, 0, z, 4, 3) > y * 0.35 - 0.1)
                            free = false;
                        if (free && !pit && y <= ground(x, z)) free = false;
                        // Shelves in the walls.
                        if (free
                                && scenery.contains(Scenery.LEDGES)
                                && (y == 6 || y == 5)
                                && space < 0.24
                                && noise(x, 0, z, 6, 16) > -0.1) free = false;
                        // The maze is cut into the rock.
                        if (kind == Kind.MAZE && Math.abs(x) > 10 && z >= 2 && z <= length - 5 && y <= 5) free = false;
                    }
                    if (pit && y <= 6) any |= free;
                    if (free) open.set(index(x, y, z));
                }
                if (any) for (int y = bottom() + 1; y <= 6; y++) open.set(index(x, y, z));
            }
        // The bars are in the outermost layer.
        if (kind != Kind.VAULT)
            for (int y = 1; y <= DOOR_HEIGHT; y++)
                for (int i = -DOOR; i <= DOOR; i++) {
                    int x = exit == 0 ? i : exit * wall(), z = exit == 0 ? length + 1 : length - 3 + i;
                    if (passage(x, y, z)) open.set(index(x, y, z));
                }
        for (int side = 0; side < 2; side++)
            if (branch[side])
                for (int y = 1; y <= DOOR_HEIGHT; y++)
                    for (int i = -DOOR; i <= DOOR; i++) {
                        int x = (side * 2 - 1) * wall();
                        if (passage(x, y, middle() + i)) open.set(index(x, y, middle() + i));
                    }
        if (kind == Kind.FIGHT || kind.monsters() || kind.scattered() || kind == Kind.ARENA && !water && !tall) {
            int count = kind == Kind.ARENA
                    ? 4
                    : form == Form.HALLS ? 7 + random.nextInt(4) : form == Form.CANYON ? 0 : random.nextInt(4);
            for (int i = 0; i < count; i++)
                pillar(
                        (i % 2 == 0 ? -1 : 1) * (half * (0.35 + random.nextDouble() * 0.3)),
                        8 + (length - 16) * (i / 2 + random.nextDouble() * 0.5) / Math.max(1, (count + 1) / 2 - 0.5),
                        0.9 + random.nextDouble() * 0.8);
        }
        decorate(random);
        for (int i = 0, count = length * half / (10 + random.nextInt(20)); i < count; i++) spike(random);
    }

    /** Rock from floor to ceiling, thinner in the middle. */
    private void pillar(double px, double pz, double thick) {
        for (int y = 1; y <= height; y++) {
            int top = height;
            double r = thick + 1.6 * Math.pow(Math.abs(y * 2.0 / top - 1), 4);
            for (int x = Mth.floor(px - r - 1); x <= px + r + 1; x++)
                for (int z = Mth.floor(pz - r - 1); z <= pz + r + 1; z++)
                    if (Math.hypot(x - px, z - pz) + noise(x, y, z, 2.5, 5) * 0.5 <= r
                            && Math.abs(x) < wall()
                            && z > 4
                            && z < length - 6
                            && !passage(x, y, z)
                            && !(dens.size() > 0 && needed(x, y, z))) open.clear(index(x, y, z));
        }
    }

    // ---- Scenery ----
    /** Puts something where there is air, unless the way through or the puzzle needs the place. */
    private boolean put(double x, double y, double z, BlockState state) {
        int bx = (int) Math.round(x), by = (int) Math.round(y), bz = (int) Math.round(z);
        if (by < 1 || bz < 2 || bz >= length || !open(bx, by, bz) || needed(bx, by, bz) || passage(bx, by, bz))
            return false;
        open.clear(index(bx, by, bz));
        decor.put(new BlockPos(bx, by, bz), state);
        return true;
    }

    /** The lowest free block there, or 0. */
    private int floor(int x, int z) {
        for (int y = 1; y < 6; y++) if (open(x, y, z)) return y;
        return 0;
    }

    private void decorate(Random random) {
        double reach = half * 0.9;
        for (Scenery one : scenery)
            switch (one) {
                case STREAM -> {
                    // Along one side, so that nobody has to cross it.
                    double side = (random.nextInt(2) * 2 - 1) * half * 0.55, turn = random.nextDouble() * 6;
                    BlockState fluid = block(dungeon.theme().stream());
                    for (int z = 6; z < length - 6; z++)
                        for (int x = -wall() + 2; x < wall() - 1; x++) {
                            if (Math.abs(x - side - Math.sin(z * 0.35 + turn) * 1.8) > 1.3 + noise(0, 0, z, 4, 17) * 0.7
                                    || !open(x, 1, z)
                                    || passage(x, 1, z)
                                    || needed(x, 1, z)) continue;
                            open.set(index(x, 0, z));
                            decor.put(new BlockPos(x, 0, z), fluid);
                        }
                }
                case CRYSTALS -> {
                    BlockState crystal = block(dungeon.theme().crystal());
                    for (int i = 3 + random.nextInt(4); i > 0; i--) {
                        int x = (int) ((random.nextDouble() * 2 - 1) * reach),
                                z = 4 + random.nextInt(length - 7),
                                y = floor(x, z);
                        if (y == 0) continue;
                        for (int shard = 2 + random.nextInt(3); shard > 0; shard--) {
                            double tx = random.nextGaussian() * 0.45,
                                    tz = random.nextGaussian() * 0.45,
                                    tall = 2 + random.nextInt(5);
                            for (double t = -1; t < tall; t += 0.5) {
                                put(x + tx * t, y + t, z + tz * t, crystal);
                                if (tall > 4 && t < tall / 2) put(x + tx * t + 1, y + t, z + tz * t, crystal);
                            }
                        }
                    }
                }
                case BOULDERS -> {
                    for (int i = 3 + random.nextInt(4); i > 0; i--) {
                        double r = 1 + random.nextDouble() * 1.5,
                                x = (random.nextDouble() * 2 - 1) * reach,
                                z = 4 + random.nextDouble() * (length - 8);
                        int y = floor((int) Math.round(x), (int) Math.round(z));
                        if (y > 0)
                            for (int dx = -3; dx <= 3; dx++)
                                for (int dy = 0; dy <= 3; dy++)
                                    for (int dz = -3; dz <= 3; dz++)
                                        if (Math.sqrt(dx * dx + dy * dy * 1.4 + dz * dz)
                                                        + noise(x + dx, y + dy, z + dz, 2, 18) * 0.4
                                                <= r)
                                            put(
                                                    x + dx,
                                                    y + dy,
                                                    z + dz,
                                                    vein(dungeon.theme().walls(), (int) x, dy, (int) z, 70));
                    }
                }
                case STALAGMITES -> {
                    for (int i = 5 + random.nextInt(6); i > 0; i--) {
                        int x = (int) ((random.nextDouble() * 2 - 1) * reach),
                                z = 4 + random.nextInt(length - 7),
                                y = floor(x, z),
                                tall = 2 + random.nextInt(4);
                        if (y == 0) continue;
                        for (int t = 0; t < tall; t++) {
                            put(x, y + t, z, rock());
                            if (t < tall - 2)
                                for (Direction d : Direction.Plane.HORIZONTAL)
                                    if (random.nextInt(3) > 0) put(x + d.getStepX(), y + t, z + d.getStepZ(), rock());
                        }
                    }
                }
                case RIBS -> {
                    // Arches from wall to wall, of bone where that is what grows here.
                    BlockState rib = block(dungeon.theme().crystal());
                    if (!rib.is(Blocks.BONE_BLOCK)) rib = trim();
                    double high = Math.min(height - 2, 11), step = 5 + random.nextInt(3);
                    for (double z = 6; z < length - 4; z += step)
                        for (double a = 0; a <= Math.PI; a += 0.05)
                            put(Math.cos(a) * reach, 1 + Math.sin(a) * high, z + Math.sin(a) * 1.5, rib);
                }
                case RUINS -> {
                    for (int i = 4 + random.nextInt(4); i > 0; i--) {
                        int x = (int) ((random.nextDouble() * 2 - 1) * reach),
                                z = 4 + random.nextInt(length - 7),
                                y = floor(x, z);
                        if (y == 0) continue;
                        if (random.nextInt(4) == 0) {
                            // A column that has fallen over.
                            boolean along = random.nextBoolean();
                            for (int t = 3 + random.nextInt(3); t > 0; t--)
                                put(along ? x : x + t, y, along ? z + t : z, trim());
                        } else {
                            int tall = 1 + random.nextInt(5);
                            for (int t = 0; t < tall; t++) put(x, y + t, z, trim());
                            if (tall > 2 && random.nextInt(3) == 0) put(x, y + tall, z, light());
                            for (Direction d : Direction.Plane.HORIZONTAL)
                                if (random.nextInt(4) == 0) put(x + d.getStepX(), y, z + d.getStepZ(), trim());
                        }
                    }
                }
                // These are part of the rock itself, see ground().
                case LEDGES, MOUNDS -> {}
            }
    }

    /** Rock that hangs from the ceiling. */
    private void spike(Random random) {
        int x = random.nextInt(wall() * 2 - 1) - wall() + 1, z = 3 + random.nextInt(length - 4), y = height + 1;
        while (y > 1 && !open(x, y, z)) y--;
        if (y < 8) return;
        for (int left = 1 + random.nextInt(Math.min(6, y - 6)), wide = left; left > 0; left--, y--) {
            open.clear(index(x, y, z));
            if (left > 2 && wide > 3)
                for (Direction d : Direction.Plane.HORIZONTAL)
                    if (Math.abs(x + d.getStepX()) < wall() && z + d.getStepZ() <= last())
                        open.clear(index(x + d.getStepX(), y, z + d.getStepZ()));
        }
    }

    /** Winds to its end, which is ahead or around a bend, and up or down. Every column belongs to the nearest point of the way. */
    private void tunnel() {
        double turns = way == Way.STEEP ? 0.5 : 0.8 + dice(0, 0, 0, 7),
                swing =
                        (dice(1, 0, 0, 7) < 0.5 ? -1 : 1)
                                * (exit == 0 ? 4.5 + dice(2, 0, 0, 7) * 2.5 : 1.5 + dice(2, 0, 0, 7) * 1.5);
        int n = (length + (exit == 0 ? 0 : wall() / 2)) * 2;
        double[] px = new double[n + 1], pz = new double[n + 1], wide = new double[n + 1], high = new double[n + 1];
        int[] floor = new int[n + 1];
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n, calm = Math.min(1, Math.min(t, 1 - t) * 4), middle = Math.sin(t * Math.PI);
            double wave = Mth.smoothstep(calm) * swing * Math.sin(t * Math.PI * 2 * turns);
            if (exit == 0) {
                px[i] = wave;
                pz[i] = t * (length - 1);
            } else {
                // A curve that starts straight ahead and ends straight to the side.
                double u = 1 - t, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t;
                px[i] = exit * wall() * (c * 0.35 + d) + wave * u * exit;
                pz[i] = (length - 3) * (b * 0.6 + c + d) + wave * t;
            }
            floor[i] = (int) Math.round(climb * Mth.smoothstep(Mth.clamp((t - 0.08) / 0.84, 0, 1)));
            wide[i] = 2.5 + calm * (0.5 + noise(0, 0, i * 0.5, 5, 8) * 1.1);
            high[i] = 5 + calm * (0.6 + noise(9, 0, i * 0.5, 6, 9) * 1.6);
            switch (way) {
                case WIDENING -> {
                    wide[i] += Math.max(0, middle - 0.5) * 7;
                    high[i] += Math.max(0, middle - 0.5) * 6;
                }
                case CRACK -> {
                    wide[i] -= calm * 0.8;
                    high[i] += calm * 5;
                }
                case PILLARS -> wide[i] += middle * 2;
                default -> {}
            }
            path.add(new BlockPos((int) Math.round(px[i]), floor[i] + 1, (int) Math.round(pz[i])));
        }
        // What is left of an archway that somebody built here.
        int arch = way != Way.PILLARS && dice(5, 0, 0, 7) < 0.5 ? n / 3 + (int) (dice(6, 0, 0, 7) * n / 3) : -9;
        List<BlockPos> ring = new ArrayList<>();
        for (int x = -wall(); x <= wall(); x++)
            for (int z = 0; z <= last(); z++) {
                int near = 0;
                double best = 1e9;
                for (int i = 0; i <= n; i++) {
                    double d = (px[i] - x) * (px[i] - x) + (pz[i] - z) * (pz[i] - z);
                    if (d < best) {
                        best = d;
                        near = i;
                    }
                }
                // The outermost layers are only open where it begins and ends.
                if (z == 0 && near > 3
                        || exit == 0 && z == last() && near < n - 3
                        || Math.abs(x) == wall() && (x != exit * wall() || near < n - 3)
                        || exit != 0 && z > length) continue;
                // There it fits the opening of the neighbour exactly.
                boolean mouth = z == 0 || exit == 0 && z == last() || Math.abs(x) == wall();
                int off = Math.abs(Math.abs(x) == wall() ? z - (length - 3) : x);
                if (mouth && off > DOOR) continue;
                double calm = Math.min(1, Math.min(near, n - near) * 4.0 / n),
                        dx = Math.sqrt(best) / (wide[near] + 0.4);
                for (int up = 1; up <= 12 && floor[near] + up <= height; up++) {
                    double dy = (up - 1) / high[near];
                    if (mouth) {
                        if (up <= (off < DOOR ? DOOR_HEIGHT : DOOR_HEIGHT - 1)) open.set(index(x, floor[near] + up, z));
                        continue;
                    }
                    if (dx * dx + dy * dy * dy >= 1 + (calm > 0.3 ? noise(x, floor[near] + up, z, 2.5, 10) * 0.35 : 0))
                        continue;
                    open.set(index(x, floor[near] + up, z));
                    if (Math.abs(near - arch) <= 1) ring.add(new BlockPos(x, floor[near] + up, z));
                }
            }
        List<BlockPos> stones = ring.stream()
                .filter(p -> !open(p.getX(), p.getY() + 1, p.getZ())
                        || Direction.Plane.HORIZONTAL.stream()
                                .anyMatch(d -> !open(p.getX() + d.getStepX(), p.getY(), p.getZ() + d.getStepZ())))
                .toList();
        for (BlockPos p : stones) {
            // Never in the way.
            if (dice(p.getX(), p.getY(), p.getZ(), 52) < 0.25
                    || Math.hypot(p.getX() - px[arch], p.getZ() - pz[arch]) < 1.6 && p.getY() < floor[arch] + 4)
                continue;
            open.clear(index(p.getX(), p.getY(), p.getZ()));
            decor.put(p, trim());
        }
        if (way == Way.PILLARS)
            for (int k = 1; k <= 3; k++) {
                int i = n * k / 4, side = k % 2 * 2 - 1;
                double ax = px[i + 1] - px[i - 1], az = pz[i + 1] - pz[i - 1], len = Math.hypot(ax, az);
                // Beside the middle, so there is always room to pass.
                int x = (int) Math.round(px[i] + az / len * 2.4 * side),
                        z = (int) Math.round(pz[i] - ax / len * 2.4 * side);
                for (int y = bottom() + 1; y <= height; y++) if (open(x, y, z)) open.clear(index(x, y, z));
            }
    }

    /** Fills every hole that cannot be reached from the entrance. */
    private void fillHoles() {
        BitSet found = new BitSet();
        ArrayDeque<int[]> next = new ArrayDeque<>();
        next.add(new int[] {0, 1, 0});
        while (!next.isEmpty()) {
            int[] c = next.poll();
            if (!open(c[0], c[1], c[2]) || found.get(index(c[0], c[1], c[2]))) continue;
            found.set(index(c[0], c[1], c[2]));
            for (Direction d : Direction.values())
                next.add(new int[] {c[0] + d.getStepX(), c[1] + d.getStepY(), c[2] + d.getStepZ()});
        }
        open = found;
    }

    /** Works out the shape. The puzzle needs that of the side caves before their blocks are known. */
    private synchronized void shape() {
        if (open != null) return;
        open = new BitSet();
        Random random = new Random(seed);
        if (kind == Kind.TUNNEL) tunnel();
        else {
            // Three kinds of scenery each, and less where the floor is needed.
            List<Scenery> choice = new ArrayList<>(List.of(Scenery.values()));
            if (dungeon.theme().stream().isEmpty() || water) choice.remove(Scenery.STREAM);
            if (pit() || kind == Kind.MAZE || kind == Kind.VAULT || water)
                choice.removeAll(List.of(Scenery.STREAM, Scenery.MOUNDS, Scenery.BOULDERS, Scenery.RUINS));
            // There the height of the crystals is the puzzle.
            if (kind == Kind.ORDER || hub != null && hub.kind == Kind.ORDER) choice.remove(Scenery.CRYSTALS);
            if (form == Form.HALLS) choice.removeAll(List.of(Scenery.RIBS, Scenery.LEDGES));
            Collections.shuffle(choice, random);
            scenery.addAll(choice.subList(0, kind == Kind.VAULT ? 1 : 3));
            plan(random);
            hollowOut(random);
        }
        fillHoles();
    }

    /** Works out every block. Only done for rooms that are really used. */
    public Room carve() {
        // The puzzle also decides what is in the side caves. Never waits for the hub while others wait for this one.
        if (hub != null) hub.carve();
        return finish();
    }

    private synchronized Room finish() {
        if (done) return this;
        shape();
        dens.forEach(Room::shape);
        Random random = new Random(~seed);
        if (kind.puzzle()) puzzle = new Puzzle(this, random);
        for (int side = 0; side < 2; side++) if (closed[side]) wallUp(side * 2 - 1);
        // Nothing grows right in front of what there is to find.
        if (secret || letter >= 0)
            for (int z = 8; z <= 9; z++) things.put(new BlockPos(0, 1, z), Blocks.AIR.defaultBlockState());
        if (letter >= 0) {
            things.put(new BlockPos(0, 1, 10), rune(RuneBlock.Form.BASE, letter, true, 0, -1));
            things.put(new BlockPos(0, 2, 10), rune(RuneBlock.Form.STONE, letter, true, 0, -1));
        }
        // Runes on the way to a puzzle could be mistaken for a part of it.
        if (kind == Kind.TUNNEL && hub == null && random.nextInt(5) < 2) carvings(random);
        if (kind == Kind.VAULT)
            for (int x = -1; x <= 1; x++)
                for (int row = 0; row < 4; row++)
                    things.put(new BlockPos(x, row + 1, length), Gate.veil(dir.getOpposite(), -x, row));
        for (int y = bottom(); y <= height + 1; y++)
            for (int x = -wall(); x <= wall(); x++)
                for (int z = 0; z <= last(); z++) {
                    BlockState state = state(x, y, z);
                    if (state != null && !state.isAir()) blocks.put(new BlockPos(x, y, z), state);
                }
        done = true;
        return this;
    }

    /** Fills the way to a side cave with rock, with a dark letter on it. What leads up to it is always free. */
    private void wallUp(int side) {
        for (int y = 1; y <= DOOR_HEIGHT; y++)
            for (int i = -DOOR; i <= DOOR; i++)
                for (int x = half + 1; x <= wall(); x++) {
                    if (!passage(side * x, y, middle() + i)) continue;
                    BlockPos at = new BlockPos(side * x, y, middle() + i);
                    plug.add(at);
                    things.put(at, vein(dungeon.theme().walls(), at.getX(), y, at.getZ(), 70));
                }
        mark = new BlockPos(side * half, 2, middle());
        things.put(mark, rune(RuneBlock.Form.PLATE, dens.getLast().letter, false, -side, 0));
    }

    /** Lets the players into the hidden side cave. */
    void unwall(ServerLevel level) {
        for (BlockPos at : plug) {
            if (dice(at.getX(), at.getY(), at.getZ(), 60) < 0.2)
                level.levelEvent(2001, pos(at), Block.getId(level.getBlockState(pos(at))));
            level.setBlock(pos(at), Blocks.AIR.defaultBlockState(), SET);
        }
        level.setBlock(pos(mark), Blocks.AIR.defaultBlockState(), SET);
        level.playSound(null, pos(mark), SoundEvents.DEEPSLATE_BREAK, SoundSource.BLOCKS, 3, 0.5F);
        level.playSound(null, pos(mark), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 2, 0.6F);
    }

    public List<BlockPos> path() {
        return carve().path;
    }

    /** Every block of it in its own coordinates, except air. */
    public Map<BlockPos, BlockState> blocks() {
        return carve().blocks;
    }

    /** Everything on the ground that can be walked to from the entrance. */
    private Set<BlockPos> ground() {
        Set<BlockPos> found = new LinkedHashSet<>();
        ArrayDeque<BlockPos> next = new ArrayDeque<>(List.of(new BlockPos(0, 1, 0)));
        while (!next.isEmpty()) {
            BlockPos at = next.poll();
            int x = at.getX(), z = at.getZ();
            if (!open(x, 1, z) || !open(x, 2, z) || open(x, 0, z) || !found.add(at)) continue;
            for (Direction d : Direction.Plane.HORIZONTAL) next.add(at.relative(d));
        }
        return found;
    }

    /** Places for something that stands on the floor, with room to walk around it. */
    List<Spot> spots() {
        List<Spot> found = new ArrayList<>();
        Set<BlockPos> ground = ground();
        for (BlockPos at : ground) {
            int x = at.getX(), z = at.getZ();
            if (z < 5 || z > length - (kind == Kind.DEN ? 2 : 6) || passage(x, 1, z) || !open(x, 3, z)) continue;
            boolean free = true;
            for (int i = 0; i < 9 && free; i++) free = ground.contains(at.offset(i % 3 - 1, 0, i / 3 - 1));
            // They look at the middle, or at whoever comes in.
            int cx = kind == Kind.DEN ? 0 : Integer.compare(0, x / 3),
                    cz = kind == Kind.DEN ? -1 : Integer.compare(middle(), z);
            if (free) found.add(new Spot(this, at, cx, cx == 0 && cz == 0 ? -1 : cz));
        }
        return found;
    }

    /** Places in front of a wall that a player on the floor can see and reach. */
    List<Spot> niches() {
        List<Spot> found = new ArrayList<>();
        for (BlockPos at : ground())
            for (int y = 2; y <= 3; y++) {
                int x = at.getX(), z = at.getZ();
                if (z < 4
                        || z > length - 5 && kind != Kind.DEN
                        || passage(x, y, z)
                        || !open(x, y, z)
                        || !open(x, y + 1, z)) continue;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int dx = d.getStepX(), dz = d.getStepZ();
                    if (!open(x - dx, y, z - dz)
                            && open(x + dx, y, z + dz)
                            && open(x + dx * 2, y, z + dz * 2)
                            && Math.abs(x - dx) < wall()
                            && z - dz > 0) {
                        found.add(new Spot(this, new BlockPos(x, y, z), dx, dz));
                        break;
                    }
                }
            }
        return found;
    }

    /** Whether there is air there, before the puzzle was put in. */
    boolean free(int x, int y, int z) {
        return open(x, y, z);
    }

    /** An old word on the wall of a tunnel, one letter after the other. */
    private void carvings(Random random) {
        String word = Puzzle.word(random);
        int side = random.nextInt(2) * 2 - 1,
                from = path.size() / 4,
                step = Math.max(3, path.size() / 2 / word.length());
        for (int i = 0; i < word.length(); i++) {
            BlockPos at = path.get(from + i * step), on = path.get(from + i * step + 2);
            // Straight to the side, whichever way the tunnel runs there.
            boolean along = Math.abs(on.getZ() - at.getZ()) >= Math.abs(on.getX() - at.getX());
            int dx = along ? side : 0, dz = along ? 0 : -side * Integer.signum(on.getX() - at.getX());
            for (int far = 0; far < 9; far++) {
                int x = at.getX() + dx * far, z = at.getZ() + dz * far, y = at.getY() + 1;
                if (!open(x, y, z)) break;
                if (open(x + dx, y, z + dz)) continue;
                if (z > 0 && z < length - 1 && Math.abs(x) < wall())
                    things.put(
                            new BlockPos(x, y, z),
                            rune(RuneBlock.Form.PLATE, Puzzle.LETTERS.indexOf(word.charAt(i)), true, -dx, -dz));
                break;
            }
        }
    }

    BlockState rune(RuneBlock.Form form, int glyph, boolean lit, int dx, int dz) {
        return Content.RUNE
                .get()
                .defaultBlockState()
                .setValue(RuneBlock.FORM, form)
                .setValue(RuneBlock.GLYPH, glyph)
                .setValue(RuneBlock.LIT, lit)
                .setValue(RuneBlock.HUE, RuneBlock.Hue.of(dungeon.theme().runes()))
                .setValue(RuneBlock.ROTATION, rotation(dx, dz));
    }

    /** What a rune there looks like that faces this way: local coordinates to steps of 45 degrees. */
    int rotation(int dx, int dz) {
        double wx = right.getStepX() * dx + dir.getStepX() * dz, wz = right.getStepZ() * dx + dir.getStepZ() * dz;
        return Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(-wx, wz)) / 45), 8);
    }

    // ---- Blocks ----
    static BlockState block(String id) {
        Block block = Content.altarBlock(id);
        return (block == Blocks.AIR ? Blocks.STONE : block).defaultBlockState();
    }

    BlockState trim() {
        return block(dungeon.theme().trim());
    }

    BlockState light() {
        return block(dungeon.theme().light());
    }

    BlockState rock() {
        return block(dungeon.theme().walls().getFirst());
    }

    /** The bars that close the way on. */
    private BlockState bars() {
        Direction along = exit == 0 ? right : dir;
        return Blocks.IRON_BARS
                .defaultBlockState()
                .setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(along), true)
                .setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(along.getOpposite()), true);
    }

    /** Veins of different rock, with a few loose stones. */
    private BlockState vein(List<String> from, int x, int y, int z, int salt) {
        if (dice(x, y, z, salt) < 0.07) return block(from.get((int) (dice(x, y, z, salt + 1) * from.size())));
        int main = from == dungeon.theme().walls() ? common : 0;
        for (int i = from.size() - 1; i >= 0; i--)
            if (i != main && noise(x, y * 1.6, z, 5, salt + 2 + i) > 0.34) return block(from.get(i));
        return block(from.get(main));
    }

    /** Glowing lumps in the rock, one in every seven blocks or so. */
    private boolean glows(int x, int y, int z) {
        int size = 6, cx = Math.floorDiv(x, size), cy = Math.floorDiv(y, size), cz = Math.floorDiv(z, size);
        double dx = x - cx * size - 1 - dice(cx, cy, cz, 30) * 3.99,
                dy = y - cy * size - 1 - dice(cx, cy, cz, 31) * 3.99,
                dz = z - cz * size - 1 - dice(cx, cy, cz, 32) * 3.99;
        return dx * dx + dy * dy + dz * dz < 1.9;
    }

    /** Null for rock that nobody can see. */
    private BlockState state(int x, int y, int z) {
        BlockState thing = things.get(new BlockPos(x, y, z));
        if (thing != null) return thing;
        BlockState scene = decor.get(new BlockPos(x, y, z));
        if (scene != null) return scene;
        if (open(x, y, z)) {
            if (gate(x, z)) return bars();
            if (water && y <= 0) return Blocks.WATER.defaultBlockState();
            if (passage(x, y, z) || kind == Kind.VAULT || hollow(z) && y <= 1) return Blocks.AIR.defaultBlockState();
            boolean ground =
                    !open(x, y - 1, z) && y - 1 > bottom() - 1 && !decor.containsKey(new BlockPos(x, y - 1, z));
            if (ground
                    && !things.containsKey(new BlockPos(x, y - 1, z))
                    && !dungeon.theme().plants().isEmpty()
                    && noise(x, y, z, 5, 40) + dice(x, y, z, 41) > 1.05)
                return block(dungeon.theme().plants().get((int)
                        (dice(x, y, z, 42) * dungeon.theme().plants().size())));
            if (!open(x, y + 1, z) && y > 4 && !dungeon.theme().hanging().isEmpty() && dice(x, y, z, 43) < 0.09) {
                BlockState hanging = block(dungeon.theme().hanging().get((int)
                        (dice(x, y, z, 44) * dungeon.theme().hanging().size())));
                return hanging.hasProperty(BlockStateProperties.VERTICAL_DIRECTION)
                        ? hanging.setValue(BlockStateProperties.VERTICAL_DIRECTION, Direction.DOWN)
                        : hanging;
            }
            return Blocks.AIR.defaultBlockState();
        }
        boolean seen = false;
        for (int dx = -1; dx <= 1 && !seen; dx++)
            for (int dy = -1; dy <= 1 && !seen; dy++)
                for (int dz = -1; dz <= 1 && !seen; dz++) seen = open(x + dx, y + dy, z + dz);
        // The ends touch the neighbours, which have openings of their own.
        if (!seen) return null;
        // What is left of an old doorway around the bars.
        if (frame(x, y, z) && dice(x, y, z, 50) > 0.2) return trim();
        if (kind == Kind.VAULT && z == length && Math.abs(x) <= 2 && y <= 5) return trim();
        if (y == bottom() && (water || pit()))
            return water && glows(x, y, z) ? light() : block(dungeon.theme().pit());
        // Daylight, or whatever glows down here, falls through the shaft.
        if (form == Form.SHAFT && y > height - 3 && dice(x, y, z, 51) < 0.7) return light();
        if (glows(x, y, z) && !(pit() && y >= 0 && y < 2)) return light();
        return open(x, y + 1, z)
                ? vein(dungeon.theme().floor(), x, y, z, 60)
                : vein(dungeon.theme().walls(), x, y, z, 70);
    }

    // ---- In the world ----
    public void build(ServerLevel level) {
        for (int part = 0; !build(level, part); part++) {}
    }

    /** Places some of the blocks, so that no tick takes long. Returns whether that was the last part. */
    boolean build(ServerLevel level, int part) {
        carve();
        if (order == null) order = List.copyOf(blocks.entrySet());
        int to = Math.min(order.size(), (part + 1) * PART);
        for (var entry : order.subList(Math.min(part * PART, to), to))
            level.setBlock(pos(entry.getKey()), entry.getValue(), SET);
        if (to < order.size()) return false;
        order = null;
        if (kind == Kind.VAULT) chests(level);
        if (secret) {
            Hoards.chest(level, pos(0, 1, 10), dir.getOpposite(), Config.DungeonOptions.secretLoot);
            // Somebody left a book beside it. What it says depends on the reader, see Lore.
            spots().stream()
                    .map(Spot::at)
                    .filter(s -> s.distManhattan(new BlockPos(0, 1, 10)) > 1 && !things.containsKey(s))
                    .min(Comparator.comparingDouble(s -> s.distSqr(new BlockPos(0, 1, 10))))
                    .ifPresent(s -> level.setBlock(
                            pos(s),
                            Blocks.LECTERN
                                    .defaultBlockState()
                                    .setValue(LecternBlock.FACING, dir.getOpposite())
                                    .setValue(LecternBlock.HAS_BOOK, true),
                            SET));
        }
        return true;
    }

    private void chests(ServerLevel level) {
        int i = 0;
        for (String loot : dungeon.chests()) chest(level, i++, loot);
    }

    /** Along both walls, facing the middle. */
    void chest(ServerLevel level, int i, String loot) {
        int side = i % 2 == 0 ? -1 : 1;
        Hoards.chest(level, pos(side * 3, 1, 5 + i / 2 * 2), side < 0 ? right : right.getOpposite(), loot);
    }

    /** Puts back rock that a boss has broken. */
    void repair(ServerLevel level) {
        blocks.forEach((local, state) -> {
            BlockPos pos = pos(local);
            if (!open(local.getX(), local.getY(), local.getZ())
                    && level.getBlockState(pos).isAir()) level.setBlock(pos, state, SET);
        });
    }

    public void open(ServerLevel level) {
        for (int y = 1; y <= DOOR_HEIGHT; y++)
            for (int i = -DOOR; i <= DOOR; i++) {
                BlockPos pos = exit == 0 ? pos(i, y, length + 1) : pos(exit * wall(), y, length - 3 + i);
                if (level.getBlockState(pos).is(Blocks.IRON_BARS))
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), SET);
            }
        level.playSound(null, next(), SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 3, 0.5F);
        level.playSound(null, next(), SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 3, 0.6F);
    }

    /** Puts the bars back, for a trial that starts over. */
    public void shut(ServerLevel level) {
        carve();
        if (puzzle != null) puzzle.unbridge(level);
        for (int y = 1; y <= DOOR_HEIGHT; y++)
            for (int i = -DOOR; i <= DOOR; i++) {
                BlockPos local =
                        exit == 0 ? new BlockPos(i, y, length + 1) : new BlockPos(exit * wall(), y, length - 3 + i);
                BlockState state = blocks.get(local);
                if (state != null && state.is(Blocks.IRON_BARS)) level.setBlock(pos(local), state, SET);
            }
    }

    void set(ServerLevel level, BlockPos local, BlockState state) {
        level.setBlock(pos(local), state, SET);
    }

    /** Takes a block away, but never one that is part of the rock. */
    void clear(ServerLevel level, BlockPos local) {
        if (open(local.getX(), local.getY(), local.getZ())) set(level, local, Blocks.AIR.defaultBlockState());
    }

    /** The block that belongs here. */
    void reset(ServerLevel level, BlockPos local) {
        for (Room den : dens)
            if (den.box().isInside(pos(local))) {
                den.reset(level, den.local(pos(local)));
                return;
            }
        set(level, local, blocks.getOrDefault(local, Blocks.AIR.defaultBlockState()));
    }
}
