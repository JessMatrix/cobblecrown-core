package cobblecrown;

import cobblecrown.altar.AltarCoreBlock;
import cobblecrown.altar.AltarCoreBlockEntity;
import cobblecrown.altar.AltarCoreItem;
import cobblecrown.altar.AltarPedestalBlock;
import cobblecrown.altar.EffigyItem;
import cobblecrown.dungeon.Bolt;
import cobblecrown.dungeon.Creature;
import cobblecrown.dungeon.GateCoreBlock;
import cobblecrown.dungeon.GateCoreBlockEntity;
import cobblecrown.dungeon.GateDoorBlock;
import cobblecrown.dungeon.GateStoneBlock;
import cobblecrown.dungeon.GateVeilBlock;
import cobblecrown.dungeon.Keeper;
import cobblecrown.dungeon.RuneBlock;
import cobblecrown.economy.ContractBoardBlock;
import cobblecrown.economy.LeagueShopBlock;
import cobblecrown.economy.LeagueShopBlockEntity;
import cobblecrown.economy.SellingBinBlock;
import cobblecrown.economy.SellingBinBlockEntity;
import cobblecrown.economy.SellingBinMenu;
import cobblecrown.farm.WateringCanItem;
import cobblecrown.jobs.JobWhistleItem;
import cobblecrown.jobs.PokeChestBlock;
import cobblecrown.jobs.PokeChestBlockEntity;
import com.mojang.serialization.MapCodec;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Every item and block. Names and tooltips are in the language file, looks are in assets/. */
public final class Content {
    private static final String[] ESSENCES = {
        "ignis",
        "netherite_monstrosity",
        "ender_guardian",
        "the_harbinger",
        "the_leviathan",
        "ancient_remnant",
        "maledictus",
        "scylla",
        "ferrous_wroughtnaut",
        "frostmaw",
        "umvuthi",
        "sculptor",
        "lich",
        "obsidilith",
        "gauntlet",
        "void_blossom",
        "wilden_boss",
        "dead_king",
        "fire_boss"
    };
    private static final String[] SUMMON_ITEMS = {
        "glacial_wing",
        "storm_wing",
        "ember_wing",
        "cruel_wing",
        "thunderous_wing",
        "malevolent_wing",
        "old_sea_map",
        "ancient_dna_sample",
        "thunder_ash",
        "volcano_ash",
        "north_wind_ash",
        "silver_wing",
        "rainbow_wing",
        "gs_ball",
        "rock_tablet",
        "ice_tablet",
        "steel_tablet",
        "red_eon_ticket",
        "blue_eon_ticket",
        "awakened_blue_orb",
        "awakened_red_orb",
        "jade_orb",
        "wish_tag",
        "meteorite_shard",
        "acuity_crystal",
        "verity_crystal",
        "valor_crystal",
        "temporal_orb",
        "spatial_orb",
        "distortion_orb",
        "magma_stone",
        "colossus_tablet",
        "lunar_wing",
        "member_card",
        "sea_temple_egg",
        "drifting_egg",
        "gratitude_bouquet",
        "azure_flute",
        "liberty_pass",
        "iron_will_crest",
        "cavern_crest",
        "grassland_crest",
        "resolute_blade",
        "cyclone_incense",
        "tempest_incense",
        "harvest_incense",
        "light_stone",
        "dark_stone",
        "boundary_shard",
        "relic_song",
        "plasma_cassette",
        "sapling_of_life",
        "cocoon_of_ruin",
        "order_core",
        "heart_diamond",
        "djinn_ring",
        "steam_core",
        "rks_core",
        "melemele_totem",
        "akala_totem",
        "ulaula_totem",
        "poni_totem",
        "nebula_fragment",
        "prism_core",
        "soul_heart",
        "shadow_fragment",
        "volt_fang",
        "mystery_box",
        "faded_sword",
        "faded_shield",
        "eternal_core",
        "dojo_scroll",
        "vine_cloak",
        "electric_tablet",
        "dragon_tablet",
        "iceroot_carrot",
        "shaderoot_carrot",
        "wooden_crown",
        "blossom_incense",
        "purple_stake",
        "yellow_stake",
        "green_stake",
        "blue_stake",
        "scarlet_book",
        "violet_book",
        "chain_of_might",
        "chain_of_mind",
        "chain_of_charm",
        "festival_mask",
        "stellar_shell",
        "binding_mochi"
    };

    // Each has a core in the League Shop: <name>_ball_core.
    private static final String[] BALLS = {
        "poke",
        "citrine",
        "verdant",
        "azure",
        "roseate",
        "slate",
        "premier",
        "heal",
        "safari",
        "great",
        "dive",
        "fast",
        "friend",
        "heavy",
        "level",
        "lure",
        "moon",
        "nest",
        "net",
        "park",
        "sport",
        "dusk",
        "love",
        "luxury",
        "quick",
        "repeat",
        "timer",
        "ultra",
        "dream",
        "beast",
        "ancient_poke",
        "ancient_citrine",
        "ancient_verdant",
        "ancient_azure",
        "ancient_roseate",
        "ancient_slate",
        "ancient_ivory",
        "ancient_great",
        "ancient_ultra",
        "ancient_feather",
        "ancient_wing",
        "ancient_jet",
        "ancient_heavy",
        "ancient_leaden",
        "ancient_gigaton"
    };

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CobbleCrown.ID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CobbleCrown.ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CobbleCrown.ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, CobbleCrown.ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CobbleCrown.ID);
    private static final DeferredRegister<MapCodec<? extends IGlobalLootModifier>> LOOT =
            DeferredRegister.create(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, CobbleCrown.ID);

    public static final DeferredBlock<Block> SELLING_BIN = BLOCKS.registerBlock(
            "selling_bin", SellingBinBlock::new, wood().noOcclusion().pushReaction(PushReaction.BLOCK));
    public static final DeferredBlock<Block> LEAGUE_SHOP = BLOCKS.registerBlock(
            "league_shop",
            LeagueShopBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .sound(SoundType.WOOD)
                    .strength(3)
                    .noOcclusion()
                    // The two lanterns.
                    .lightLevel(s -> s.getValue(LeagueShopBlock.ROW) == 1 && !s.getValue(LeagueShopBlock.BACK) ? 13 : 0)
                    .pushReaction(PushReaction.BLOCK));
    public static final DeferredBlock<Block> CONTRACT_BOARD = BLOCKS.registerBlock(
            "contract_board", ContractBoardBlock::new, wood().noOcclusion().pushReaction(PushReaction.BLOCK));
    public static final DeferredBlock<Block> POKE_CHEST =
            BLOCKS.registerBlock("poke_chest", PokeChestBlock::new, wood());

    // The rest of the altar is built from normal blocks, see Altar.STRUCTURE.
    public static final DeferredBlock<Block> ALTAR = BLOCKS.registerBlock(
            "legend_altar",
            AltarCoreBlock::new,
            altar(SoundType.STONE).noOcclusion().lightLevel(s -> 15));
    public static final DeferredBlock<Block> PITY_ALTAR = BLOCKS.registerBlock(
            "pity_altar",
            AltarCoreBlock::new,
            altar(SoundType.STONE).noOcclusion().lightLevel(s -> 15));
    public static final DeferredBlock<Block> ALTAR_PEDESTAL = BLOCKS.registerBlock(
            "altar_pedestal", AltarPedestalBlock::new, altar(SoundType.STONE).noOcclusion());

    // The dungeon gate, see Gate. Only the tome is an item: the rest comes and goes by itself and cannot be broken.
    public static final DeferredBlock<Block> GATE_CORE = BLOCKS.registerBlock(
            "gate_core",
            GateCoreBlock::new,
            altar(SoundType.STONE).noOcclusion().lightLevel(s -> 9));
    public static final DeferredBlock<Block> GATE_STONE = BLOCKS.registerBlock(
            "gate_stone",
            GateStoneBlock::new,
            altar(SoundType.DEEPSLATE_BRICKS).strength(-1, 3600000).noLootTable());
    public static final DeferredBlock<Block> GATE_DOOR = BLOCKS.registerBlock(
            "gate_door",
            GateDoorBlock::new,
            altar(SoundType.WOOD)
                    .mapColor(MapColor.WOOD)
                    .strength(-1, 3600000)
                    .noLootTable()
                    .noOcclusion());
    public static final DeferredBlock<Block> GATE_VEIL = BLOCKS.registerBlock(
            "gate_veil",
            GateVeilBlock::new,
            altar(SoundType.GLASS)
                    .mapColor(MapColor.COLOR_CYAN)
                    .strength(-1, 3600000)
                    .noLootTable()
                    .noOcclusion()
                    .noCollission()
                    .lightLevel(s -> 11));

    /** The runes of the dungeon puzzles. */
    public static final DeferredBlock<Block> RUNE = BLOCKS.registerBlock(
            "dungeon_rune",
            RuneBlock::new,
            altar(SoundType.DEEPSLATE_BRICKS)
                    .noOcclusion()
                    .strength(-1, 3600000)
                    .noLootTable());

    public static final DeferredItem<Item> JOB_WHISTLE =
            ITEMS.registerItem("job_whistle", JobWhistleItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<Item> ALTAR_ITEM = ITEMS.registerItem(
            "legend_altar",
            p -> new AltarCoreItem(ALTAR.get(), p),
            new Item.Properties().rarity(Rarity.EPIC).stacksTo(1));
    public static final DeferredItem<Item> PITY_ALTAR_ITEM = ITEMS.registerItem(
            "pity_altar",
            p -> new AltarCoreItem(PITY_ALTAR.get(), p),
            new Item.Properties().rarity(Rarity.RARE).stacksTo(1));
    public static final DeferredItem<BlockItem> GATE_CORE_ITEM = ITEMS.registerSimpleBlockItem(
            GATE_CORE, new Item.Properties().rarity(Rarity.RARE).stacksTo(1));
    /** Species to its effigy, for every Pokemon the mod's own pity.json lists. */
    public static final Map<String, DeferredItem<Item>> EFFIGIES = new LinkedHashMap<>();

    public static final Supplier<BlockEntityType<SellingBinBlockEntity>> SELLING_BIN_ENTITY = BLOCK_ENTITIES.register(
            "selling_bin",
            () -> BlockEntityType.Builder.of(SellingBinBlockEntity::new, SELLING_BIN.get())
                    .build(null));
    public static final Supplier<BlockEntityType<LeagueShopBlockEntity>> LEAGUE_SHOP_ENTITY = BLOCK_ENTITIES.register(
            "league_shop",
            () -> BlockEntityType.Builder.of(LeagueShopBlockEntity::new, LEAGUE_SHOP.get())
                    .build(null));
    public static final Supplier<MenuType<SellingBinMenu>> SELLING_BIN_MENU =
            MENUS.register("selling_bin", () -> new MenuType<>(SellingBinMenu::new, FeatureFlags.VANILLA_SET));
    public static final Supplier<BlockEntityType<PokeChestBlockEntity>> POKE_CHEST_ENTITY = BLOCK_ENTITIES.register(
            "poke_chest",
            () -> BlockEntityType.Builder.of(PokeChestBlockEntity::new, POKE_CHEST.get())
                    .build(null));

    public static final Supplier<BlockEntityType<AltarCoreBlockEntity>> ALTAR_ENTITY = BLOCK_ENTITIES.register(
            "legend_altar",
            () -> BlockEntityType.Builder.of(AltarCoreBlockEntity::new, ALTAR.get(), PITY_ALTAR.get())
                    .build(null));

    public static final Supplier<BlockEntityType<GateCoreBlockEntity>> GATE_ENTITY = BLOCK_ENTITIES.register(
            "gate_core",
            () -> BlockEntityType.Builder.of(GateCoreBlockEntity::new, GATE_CORE.get())
                    .build(null));

    private static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, CobbleCrown.ID);
    /** Who waits in the badge trials. */
    public static final Supplier<EntityType<Keeper>> KEEPER = ENTITIES.register(
            "keeper",
            () -> EntityType.Builder.of(Keeper::new, MobCategory.MISC)
                    .sized(0.6F, 1.95F)
                    .eyeHeight(1.7F)
                    .clientTrackingRange(8)
                    .build(CobbleCrown.ID + ":keeper"));

    /** The monsters of the trials, five for each type. */
    public static final Map<String, Supplier<EntityType<Creature>>> CREATURES = new LinkedHashMap<>();

    static {
        Creature.ROSTER.forEach((key, info) -> CREATURES.put(key, ENTITIES.register(key, () -> {
            var builder = EntityType.Builder.of(Creature::new, MobCategory.MONSTER)
                    .sized(info.width(), info.height())
                    .eyeHeight(info.height() * 0.8F)
                    .clientTrackingRange(8);
            return (info.type().equals("fire") ? builder.fireImmune() : builder).build(CobbleCrown.ID + ":" + key);
        })));
    }
    /** What some of them throw. */
    public static final Supplier<EntityType<Bolt>> BOLT = ENTITIES.register(
            "bolt",
            () -> EntityType.Builder.<Bolt>of(Bolt::new, MobCategory.MISC)
                    .sized(0.35F, 0.35F)
                    .clientTrackingRange(4)
                    .updateInterval(2)
                    .build(CobbleCrown.ID + ":bolt"));

    static {
        for (DeferredBlock<Block> block : List.of(SELLING_BIN, LEAGUE_SHOP, CONTRACT_BOARD, POKE_CHEST, ALTAR_PEDESTAL))
            ITEMS.registerSimpleBlockItem(block);

        for (String can : new String[] {"copper", "iron", "diamond"}) {
            int uses = Math.max(1, Config.CropOptions.canUses.getOrDefault(can, 32));
            ITEMS.registerItem(
                    can + "_watering_can",
                    p -> new WateringCanItem(can, p),
                    new Item.Properties().durability(uses).setNoRepair());
        }

        for (String essence : ESSENCES)
            simple(
                    "essence_" + essence,
                    new Item.Properties().rarity(Rarity.RARE).fireResistant());
        for (String name : new String[] {
            "attuned_tectonic_relic", "attuned_abyssal_relic", "attuned_astral_relic", "charged_master_casing"
        }) simple(name, glowing().rarity(Rarity.EPIC));
        for (String name : new String[] {
            "unattuned_relic", "tectonic_legendary_core", "abyssal_legendary_core", "astral_legendary_core"
        }) simple(name, glowing());
        for (String name : new String[] {
            "uncharged_master_casing",
            "incomplete_master_ball",
            "incomplete_tectonic_core",
            "incomplete_abyssal_core",
            "incomplete_astral_core",
            "incomplete_gear",
            "blank_poke_rod"
        }) simple(name, new Item.Properties());
        for (String ball : BALLS) simple(ball + "_ball_core", new Item.Properties());
        for (String name : new String[] {"ball_shell", "ball_latch", "unfinished_ball"})
            simple(name, new Item.Properties());
        for (String type : Config.TYPES)
            for (String name : new String[] {type + "_soul", type + "_spirit_stone"})
                simple(name, new Item.Properties());
        for (String type : Config.TYPES)
            simple(
                    type + "_badge",
                    new Item.Properties().rarity(Rarity.UNCOMMON).stacksTo(1).fireResistant());
        simple("masters_badge", glowing().rarity(Rarity.EPIC).stacksTo(1).fireResistant());
        simple("blank_effigy", new Item.Properties());
        Config.defaultPity()
                .legends()
                .values()
                .forEach(p -> EFFIGIES.put(
                        p.key(),
                        ITEMS.registerItem(
                                p.key() + "_effigy",
                                properties -> new EffigyItem(p.name(), properties),
                                new Item.Properties().rarity(Rarity.UNCOMMON).stacksTo(16))));
        for (String name : SUMMON_ITEMS)
            simple(name, glowing().rarity(Rarity.EPIC).stacksTo(1));

        LOOT.register("remove_items", () -> RemoveItemsModifier.CODEC);
        TABS.register(
                "main",
                () -> CreativeModeTab.builder()
                        .title(Component.translatable("itemGroup.cobblecrown"))
                        .icon(() -> ALTAR_ITEM.get().getDefaultInstance())
                        .displayItems(
                                (parameters, output) -> ITEMS.getEntries().forEach(item -> output.accept(item.get())))
                        .build());
    }

    private Content() {}

    static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITIES.register(modBus);
        MENUS.register(modBus);
        modBus.addListener((EntityAttributeCreationEvent event) -> {
            event.put(KEEPER.get(), Keeper.attributes().build());
            CREATURES.forEach((key, type) -> event.put(
                    type.get(), Creature.attributes(Creature.ROSTER.get(key)).build()));
        });
        TABS.register(modBus);
        LOOT.register(modBus);
        modBus.addListener(Content::capabilities);
    }

    private static final Map<String, Block> ALTAR_BLOCKS = new ConcurrentHashMap<>();

    /** The block with this ID, remembered because the altar looks up a thousand at a time. */
    public static Block altarBlock(String name) {
        return ALTAR_BLOCKS.computeIfAbsent(name, id -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)));
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        event.registerBlock(
                Capabilities.ItemHandler.BLOCK,
                (level, pos, state, entity, side) -> SellingBinBlock.machines(level, pos, state),
                SELLING_BIN.get());
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK, POKE_CHEST_ENTITY.get(), (chest, side) -> new InvWrapper(chest));
    }

    private static void simple(String name, Item.Properties properties) {
        ITEMS.registerItem(name, Item::new, properties);
    }

    private static Item.Properties glowing() {
        return new Item.Properties().component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
    }

    private static BlockBehaviour.Properties wood() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD)
                .sound(SoundType.WOOD)
                .strength(2)
                .ignitedByLava();
    }

    private static BlockBehaviour.Properties altar(SoundType sound) {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.DEEPSLATE)
                .sound(sound)
                .strength(2, 3600000)
                .pushReaction(PushReaction.BLOCK);
    }
}
