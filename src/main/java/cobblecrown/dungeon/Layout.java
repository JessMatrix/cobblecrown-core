package cobblecrown.dungeon;

import cobblecrown.Config;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** The rooms behind the hall. The same seed always gives the same rooms. */
public final class Layout {
    /** Everything, with the tunnels, in the order players walk through it. */
    public final List<Room> all = new ArrayList<>();
    /** The rooms that have to be finished one after the other. The boss arena is the last. */
    public final List<Room> stages = new ArrayList<>();

    public Room vault;

    public Layout(
            int slot,
            Config.Dungeon dungeon,
            long seed,
            int fights,
            int combats,
            int survivals,
            int parkours,
            int puzzles,
            int letters) {
        Random random = new Random(seed);
        // Which of the lost letters are here.
        List<Integer> glyphs = new ArrayList<>();
        for (int i = 0; i < Puzzle.LOST.length(); i++) glyphs.add(Puzzle.LETTERS.length() + i);
        Collections.shuffle(glyphs, new Random(seed * 31));
        List<Integer> lost = List.copyOf(glyphs.subList(0, Math.min(letters, glyphs.size())));
        List<Room.Kind> kinds = new ArrayList<>(), choice = new ArrayList<>();
        while (kinds.size() < puzzles) {
            // Every kind once before any comes twice.
            if (choice.isEmpty()) {
                for (Room.Kind kind : Room.Kind.values()) if (kind.puzzle() && !kind.parkour()) choice.add(kind);
                Collections.shuffle(choice, random);
            }
            kinds.add(choice.removeLast());
        }
        // At least one that needs more than one cave.
        if (puzzles > 0 && kinds.stream().noneMatch(Room.Kind::wide))
            kinds.set(0, random.nextBoolean() ? Room.Kind.CODE : Room.Kind.TWINS);
        for (int i = 0; i < fights; i++) kinds.add(Room.Kind.FIGHT);
        for (int i = 0; i < combats; i++) kinds.add(Room.Kind.COMBAT);
        for (int i = 0; i < survivals; i++) kinds.add(Room.Kind.SURVIVAL);
        // Every way to jump once before any comes twice.
        List<Room.Kind> jumps = new ArrayList<>(List.of(Room.Kind.JUMP, Room.Kind.BEAMS, Room.Kind.CRUMBLE));
        Collections.shuffle(jumps, random);
        for (int i = 0; i < parkours; i++) kinds.add(jumps.get(i % jumps.size()));
        // Not two of a kind in a row, if it can be helped.
        for (int i = 0; i < 200; i++) {
            Collections.shuffle(kinds, random);
            boolean varied = true;
            for (int j = 1; j < kinds.size(); j++)
                varied &= kinds.get(j).sort() != kinds.get(j - 1).sort();
            if (varied) break;
        }
        kinds.add(Room.Kind.ARENA);
        // Turns that would run into another room are tried again. Straight ahead always fits.
        for (int attempt = 0; !plan(slot, dungeon, kinds, lost, random, attempt < 3000); attempt++) {
            all.clear();
            stages.clear();
        }
    }

    /** Works out the blocks of every room. The rooms themselves are cheap to plan. */
    Layout carve() {
        all.forEach(Room::carve);
        return this;
    }

    private boolean plan(
            int slot, Config.Dungeon dungeon, List<Room.Kind> kinds, List<Integer> lost, Random random, boolean turns) {
        List<BoundingBox> taken = new ArrayList<>();
        taken.add(DungeonHall.box(slot));
        BlockPos at = DungeonHall.end(slot);
        Direction dir = Direction.SOUTH;
        // Every shape once before any comes twice.
        boolean hidden = false;
        int found = 0;
        List<Integer> caves = new ArrayList<>(), ways = new ArrayList<>();
        List<Room.Kind> kindsAndVault = new ArrayList<>(kinds);
        kindsAndVault.add(Room.Kind.VAULT);
        for (Room.Kind kind : kindsAndVault) {
            Room tunnel = new Room(
                    Room.Kind.TUNNEL,
                    dungeon,
                    at,
                    dir,
                    22 + random.nextInt(13),
                    !turns || random.nextInt(5) < 2 ? 0 : random.nextInt(2) * 2 - 1,
                    seed(ways, random));
            // One of the fights has a side cave with something to find.
            boolean secret = kind == Room.Kind.FIGHT && !hidden;
            // The others hide a letter, as long as there are any.
            boolean letter = (kind == Room.Kind.FIGHT && !secret || kind.monsters()) && found < lost.size();
            hidden |= secret;
            Room room = new Room(
                    kind,
                    dungeon,
                    tunnel.next(),
                    tunnel.nextDir(),
                    kind.length,
                    kind.ordinal() <= Room.Kind.VAULT.ordinal() && kind != Room.Kind.FIGHT
                                    || kind.wide()
                                    || secret
                                    || letter
                                    || !turns
                            ? 0
                            : random.nextInt(3) - 1,
                    seed(caves, random));
            List<Room> parts = new ArrayList<>(List.of(tunnel, room));
            if (kind.wide())
                for (int side = 0; side < 2; side++)
                    parts.addAll(room.branch(side, 18 + random.nextInt(8), bend(random, turns), seed(ways, random)));
            if (secret) {
                parts.addAll(room.branch(
                        random.nextInt(2), 18 + random.nextInt(8), bend(random, turns), seed(ways, random)));
                room.dens.getLast().secret = true;
            }
            if (letter)
                parts.addAll(room.hide(
                        random.nextInt(2),
                        18 + random.nextInt(8),
                        bend(random, turns),
                        lost.get(found++),
                        seed(ways, random)));
            for (Room one : parts) {
                BoundingBox box = one.box();
                if (taken.stream().anyMatch(box::intersects)
                        || !DungeonHall.contains(slot, new BlockPos(box.minX() - 40, 0, 0))
                        || !DungeonHall.contains(slot, new BlockPos(box.maxX() + 40, 0, 0))) return false;
                taken.add(box);
                all.add(one);
            }
            if (kind == Room.Kind.VAULT) vault = room;
            else stages.add(room);
            at = room.next();
            dir = room.nextDir();
        }
        return true;
    }

    /** Side caves are around a corner now and then. */
    private static int bend(Random random, boolean turns) {
        return turns && random.nextInt(3) == 0 ? random.nextInt(2) * 2 - 1 : 0;
    }

    /** A seed for a room with the next shape from the bag. */
    private static long seed(List<Integer> bag, Random random) {
        if (bag.isEmpty()) {
            for (int i = 0; i < Room.FORMS; i++) bag.add(i);
            Collections.shuffle(bag, random);
        }
        return (random.nextLong() >>> 8) * Room.FORMS + bag.removeLast();
    }
}
