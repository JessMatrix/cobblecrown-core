package cobblecrown.dungeon;

import cobblecrown.Config;
import cobblecrown.Content;
import cobblecrown.FarmData;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** What there is to find off the way: pages of the story, and the letters that the Scribe hid. */
public final class Lore {
    /** Letters that fit on a page of a book. */
    private static final int PAGE = 210;

    private Lore() {}

    // ---- The lost letters ----
    /** Whether this was a mark on a wall or a lost letter. */
    static boolean press(ServerLevel level, Run run, BlockPos pos, ServerPlayer player) {
        Layout rooms = run.layout();
        if (rooms == null || !level.getBlockState(pos).is(Content.RUNE.get())) return false;
        for (Room room : rooms.all) {
            if (!room.box().isInside(pos)) continue;
            BlockPos at = room.carve().local(pos);
            if (at.equals(room.mark)) {
                room.unwall(level);
                Dungeons.say(player, "The wall was only a page. Something was hidden behind it.");
                return true;
            }
            if (room.letter < 0 || at.getX() != 0 || at.getZ() != 10) continue;
            if (!run.found.add(room.letter)) return true;
            for (int y = 1; y <= 2; y++)
                level.setBlock(
                        room.pos(0, y, 10),
                        level.getBlockState(room.pos(0, y, 10)).setValue(RuneBlock.LIT, false),
                        2);
            level.sendParticles(
                    ParticleTypes.END_ROD,
                    pos.getX() + 0.5,
                    pos.getY() + 0.5,
                    pos.getZ() + 0.5,
                    80,
                    0.5,
                    0.8,
                    0.5,
                    0.12);
            level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 3, 1.2F);
            char letter = Puzzle.LOST.charAt(room.letter - Puzzle.LETTERS.length());
            for (var id : run.inside)
                if (player.server.getPlayerList().getPlayer(id) instanceof ServerPlayer one)
                    one.displayClientMessage(
                            Component.literal("\u00a76The lost letter " + letter
                                    + " remembers its word.\u00a7r The vault holds more now."),
                            false);
            // Somebody came back for it when the vault was open already.
            if (run.room() == null) chest(level, run, run.found.size() - 1);
            FarmData.get(level.getServer()).setDirty();
            return true;
        }
        return false;
    }

    /** One more chest in the vault for every letter. */
    static void reward(ServerLevel level, Run run) {
        for (int i = 0; i < run.found.size(); i++) chest(level, run, i);
    }

    private static void chest(ServerLevel level, Run run, int i) {
        Room vault = run.layout().vault;
        // As many as there is room for.
        int place = vault.dungeon.chests().size() + i;
        if (place < 6) vault.chest(level, place, Config.LoreOptions.letterLoot);
    }

    // ---- The story ----
    /** Everybody reads something of their own in the side caves, and nothing twice before they know it all. */
    public static Config.Note note(Run run, ServerPlayer player) {
        List<Config.Note> all = Config.LoreOptions.notes;
        String had = run.notes.get(player.getUUID());
        for (Config.Note note : all) if (note.key().equals(had)) return note;
        Badges badges = Badges.of(player.server, player.getUUID());
        List<Config.Note> choice = new ArrayList<>();
        // The page of this dungeon comes first.
        for (Config.Note note : all)
            if (note.key().equals(run.dungeon) && !badges.notes.contains(note.key())) choice.add(note);
        // The others are found in the order of the file.
        if (choice.isEmpty())
            all.stream()
                    .filter(n -> Config.dungeon(n.key()) == null && !badges.notes.contains(n.key()))
                    .findFirst()
                    .ifPresent(choice::add);
        if (choice.isEmpty())
            for (Config.Note note : all)
                if (note.key().equals(run.dungeon) || Config.dungeon(note.key()) == null) choice.add(note);
        if (choice.isEmpty()) return null;
        Config.Note note = choice.get(new Random(run.seed).nextInt(choice.size()));
        run.notes.put(player.getUUID(), note.key());
        badges.notes.add(note.key());
        FarmData.get(player.server).setDirty();
        return note;
    }

    public static ItemStack book(Config.Note note) {
        List<Filterable<Component>> pages = new ArrayList<>();
        StringBuilder page = new StringBuilder();
        for (String word : note.text().split(" ")) {
            if (page.length() + word.length() > PAGE) {
                pages.add(
                        Filterable.passThrough(Component.literal(page.toString().strip())));
                page.setLength(0);
            }
            page.append(word).append(' ');
        }
        pages.add(Filterable.passThrough(Component.literal(page.toString().strip())));
        String title = note.title().isEmpty() ? "A torn page" : note.title();
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(
                DataComponents.WRITTEN_BOOK_CONTENT,
                new WrittenBookContent(
                        Filterable.passThrough(title.substring(0, Math.min(32, title.length()))),
                        note.by(),
                        0,
                        pages,
                        true));
        return book;
    }

    @SubscribeEvent
    public static void onLectern(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().dimension().equals(Dungeons.DIMENSION)
                || !event.getLevel().getBlockState(event.getPos()).is(Blocks.LECTERN)) return;
        event.setCanceled(true);
        event.setCancellationResult(
                InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Run run = Dungeons.of(player);
        Config.Note note = run == null ? null : note(run, player);
        if (note == null) return;
        // Their own copy, which they may take along.
        SimpleContainer copy = new SimpleContainer(book(note));
        player.openMenu(new SimpleMenuProvider(
                (id, inventory, who) -> new LecternMenu(id, copy, new SimpleContainerData(1)),
                Component.literal(note.title())));
    }
}
