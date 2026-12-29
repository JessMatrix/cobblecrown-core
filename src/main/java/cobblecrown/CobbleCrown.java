package cobblecrown;

import cobblecrown.altar.Altar;
import cobblecrown.altar.Souls;
import cobblecrown.dungeon.Bosses;
import cobblecrown.dungeon.Dungeons;
import cobblecrown.dungeon.Hoards;
import cobblecrown.dungeon.Lore;
import cobblecrown.dungeon.Trials;
import cobblecrown.farm.Crops;
import cobblecrown.jobs.Jobs;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/** Where the mod starts: registers its content and loads the settings. */
@Mod(CobbleCrown.ID)
public final class CobbleCrown {
    public static final String ID = "cobblecrown";
    public static final Logger LOG = LogUtils.getLogger();

    public CobbleCrown(IEventBus modBus) {
        Config.load();
        Content.register(modBus);
        modBus.addListener(ConfigSync::register);
        NeoForge.EVENT_BUS.register(CommonEvents.class);
        NeoForge.EVENT_BUS.register(ConfigSync.class);
        NeoForge.EVENT_BUS.register(Crops.class);
        NeoForge.EVENT_BUS.register(Jobs.class);
        NeoForge.EVENT_BUS.register(Altar.class);
        NeoForge.EVENT_BUS.register(Dungeons.class);
        NeoForge.EVENT_BUS.register(Bosses.class);
        NeoForge.EVENT_BUS.register(Hoards.class);
        NeoForge.EVENT_BUS.register(Trials.class);
        NeoForge.EVENT_BUS.register(Lore.class);
        Souls.register();
        Trials.register();
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }
}
