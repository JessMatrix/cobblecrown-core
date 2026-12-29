package cobblecrown.dungeon;

import cobblecrown.Content;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** What there is to solve in one room. Progress inside a puzzle is not saved: it starts again after a restart, see reset. */
public final class Puzzle {
    /** The runes are Unown. These are the letters there are, in the order of RuneBlock.GLYPH. */
    public static final String LETTERS = "ACDEFIKLMNORSTUW";
    /** Letters that no puzzle uses, because they are hidden. Their glyphs come after the others. */
    public static final String LOST = "BGHJPQVXYZ";
    /** Of four different letters. */
    private static final String[] WORDS = {
        "FIRE", "WIND", "LOCK", "STAR", "DARK", "COLD", "LUCK", "FATE", "RUIN", "SOUL", "LOST", "WOLF", "ROCK", "DUST",
        "SAND", "IRON", "FEAR", "LIFE", "WAKE", "RISE", "TIDE", "MIST", "CLAW", "WORD", "MASK", "CORE", "OMEN", "SEAL"
    };
    /** Rows and columns of the hidden path. Each tile is 3 by 3 blocks. */
    private static final int COLUMNS = 5, ROWS = 8;

    private final Room room;
    private final Room.Kind kind;
    private final Random random;
    /** The runes to press, in order of their number. */
    public final List<BlockPos> runes = new ArrayList<>();
    /** ECHO: the melody. ORDER: how high each crystal is. CODE: 1 for the runes to press. LIGHTS: which are lit at the start. */
    public int[] answer = {};
    /** CODE: where the right runes are shown. */
    public final List<BlockPos> clues = new ArrayList<>();
    /** CODE: what the right runes spell, otherwise empty. */
    public String word = "";
    /** PATH: tiles that hold, as row * COLUMNS + column. */
    public final Set<Integer> safe = new HashSet<>();
    /** The glyphs on the standing stones. */
    private final List<Integer> glyphs = new ArrayList<>();
    /** CRUMBLE: ticks until a stone falls, and until it is back. */
    public static final int GONE = 24, BACK = 90;

    private final boolean ascending;
    /** CRUMBLE: the stones, and when somebody stepped on them. */
    private final Set<BlockPos> loose = new HashSet<>();

    /** Parkour: everything to jump on, and the bridge that replaces it. */
    private final Set<BlockPos> course = new HashSet<>(), bridge = new HashSet<>();

    private final Map<BlockPos, Integer> cracked = new HashMap<>();
    private int[] now = {};
    private final Set<Integer> found = new HashSet<>();
    private int step, clock;
    private boolean solved;

    public Puzzle(Room room, Random random) {
        this.room = room;
        this.random = random;
        kind = room.kind;
        ascending = random.nextBoolean();
        switch (kind) {
            case ECHO -> {
                List<Room.Spot> spots = scatter(5, 5, false);
                for (int i = 0; i < 5; i++) stand(spots.get(i), i);
                answer = random.ints(4 + random.nextInt(3), 0, 5).toArray();
            }
            case LIGHTS -> {
                ring();
                answer = new int[runes.size()];
                // Starting from the solution, so there always is one.
                while (Arrays.stream(answer).sum() == 0 || Arrays.stream(answer).sum() == answer.length) {
                    Arrays.fill(answer, 1);
                    numbers(answer.length).subList(0, 2 + random.nextInt(3)).forEach(i -> flip(answer, i));
                }
                for (int i = 0; i < answer.length; i++)
                    if (answer[i] == 1)
                        room.things.computeIfPresent(runes.get(i), (at, state) -> state.setValue(RuneBlock.LIT, true));
            }
            case JUMP, BEAMS, CRUMBLE -> parkour();
            case SEEK -> {
                List<Room.Spot> places = new ArrayList<>();
                for (Room cave : caves()) {
                    List<Room.Spot> there = cave.niches();
                    Collections.shuffle(there, random);
                    // Not all in one corner. The same number in every cave.
                    int most = room.dens.isEmpty() ? 5 : 2;
                    for (Room.Spot spot : there)
                        if (most > 0
                                && places.stream()
                                        .allMatch(p -> p.room() != spot.room() || p.at().distSqr(spot.at()) > 30)) {
                            places.add(spot);
                            most--;
                        }
                }
                places.forEach(spot -> plaque(spot, random.nextInt(LETTERS.length()), false));
            }
            case MAZE -> maze();
            case PATH -> path();
            case ORDER -> {
                List<Room.Spot> spots = scatter(5, 5, true);
                List<Integer> counts = numbers(6);
                answer = new int[5];
                for (int i = 0; i < 5; i++) {
                    answer[i] = counts.get(i) + 1;
                    Room.Spot spot = spots.get(i);
                    stand(spot, random.nextInt(LETTERS.length()));
                    for (int y = 0; y < answer[i]; y++)
                        spot.room()
                                .things
                                .put(
                                        spot.at().offset(-spot.dx(), y, -spot.dz()),
                                        Blocks.AMETHYST_BLOCK.defaultBlockState());
                }
            }
            case CODE -> {
                // More runes than needed. The right ones are shown in the side caves.
                word = word(random);
                List<Integer> signs = numbers(LETTERS.length());
                signs.removeIf(l -> word.indexOf(LETTERS.charAt(l)) >= 0);
                for (int i = 0; i < 4; i++) signs.add(i, LETTERS.indexOf(word.charAt(i)));
                List<Room.Spot> spots = new ArrayList<>(room.spots());
                List<Room.Spot> stones = pick(spots, 6, 5);
                for (int i = 0; i < 6; i++) stand(stones.get(i), signs.get(i));
                List<Integer> right = numbers(4);
                answer = new int[6];
                List<Room> dens = caves();
                if (dens.size() > 1) dens.removeFirst();
                for (int i = 0; i < 4; i++) {
                    answer[right.get(i)] = 1;
                    List<Room.Spot> walls = dens.get(i % dens.size()).niches();
                    Collections.shuffle(walls, random);
                    int glyph = signs.get(right.get(i));
                    walls.stream()
                            .filter(w -> clues.stream().allMatch(c -> c.distSqr(local(w)) > 12))
                            .findFirst()
                            .or(() -> walls.stream()
                                    .filter(w -> !clues.contains(local(w)))
                                    .findFirst())
                            .ifPresent(w -> {
                                clues.add(local(w));
                                plaque(w, glyph, true);
                            });
                }
            }
            case TWINS -> {
                // Pairs, spread over all caves.
                List<Room.Spot> spots = scatter(8, 4, false);
                List<Integer> signs = numbers(LETTERS.length());
                for (int i = 0; i < 8; i++) stand(spots.get(i), signs.get(i / 2));
            }
            default -> throw new IllegalArgumentException(kind + " is not a puzzle");
        }
        begin();
    }

    private List<Integer> numbers(int n) {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < n; i++) list.add(i);
        Collections.shuffle(list, random);
        return list;
    }

    private BlockState state(RuneBlock.Form form, int glyph, boolean lit, Room.Spot spot) {
        return spot.room().rune(form, glyph, lit, spot.dx(), spot.dz());
    }

    static String word(Random random) {
        return WORDS[random.nextInt(WORDS.length)];
    }

    /** The caves of the puzzle, without the tunnels between them. */
    private List<Room> caves() {
        List<Room> caves = new ArrayList<>(List.of(room));
        room.dens.stream().filter(r -> r.kind == Room.Kind.DEN).forEach(caves::add);
        return caves;
    }

    /** Coordinates of the main cave, also for places in the side caves. */
    private BlockPos local(Room.Spot spot) {
        return spot.room() == room ? spot.at() : room.local(spot.room().pos(spot.at()));
    }

    /** Random places on the floor, in turns in every cave. @param high whether there has to be room for crystals behind them */
    private List<Room.Spot> scatter(int count, int apart, boolean high) {
        List<Room.Spot> found = new ArrayList<>();
        List<Room> caves = caves();
        // The main cave comes last, and takes whatever does not fit into the side caves or does not divide evenly.
        for (int i = caves.size() - 1; i >= 0; i--) {
            Room cave = caves.get(i);
            List<Room.Spot> spots = cave.spots();
            if (high)
                spots.removeIf(s -> {
                    for (int y = 1; y <= 6; y++)
                        if (!cave.free(s.at().getX() - s.dx(), y, s.at().getZ() - s.dz())) return true;
                    return false;
                });
            int many = i == 0 ? count - found.size() : count / caves.size();
            List<Room.Spot> here = pick(spots, many, apart);
            if (i == 0 && here.size() < many)
                throw new IllegalStateException(
                        "no room for " + many + " runes in " + spots.size() + " places of a " + kind);
            found.addAll(here);
        }
        Collections.shuffle(found, random);
        return found;
    }

    /** Some of the spots, as far apart as asked, or closer if there is no other way. Empty if they do not fit at all. */
    private List<Room.Spot> pick(List<Room.Spot> spots, int count, int apart) {
        for (; apart >= 2; apart--)
            for (int attempt = 0; attempt < 8; attempt++) {
                Collections.shuffle(spots, random);
                List<Room.Spot> found = new ArrayList<>();
                for (Room.Spot spot : spots)
                    if (found.size() < count) {
                        int far = apart * apart;
                        if (found.stream().allMatch(f -> f.at().distSqr(spot.at()) >= far)) found.add(spot);
                    }
                if (found.size() == count) return found;
            }
        return List.of();
    }

    /** The way over the drop: single stones, long beams, or stones that do not hold for long. */
    private void parkour() {
        int x = random.nextInt(-4, 5), y = 0, z = 5;
        List<BlockPos> tops = new ArrayList<>();
        Set<BlockPos> before = Set.copyOf(room.things.keySet());
        while (true) {
            int far = 2 + random.nextInt(2);
            if (z + far > room.length - 5) break;
            z += far;
            x = Math.clamp(x + random.nextInt(-2, 3), -8, 8);
            // Up only over short gaps, and down again before the end.
            if (z > room.length - 16) y = Math.max(0, y - 1);
            else if (far == 2 && y < 5) y += random.nextInt(2);
            tops.add(new BlockPos(x, y, z));
            // A beam goes on for a while, with a bend now and then.
            if (kind == Room.Kind.BEAMS)
                for (int more = 2 + random.nextInt(4); more > 0 && z + 1 <= room.length - 5; more--) {
                    z++;
                    if (random.nextInt(3) == 0) x = Math.clamp(x + random.nextInt(-1, 2), -8, 8);
                    if (z > room.length - 16) y = Math.max(0, y - 1);
                    room.things.put(new BlockPos(x, y, z), room.trim());
                }
        }
        for (BlockPos top : tops) {
            room.things.put(
                    top,
                    kind == Room.Kind.BEAMS
                            ? room.trim()
                            : top.getZ() % 4 == 0 ? room.light() : top.getZ() % 3 == 0 ? room.trim() : room.rock());
            if (kind == Room.Kind.CRUMBLE) {
                loose.add(top);
                continue;
            }
            // On pillars of rock that rise from below.
            for (int down = top.getY() - 1; down > -9; down--) {
                room.things.put(new BlockPos(top.getX(), down, top.getZ()), room.rock());
                if (down < -4)
                    for (Direction d : Direction.Plane.HORIZONTAL)
                        if (random.nextInt(-9, 0) >= down)
                            room.things.putIfAbsent(
                                    new BlockPos(top.getX() + d.getStepX(), down, top.getZ() + d.getStepZ()),
                                    room.rock());
            }
        }
        course.addAll(room.things.keySet());
        course.removeAll(before);
        stand(new Room.Spot(room, new BlockPos(-4, 1, room.length - 1), 0, -1), random.nextInt(LETTERS.length()));
    }

    /** Six stones in a rough circle, with a line on the floor that shows which are neighbours. */
    private void ring() {
        List<Room.Spot> spots = room.spots(), found = new ArrayList<>();
        double turn = random.nextDouble() * Math.PI;
        for (int i = 0; i < 6; i++) {
            double angle = turn + i * Math.PI / 3 + (random.nextDouble() - 0.5) * 0.5,
                    far = 5 + random.nextDouble() * 4;
            double x = Math.cos(angle) * far, z = room.length / 2.0 + Math.sin(angle) * far;
            found.add(spots.stream()
                    .filter(s -> found.stream().allMatch(f -> f.at().distSqr(s.at()) >= 9))
                    .min(Comparator.comparingDouble(s -> s.at().distToCenterSqr(x, 1, z)))
                    .orElseThrow());
        }
        found.sort(Comparator.comparingDouble(s -> Math.atan2(s.at().getZ() - room.length / 2.0, s.at().getX())));
        for (int i = 0; i < 6; i++) {
            BlockPos from = found.get(i).at(), to = found.get((i + 1) % 6).at();
            int steps = Math.max(Math.abs(to.getX() - from.getX()), Math.abs(to.getZ() - from.getZ())) * 2;
            for (int s = 0; s <= steps; s++) {
                int x = (int) Math.round(from.getX() + (to.getX() - from.getX()) * (double) s / steps),
                        z = (int) Math.round(from.getZ() + (to.getZ() - from.getZ()) * (double) s / steps);
                if (!room.free(x, 0, z)) room.things.put(new BlockPos(x, 0, z), room.trim());
            }
            stand(found.get(i), i);
        }
    }

    private void plaque(Room.Spot spot, int glyph, boolean clue) {
        if (!clue) runes.add(local(spot));
        spot.room().things.put(spot.at(), state(RuneBlock.Form.PLATE, glyph, clue, spot));
    }

    /** A standing stone of two blocks. The rune is on the upper one. */
    private void stand(Room.Spot spot, int glyph) {
        spot.room().things.put(spot.at(), state(RuneBlock.Form.BASE, glyph, false, spot));
        spot.room().things.put(spot.at().above(), state(RuneBlock.Form.STONE, glyph, false, spot));
        runes.add(local(spot).above());
        glyphs.add(glyph);
    }

    private static void flip(int[] cells, int i) {
        for (int j = -1; j <= 1; j++) cells[Math.floorMod(i + j, cells.length)] ^= 1;
    }

    // ---- The two large ones ----
    /** Cells are two blocks apart, with walls between them. The rune is in the cell that is farthest from the way in. */
    private void maze() {
        int wide = 11, deep = 12;
        boolean[] open = new boolean[wide * deep];
        Map<BlockPos, Boolean> free = new HashMap<>();
        ArrayDeque<int[]> path = new ArrayDeque<>();
        int first = random.nextInt(wide);
        path.push(new int[] {first, 0, 0});
        open[first] = true;
        int[] end = {first, 0, 0};
        free.put(new BlockPos(first * 2 - 10, 0, 3), true);
        free.put(new BlockPos(first * 2 - 10, 0, 4), true);
        while (!path.isEmpty()) {
            int[] cell = path.peek();
            List<Direction> ways =
                    new ArrayList<>(List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST));
            ways.removeIf(d -> {
                int x = cell[0] + d.getStepX(), z = cell[1] + d.getStepZ();
                return x < 0 || z < 0 || x >= wide || z >= deep || open[z * wide + x];
            });
            if (ways.isEmpty()) {
                path.pop();
                continue;
            }
            Direction way = ways.get(random.nextInt(ways.size()));
            int[] next = {cell[0] + way.getStepX(), cell[1] + way.getStepZ(), cell[2] + 1};
            open[next[1] * wide + next[0]] = true;
            BlockPos at = new BlockPos(cell[0] * 2 - 10, 0, cell[1] * 2 + 4);
            free.put(at.relative(way), true);
            free.put(at.relative(way, 2), true);
            if (next[2] > end[2]) end = next;
            path.push(next);
        }
        free.put(new BlockPos(random.nextInt(wide) * 2 - 10, 0, deep * 2 + 3), true);
        for (int x = -10; x <= 10; x++)
            for (int z = 3; z <= deep * 2 + 3; z++) {
                if (free.containsKey(new BlockPos(x, 0, z))) continue;
                // Rough on top, but always too high to jump on.
                for (int y = 1, top = 3 + random.nextInt(2); y <= top; y++)
                    room.things.put(new BlockPos(x, y, z), random.nextInt(6) == 0 ? room.trim() : room.rock());
            }
        BlockPos last = new BlockPos(end[0] * 2 - 10, 0, end[1] * 2 + 4);
        Direction out = Direction.Plane.HORIZONTAL.stream()
                .filter(d -> free.containsKey(last.relative(d)))
                .findFirst()
                .orElse(Direction.NORTH);
        stand(new Room.Spot(room, last.above(), out.getStepX(), out.getStepZ()), random.nextInt(LETTERS.length()));
    }

    private void path() {
        int column = random.nextInt(COLUMNS);
        for (int row = 0; row < ROWS; row++) {
            safe.add(row * COLUMNS + column);
            int to = random.nextInt(COLUMNS);
            while (column != to) {
                column += Integer.signum(to - column);
                safe.add(row * COLUMNS + column);
            }
        }
        for (int tile = 0; tile < ROWS * COLUMNS; tile++) {
            List<BlockPos> blocks = tile(tile);
            // Slabs of two kinds, so that each one can be told from the next.
            boolean dark = (tile / COLUMNS + tile % COLUMNS) % 2 == 0;
            for (int i = 0; i < 9; i++) room.things.put(blocks.get(i), dark == (i == 4) ? room.rock() : room.trim());
        }
    }

    private static List<BlockPos> tile(int tile) {
        List<BlockPos> blocks = new ArrayList<>();
        for (int i = 0; i < 9; i++)
            blocks.add(new BlockPos(tile % COLUMNS * 3 - 7 + i % 3, 0, tile / COLUMNS * 3 + 6 + i / 3));
        return blocks;
    }

    // ---- Playing ----
    public String hint() {
        return switch (kind) {
            case ECHO -> "The runes light up in an order. Press them in the same order.";
            case LIGHTS ->
                "Light all six runes. Each one also changes the two it is joined to by the line on the floor.";
            case JUMP -> "Jump across and press the rune on the other side.";
            case BEAMS -> "Balance across the beams and press the rune on the other side.";
            case CRUMBLE -> "These stones do not hold for long. Keep moving, and press the rune on the other side.";
            case SEEK ->
                runes.size() + " runes are hidden on the walls"
                        + (room.dens.isEmpty() ? "" : ", also in the side caves") + ". Find and press them all.";
            case MAZE -> "Find the rune in the maze and press it.";
            case PATH -> "Remember the path that lights up. Only those tiles hold.";
            case ORDER ->
                "Press the runes in order, from the "
                        + (ascending ? "lowest crystal to the highest." : "highest crystal to the lowest.")
                        + (room.dens.isEmpty() ? "" : " Some stand in the side caves.");
            case CODE -> "Four runes glow on the walls of the side caves. Press the same four here, and no others.";
            case TWINS ->
                "Every rune has a twin" + (room.dens.isEmpty() ? "" : ", often in another cave")
                        + ". Press both, one right after the other.";
            default -> "";
        };
    }

    private void begin() {
        step = kind == Room.Kind.TWINS ? -1 : 0;
        clock = 0;
        found.clear();
        now = kind == Room.Kind.LIGHTS ? answer.clone() : new int[runes.size()];
    }

    /** Back to the start, for example after a restart. */
    public void reset(ServerLevel level) {
        begin();
        runes.forEach(at -> room.reset(level, at));
        loose.forEach(at -> room.reset(level, at));
        cracked.clear();
        for (int tile = 0; kind == Room.Kind.PATH && tile < ROWS * COLUMNS; tile++)
            tile(tile).forEach(at -> room.reset(level, at));
    }

    private void light(ServerLevel level, int i, boolean lit) {
        BlockPos at = room.pos(runes.get(i));
        BlockState state = level.getBlockState(at);
        if (state.is(Content.RUNE.get())) level.setBlockAndUpdate(at, state.setValue(RuneBlock.LIT, lit));
    }

    private void note(ServerLevel level, int i, float volume) {
        level.playSound(
                null, room.pos(runes.get(i)), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, volume, (float)
                        Math.pow(2, (i * 2 - 4) / 12.0));
    }

    private void wrong(ServerLevel level, BlockPos at) {
        level.playSound(null, at, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 1.5F, 0.6F);
        again(level);
    }

    private void again(ServerLevel level) {
        begin();
        for (int i = 0; i < runes.size(); i++) light(level, i, false);
    }

    /** A player presses the rune at this place. Returns whether the puzzle is solved. */
    public boolean press(ServerLevel level, BlockPos pos) {
        int i = runes.indexOf(room.local(pos));
        if (i < 0 || solved) return solved;
        switch (kind) {
            case ECHO -> {
                // Not while it plays.
                if (clock < answer.length * 14 + 20) return false;
                note(level, i, 1.5F);
                if (answer[step] != i) {
                    wrong(level, pos);
                    return false;
                }
                for (int j = 0; j < runes.size(); j++) light(level, j, j == i);
                clock = answer.length * 14 + 20;
                solved = ++step == answer.length;
            }
            case LIGHTS -> {
                flip(now, i);
                for (int j = 0; j < now.length; j++) light(level, j, now[j] == 1);
                note(level, i % 5, 1);
                solved = Arrays.stream(now).sum() == now.length;
            }
            case JUMP, BEAMS, CRUMBLE, MAZE -> solved = true;
            case SEEK -> {
                if (!found.add(i)) return false;
                note(level, found.size() - 1, 1.5F);
                light(level, i, true);
                solved = found.size() == runes.size();
            }
            case ORDER -> {
                if (found.contains(i)) return false;
                boolean next = true;
                for (int j = 0; j < answer.length; j++)
                    if (j != i && !found.contains(j) && answer[j] < answer[i] == ascending) next = false;
                if (!next) {
                    wrong(level, pos);
                    return false;
                }
                found.add(i);
                note(level, found.size() - 1, 1.5F);
                light(level, i, true);
                solved = found.size() == answer.length;
            }
            case CODE -> {
                if (found.contains(i)) return false;
                if (answer[i] == 0) {
                    wrong(level, pos);
                    return false;
                }
                found.add(i);
                note(level, found.size() - 1, 1.5F);
                light(level, i, true);
                solved = found.size() == Arrays.stream(answer).sum();
            }
            case TWINS -> {
                if (found.contains(i) || step == i) return false;
                light(level, i, true);
                if (step < 0) {
                    note(level, 0, 1.5F);
                    step = i;
                    return false;
                }
                if (glyphs.get(i).equals(glyphs.get(step))) {
                    note(level, 4, 1.5F);
                    found.addAll(List.of(i, step));
                } else {
                    // Only these two go out again.
                    level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 1.5F, 0.6F);
                    light(level, i, false);
                    light(level, step, false);
                }
                step = -1;
                solved = found.size() == runes.size();
            }
            default -> {}
        }
        if (solved) for (int j = 0; j < runes.size(); j++) light(level, j, true);
        return solved;
    }

    /** Runs while somebody is in the room. Returns whether the puzzle is solved. */
    public boolean tick(ServerLevel level, List<ServerPlayer> here) {
        clock++;
        if (kind == Room.Kind.ECHO) {
            int beat = (clock - 20) / 14;
            if (clock >= 20 && beat < answer.length) {
                if ((clock - 20) % 14 == 0) {
                    note(level, answer[beat], 1.5F);
                    light(level, answer[beat], true);
                } else if ((clock - 20) % 14 == 10) light(level, answer[beat], false);
            }
            // Plays again for those who wait.
            if (clock > answer.length * 14 + 160) again(level);
        }
        if (kind == Room.Kind.CRUMBLE) {
            for (ServerPlayer player : here) {
                BlockPos on = room.local(player.getOnPos());
                if (player.onGround() && loose.contains(on) && cracked.putIfAbsent(on, clock) == null)
                    level.playSound(
                            null, room.pos(on), SoundEvents.POINTED_DRIPSTONE_LAND, SoundSource.BLOCKS, 1.2F, 0.7F);
            }
            cracked.entrySet().removeIf(e -> {
                int age = clock - e.getValue();
                BlockPos at = room.pos(e.getKey());
                if (age < GONE && age % 4 == 0)
                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.FALLING_DUST, room.rock()),
                            at.getX() + 0.5,
                            at.getY() - 0.1,
                            at.getZ() + 0.5,
                            3,
                            0.3,
                            0,
                            0.3,
                            0);
                if (age == GONE) {
                    room.set(level, e.getKey(), Blocks.AIR.defaultBlockState());
                    level.playSound(null, at, SoundEvents.DECORATED_POT_SHATTER, SoundSource.BLOCKS, 1, 0.6F);
                }
                if (age < BACK) return false;
                room.reset(level, e.getKey());
                return true;
            });
        }
        if (kind != Room.Kind.PATH) return solved;
        if (clock == 10 || clock == 90)
            for (int tile : safe)
                for (BlockPos at : tile(tile)) {
                    if (clock == 10) room.set(level, at, room.light());
                    else room.reset(level, at);
                }
        for (ServerPlayer player : here) {
            BlockPos at = room.local(player.blockPosition());
            if (at.getZ() >= room.length - 4 && at.getY() >= 1) solved = true;
            // Standing on a tile, or just above one that has gone.
            int row = Math.floorDiv(at.getZ() - 6, 3), column = Math.floorDiv(at.getX() + 7, 3);
            if (!player.onGround()
                    || row < 0
                    || row >= ROWS
                    || column < 0
                    || column >= COLUMNS
                    || at.getY() != 1
                    || safe.contains(row * COLUMNS + column)) continue;
            for (BlockPos block : tile(row * COLUMNS + column)) room.set(level, block, Blocks.AIR.defaultBlockState());
            level.playSound(
                    null, player.blockPosition(), SoundEvents.DECORATED_POT_SHATTER, SoundSource.BLOCKS, 1.5F, 0.6F);
        }
        return solved;
    }

    /** Somebody fell. The tiles come back and the path lights up again. */
    public void fell(ServerLevel level) {
        if (!solved && kind == Room.Kind.PATH) reset(level);
    }

    /** Marks it as solved. */
    public void solve() {
        solved = true;
    }

    /** Clears the parkour away and lays a bridge from one side to the other. */
    void bridge(ServerLevel level) {
        if (!kind.parkour()) return;
        cracked.clear();
        for (BlockPos at : course) room.clear(level, at);
        // The drop is between these two, see Room.hollow.
        for (int z = 6; z <= room.length - 5; z++)
            for (int x = -2; x <= 2; x++) {
                BlockPos at = new BlockPos(x, 0, z);
                boolean edge = Math.abs(x) == 2;
                room.set(level, at, !edge ? room.rock() : z % 6 == 0 ? room.light() : room.trim());
                bridge.add(at);
            }
        BlockPos middle = room.pos(new BlockPos(0, 1, room.length / 2));
        level.playSound(null, middle, SoundEvents.DEEPSLATE_PLACE, SoundSource.BLOCKS, 3, 0.5F);
    }

    /** Takes the bridge away and puts the parkour back, for a trial that starts over. */
    void unbridge(ServerLevel level) {
        bridge.forEach(at -> room.reset(level, at));
        course.forEach(at -> room.reset(level, at));
        bridge.clear();
    }
}
