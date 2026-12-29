package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Content;
import cobblecrown.dungeon.Creature;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.function.Function;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Draws the monsters of the trials, with eyes and fires that shine in the dark. */
@EventBusSubscriber(modid = CobbleCrown.ID, value = Dist.CLIENT)
public final class CreatureRenderer extends MobRenderer<Creature, CreatureModel<Creature>> {
    private final ResourceLocation texture;

    private CreatureRenderer(EntityRendererProvider.Context context, Creature.Info info) {
        super(
                context,
                new CreatureModel<>(context.bakeLayer(CreatureModel.layer(info.key())), info.key()),
                Math.min(1.2F, info.width() * 0.6F));
        texture = texture(info.key());
        ResourceLocation glow = glow(info.key());
        addLayer(new Glow<>(this, creature -> glow));
    }

    @SubscribeEvent
    public static void layers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        for (String key : Creature.ROSTER.keySet())
            event.registerLayerDefinition(CreatureModel.layer(key), () -> CreatureModel.create(key));
        for (String key : KeeperRenderer.models())
            event.registerLayerDefinition(CreatureModel.layer(key), () -> CreatureModel.create(key));
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        Content.CREATURES.forEach((key, type) -> event.registerEntityRenderer(
                type.get(), context -> new CreatureRenderer(context, Creature.ROSTER.get(key))));
        event.registerEntityRenderer(Content.BOLT.get(), NoopRenderer::new);
    }

    static ResourceLocation texture(String key) {
        return CobbleCrown.id("textures/entity/creature/" + key + ".png");
    }

    static ResourceLocation glow(String key) {
        return CobbleCrown.id("textures/entity/creature/" + key + "_glow.png");
    }

    @Override
    public ResourceLocation getTextureLocation(Creature creature) {
        return texture;
    }

    /** The parts that shine. */
    static final class Glow<T extends LivingEntity> extends RenderLayer<T, CreatureModel<T>> {
        private final Function<T, ResourceLocation> texture;

        Glow(RenderLayerParent<T, CreatureModel<T>> parent, Function<T, ResourceLocation> texture) {
            super(parent);
            this.texture = texture;
        }

        @Override
        public void render(
                PoseStack pose,
                MultiBufferSource buffers,
                int light,
                T entity,
                float walk,
                float speed,
                float partial,
                float age,
                float yaw,
                float pitch) {
            if (!entity.isInvisible())
                getParentModel()
                        .renderToBuffer(
                                pose,
                                buffers.getBuffer(RenderType.eyes(texture.apply(entity))),
                                0xF000F0,
                                OverlayTexture.NO_OVERLAY);
        }
    }
}
