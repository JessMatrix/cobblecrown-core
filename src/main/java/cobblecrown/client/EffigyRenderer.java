package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.Content;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.client.render.item.PokemonItemRenderer;
import com.cobblemon.mod.common.item.PokemonItem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** Draws an effigy as its Pokemon, standing on a base in the colour of its first type. */
@EventBusSubscriber(modid = CobbleCrown.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class EffigyRenderer extends BlockEntityWithoutLevelRenderer {
    /** @param pokemon how Cobblemon calls it, with its form */
    private record Look(ResourceLocation species, String pokemon, ModelResourceLocation base) {}

    private final PokemonItemRenderer pokemon = new PokemonItemRenderer();
    private final Map<Item, Look> looks = new HashMap<>();
    /** Cobblemon's own item for each Pokemon. */
    private final Map<String, ItemStack> models = new HashMap<>();

    private EffigyRenderer() {
        super(
                Minecraft.getInstance().getBlockEntityRenderDispatcher(),
                Minecraft.getInstance().getEntityModels());
        // The mod's own list, because the items exist before a world is joined.
        Config.defaultPity()
                .legends()
                .values()
                .forEach(p -> looks.put(
                        Content.EFFIGIES.get(p.key()).get(),
                        new Look(
                                ResourceLocation.fromNamespaceAndPath(
                                        "cobblemon", p.pokemon().split(" ")[0]),
                                p.pokemon(),
                                base(p.types().getFirst()))));
    }

    private static ModelResourceLocation base(String type) {
        return ModelResourceLocation.standalone(CobbleCrown.id("item/effigy_base_" + type));
    }

    @SubscribeEvent
    public static void models(ModelEvent.RegisterAdditional event) {
        Config.TYPES.forEach(type -> event.register(base(type)));
    }

    @SubscribeEvent
    public static void extensions(RegisterClientExtensionsEvent event) {
        event.registerItem(
                new IClientItemExtensions() {
                    private EffigyRenderer renderer;

                    @Override
                    public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                        if (renderer == null) renderer = new EffigyRenderer();
                        return renderer;
                    }
                },
                Content.EFFIGIES.values().stream().map(item -> item.get()).toArray(Item[]::new));
    }

    @Override
    public void renderByItem(
            ItemStack stack,
            ItemDisplayContext context,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        Look look = looks.get(stack.getItem());
        if (look == null) return;
        Minecraft mc = Minecraft.getInstance();
        BakedModel base = mc.getModelManager().getModel(look.base);
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        base = base.applyTransform(context, pose, false);
        // Behind the Pokemon in slots.
        pose.translate(-0.5, -0.5, context == ItemDisplayContext.GUI ? -4.5 : -0.5);
        mc.getItemRenderer()
                .renderModelLists(base, stack, light, overlay, pose, buffers.getBuffer(Sheets.translucentItemSheet()));
        pose.popPose();
        // Unknown until the server has sent Cobblemon's data.
        if (PokemonSpecies.getByIdentifier(look.species) == null) return;
        pose.pushPose();
        pokemon.render(
                models.computeIfAbsent(look.pokemon, s -> PokemonItem.from(PokemonProperties.Companion.parse(s))),
                context,
                pose,
                buffers,
                light,
                overlay);
        pose.popPose();
    }
}
