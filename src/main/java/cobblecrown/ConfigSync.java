package cobblecrown;

import cobblecrown.altar.Altar;
import cobblecrown.client.AltarScreen;
import cobblecrown.client.ContractScreen;
import cobblecrown.client.GateScreen;
import cobblecrown.client.ShopScreen;
import cobblecrown.dungeon.Badges;
import cobblecrown.dungeon.Dungeons;
import cobblecrown.economy.Contracts;
import cobblecrown.economy.SellingBinMenu;
import cobblecrown.economy.Shop;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Sends the server's prices and altar rules to players, because their tooltips show them. */
public final class ConfigSync {
    public record Tooltips(String json) implements CustomPacketPayload {
        public static final Type<Tooltips> TYPE = new Type<>(CobbleCrown.id("tooltips"));
        public static final StreamCodec<ByteBuf, Tooltips> CODEC =
                ByteBufCodecs.stringUtf8(1 << 20).map(Tooltips::new, Tooltips::json);

        @Override
        public Type<Tooltips> type() {
            return TYPE;
        }
    }

    /** Opens the altar's screen, with the items on its pedestals. */
    public record OpenAltar(BlockPos core, List<String> pedestals) implements CustomPacketPayload {
        public static final Type<OpenAltar> TYPE = new Type<>(CobbleCrown.id("open_altar"));
        public static final StreamCodec<ByteBuf, OpenAltar> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                OpenAltar::core,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(16)),
                OpenAltar::pedestals,
                OpenAltar::new);

        @Override
        public Type<OpenAltar> type() {
            return TYPE;
        }
    }

    /** The player pressed the button that shapes this Pokemon's effigy. */
    public record ShapeEffigy(BlockPos core, String pokemon) implements CustomPacketPayload {
        public static final Type<ShapeEffigy> TYPE = new Type<>(CobbleCrown.id("shape_effigy"));
        public static final StreamCodec<ByteBuf, ShapeEffigy> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                ShapeEffigy::core,
                ByteBufCodecs.stringUtf8(64),
                ShapeEffigy::pokemon,
                ShapeEffigy::new);

        @Override
        public Type<ShapeEffigy> type() {
            return TYPE;
        }
    }

    /** Opens the Contract Board, with everything it shows. */
    public record OpenContracts(BlockPos board, String view) implements CustomPacketPayload {
        public static final Type<OpenContracts> TYPE = new Type<>(CobbleCrown.id("open_contracts"));
        public static final StreamCodec<ByteBuf, OpenContracts> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                OpenContracts::board,
                ByteBufCodecs.stringUtf8(1 << 16),
                OpenContracts::view,
                OpenContracts::new);

        @Override
        public Type<OpenContracts> type() {
            return TYPE;
        }
    }

    /** The player hands over this Pokemon for a contract. */
    public record Deliver(BlockPos board, long round, int index, UUID pokemon) implements CustomPacketPayload {
        public static final Type<Deliver> TYPE = new Type<>(CobbleCrown.id("deliver"));
        public static final StreamCodec<ByteBuf, Deliver> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                Deliver::board,
                ByteBufCodecs.VAR_LONG,
                Deliver::round,
                ByteBufCodecs.VAR_INT,
                Deliver::index,
                UUIDUtil.STREAM_CODEC,
                Deliver::pokemon,
                Deliver::new);

        @Override
        public Type<Deliver> type() {
            return TYPE;
        }
    }

    /** Opens the League Shop, or tells the open screen what has changed. */
    public record OpenShop(BlockPos core, String view) implements CustomPacketPayload {
        public static final Type<OpenShop> TYPE = new Type<>(CobbleCrown.id("open_shop"));
        public static final StreamCodec<ByteBuf, OpenShop> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                OpenShop::core,
                ByteBufCodecs.stringUtf8(1 << 18),
                OpenShop::view,
                OpenShop::new);

        @Override
        public Type<OpenShop> type() {
            return TYPE;
        }
    }

    /** The player buys something. The price is the one they saw, in case it has changed. */
    public record Buy(BlockPos core, String item, boolean deal, int price, int times) implements CustomPacketPayload {
        public static final Type<Buy> TYPE = new Type<>(CobbleCrown.id("buy"));
        public static final StreamCodec<ByteBuf, Buy> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                Buy::core,
                ByteBufCodecs.stringUtf8(256),
                Buy::item,
                ByteBufCodecs.BOOL,
                Buy::deal,
                ByteBufCodecs.VAR_INT,
                Buy::price,
                ByteBufCodecs.VAR_INT,
                Buy::times,
                Buy::new);

        @Override
        public Type<Buy> type() {
            return TYPE;
        }
    }

    /** The player asks the Smith about the pages of the tome. */
    public record AskSmith(BlockPos core) implements CustomPacketPayload {
        public static final Type<AskSmith> TYPE = new Type<>(CobbleCrown.id("ask_smith"));
        public static final StreamCodec<ByteBuf, AskSmith> CODEC =
                BlockPos.STREAM_CODEC.map(AskSmith::new, AskSmith::core);

        @Override
        public Type<AskSmith> type() {
            return TYPE;
        }
    }

    /** The ledger of the Selling Bin that the player has open. */
    public record BinView(int menu, String view) implements CustomPacketPayload {
        public static final Type<BinView> TYPE = new Type<>(CobbleCrown.id("bin_view"));
        public static final StreamCodec<ByteBuf, BinView> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, BinView::menu, ByteBufCodecs.stringUtf8(1 << 16), BinView::view, BinView::new);

        @Override
        public Type<BinView> type() {
            return TYPE;
        }
    }

    /** Opens the gate's screen. */
    public record ReadTome(BlockPos core) implements CustomPacketPayload {
        public static final Type<ReadTome> TYPE = new Type<>(CobbleCrown.id("read_tome"));
        public static final StreamCodec<ByteBuf, ReadTome> CODEC =
                BlockPos.STREAM_CODEC.map(ReadTome::new, ReadTome::core);

        @Override
        public Type<ReadTome> type() {
            return TYPE;
        }
    }

    /** The player pays for this dungeon. */
    public record OpenDungeon(BlockPos core, String dungeon) implements CustomPacketPayload {
        public static final Type<OpenDungeon> TYPE = new Type<>(CobbleCrown.id("open_dungeon"));
        public static final StreamCodec<ByteBuf, OpenDungeon> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC,
                OpenDungeon::core,
                ByteBufCodecs.stringUtf8(64),
                OpenDungeon::dungeon,
                OpenDungeon::new);

        @Override
        public Type<OpenDungeon> type() {
            return TYPE;
        }
    }

    /** What this player has earned in the trials. */
    public record BadgeNews(String json) implements CustomPacketPayload {
        public static final Type<BadgeNews> TYPE = new Type<>(CobbleCrown.id("badges"));
        public static final StreamCodec<ByteBuf, BadgeNews> CODEC =
                ByteBufCodecs.STRING_UTF8.map(BadgeNews::new, BadgeNews::json);

        @Override
        public Type<BadgeNews> type() {
            return TYPE;
        }
    }

    public static BadgeNews news(Badges badges) {
        JsonObject json = new JsonObject();
        json.add("badges", new Gson().toJsonTree(badges));
        json.addProperty("today", Badges.today());
        return new BadgeNews(json.toString());
    }

    /** What the player on this client has earned, and the server's date. */
    public static Badges badges = new Badges();

    public static long today;
    public static Config.BadgeRules badgeRules = Config.badgeRules;

    /** Run on the client after new values arrive. */
    public static Runnable onChange = () -> {};
    /** What tooltips show: the values of the server the player is on. */
    public static Map<String, Double> sellValues = Map.of();

    public static Map<String, Integer> coins = Map.of();
    public static Map<String, Config.Legend> legends = Map.of();
    public static Config.Pity pity = new Config.Pity(Map.of(), Map.of());
    public static Map<String, Config.Dungeon> dungeons = Map.of();
    /** Summon item to what it summons, on either altar. */
    public static Map<String, Config.Legend> byItem = Map.of();

    public static boolean consumeSummonItem, consumeEffigy;

    private ConfigSync() {}

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("7")
                .optional()
                .playToClient(
                        OpenShop.TYPE,
                        OpenShop.CODEC,
                        (payload, context) ->
                                context.enqueueWork(() -> ShopScreen.open(payload.core(), payload.view())))
                .playToServer(
                        Buy.TYPE,
                        Buy.CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (context.player() instanceof ServerPlayer player) Shop.buy(player, payload);
                        }))
                .playToServer(
                        AskSmith.TYPE,
                        AskSmith.CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (context.player() instanceof ServerPlayer player) Shop.ask(player, payload.core());
                        }))
                .playToClient(
                        BinView.TYPE,
                        BinView.CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (context.player().containerMenu instanceof SellingBinMenu menu
                                    && menu.containerId == payload.menu())
                                menu.view = Contracts.GSON.fromJson(payload.view(), SellingBinMenu.View.class);
                        }))
                .playToClient(
                        BadgeNews.TYPE,
                        BadgeNews.CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            JsonObject json = new Gson().fromJson(payload.json(), JsonObject.class);
                            badges = new Gson().fromJson(json.get("badges"), Badges.class);
                            today = json.get("today").getAsLong();
                        }))
                .playToServer(
                        OpenDungeon.TYPE,
                        OpenDungeon.CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (context.player() instanceof ServerPlayer player)
                                Dungeons.request(player, payload.core(), payload.dungeon());
                        }))
                .playToClient(
                        ReadTome.TYPE,
                        ReadTome.CODEC,
                        (payload, context) -> context.enqueueWork(() -> GateScreen.open(payload.core())))
                .playToServer(
                        Deliver.TYPE,
                        Deliver.CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (context.player() instanceof ServerPlayer player) Contracts.request(player, payload);
                        }))
                .playToClient(
                        OpenContracts.TYPE,
                        OpenContracts.CODEC,
                        (payload, context) ->
                                context.enqueueWork(() -> ContractScreen.open(payload.board(), payload.view())))
                .playToServer(
                        ShapeEffigy.TYPE,
                        ShapeEffigy.CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (context.player() instanceof ServerPlayer player)
                                Altar.shape(player, payload.core(), payload.pokemon());
                        }))
                .playToClient(
                        OpenAltar.TYPE,
                        OpenAltar.CODEC,
                        (payload, context) ->
                                context.enqueueWork(() -> AltarScreen.open(payload.core(), payload.pedestals())))
                .playToClient(
                        Tooltips.TYPE,
                        Tooltips.CODEC,
                        (payload, context) -> context.enqueueWork(() -> receive(payload.json())));
    }

    @SubscribeEvent
    public static void onSync(OnDatapackSyncEvent event) {
        Tooltips payload = pack();
        event.getRelevantPlayers().forEach(player -> {
            if (player.connection.hasChannel(Tooltips.TYPE)) PacketDistributor.sendToPlayer(player, payload);
        });
    }

    public static Tooltips pack() {
        Gson gson = new Gson();
        JsonObject json = new JsonObject();
        json.add("sell", gson.toJsonTree(Config.EconomyOptions.sellValues));
        json.add("coins", gson.toJsonTree(Config.EconomyOptions.coins));
        JsonObject all = new JsonObject();
        Config.AltarOptions.legends.forEach((key, legend) -> all.add(key, gson.toJsonTree(legend)));
        json.add("legends", all);
        json.add("pity", Config.PityOptions.json);
        JsonObject dungeonList = new JsonObject();
        Config.DungeonOptions.dungeons.forEach((key, dungeon) -> dungeonList.add(key, gson.toJsonTree(dungeon)));
        json.add("dungeons", dungeonList);
        json.add("badges", Config.badgeJson);
        json.addProperty("consume_summon_item", Config.AltarOptions.consumeSummonItem);
        return new Tooltips(gson.toJson(json));
    }

    public static void receive(String text) {
        JsonObject json = new Gson().fromJson(text, JsonObject.class);
        Map<String, Double> sell = new LinkedHashMap<>();
        json.getAsJsonObject("sell")
                .entrySet()
                .forEach(e -> sell.put(e.getKey(), e.getValue().getAsDouble()));
        Map<String, Integer> coinMap = new LinkedHashMap<>();
        json.getAsJsonObject("coins")
                .entrySet()
                .forEach(e -> coinMap.put(e.getKey(), e.getValue().getAsInt()));
        sellValues = sell;
        coins = coinMap;
        legends = Config.legends(json.getAsJsonObject("legends"));
        pity = Config.pity(json.getAsJsonObject("pity"));
        consumeEffigy = json.getAsJsonObject("pity").get("consume_effigy").getAsBoolean();
        dungeons = Config.dungeons(json.getAsJsonObject("dungeons"));
        badgeRules = Config.badges(json.getAsJsonObject("badges"));
        Map<String, Config.Legend> items = new HashMap<>();
        legends.values().forEach(l -> items.put(l.item(), l));
        pity.legends().values().forEach(l -> items.put(l.item(), l));
        byItem = items;
        consumeSummonItem = json.get("consume_summon_item").getAsBoolean();
        onChange.run();
    }
}
