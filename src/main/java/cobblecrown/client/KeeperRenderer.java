package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.Content;
import cobblecrown.dungeon.Keeper;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Draws the people of the trials. Every keeper has a model of their own, and every warden is a large creature. */
@EventBusSubscriber(modid = CobbleCrown.ID, value = Dist.CLIENT)
public final class KeeperRenderer extends EntityRenderer<Keeper> {
    private final Map<String, Body> wardens = new HashMap<>();
    private final Map<String, List<Body>> keepers = new HashMap<>();

    private KeeperRenderer(EntityRendererProvider.Context context) {
        super(context);
        for (String type : types()) {
            wardens.put(type, new Body(context, warden(type), 1.1F, 1.35F));
            keepers.put(
                    type,
                    keepers(type).stream()
                            .map(key -> new Body(context, key, 0.5F, 0.92F))
                            .toList());
        }
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Content.KEEPER.get(), KeeperRenderer::new);
    }

    private static List<String> types() {
        return Stream.concat(Config.TYPES.stream(), Stream.of("masters")).toList();
    }

    private static String warden(String type) {
        return type + "_warden";
    }

    /** Every look there is for this type. */
    private static List<String> keepers(String type) {
        return Stream.iterate(0, i -> i + 1)
                .map(i -> "keeper_" + type + "_" + i)
                .takeWhile(CreatureModel::exists)
                .toList();
    }

    /** The names of all models of keepers and wardens. */
    static List<String> models() {
        List<String> all = new ArrayList<>();
        for (String type : types()) {
            all.add(warden(type));
            all.addAll(keepers(type));
        }
        return all;
    }

    private Body body(Keeper keeper) {
        String type = wardens.containsKey(keeper.look()) ? keeper.look() : "normal";
        if (keeper.warden()) return wardens.get(type);
        List<Body> all = keepers.get(type);
        return all.get(Math.floorMod(keeper.index(), all.size()));
    }

    @Override
    public void render(Keeper keeper, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        body(keeper).render(keeper, yaw, partial, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(Keeper keeper) {
        return body(keeper).getTextureLocation(keeper);
    }

    /** One model with its texture and the parts that glow. */
    private static final class Body extends MobRenderer<Keeper, CreatureModel<Keeper>> {
        private final ResourceLocation texture;
        private final float size;

        private Body(EntityRendererProvider.Context context, String key, float shadow, float size) {
            super(context, new CreatureModel<>(context.bakeLayer(CreatureModel.layer(key)), key), shadow);
            this.size = size;
            texture = CreatureRenderer.texture(key);
            ResourceLocation glow = CreatureRenderer.glow(key);
            addLayer(new CreatureRenderer.Glow<>(this, keeper -> glow));
        }

        @Override
        protected void scale(Keeper keeper, PoseStack pose, float partial) {
            pose.scale(size, size, size);
        }

        @Override
        public ResourceLocation getTextureLocation(Keeper keeper) {
            return texture;
        }
    }
}
