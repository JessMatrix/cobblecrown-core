package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Content;
import cobblecrown.economy.LeagueShopBlock;
import cobblecrown.economy.LeagueShopBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** The Smith behind his counter, and today's deals on it. The stall itself is made of normal block models. */
@EventBusSubscriber(modid = CobbleCrown.ID, value = Dist.CLIENT)
public final class StallRenderer implements BlockEntityRenderer<LeagueShopBlockEntity> {
    /** How far he looks around, and from where the deals can be seen, in blocks. */
    private static final double LOOKS = 7, WARES = 24;

    private final SmithModel smith;

    private StallRenderer(BlockEntityRendererProvider.Context context) {
        smith = new SmithModel(context.getModelSet());
    }

    @SubscribeEvent
    public static void layers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(CreatureModel.layer(SmithModel.KEY), () -> CreatureModel.create(SmithModel.KEY));
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Content.LEAGUE_SHOP_ENTITY.get(), StallRenderer::new);
    }

    @SubscribeEvent
    public static void screens(RegisterMenuScreensEvent event) {
        event.register(Content.SELLING_BIN_MENU.get(), BinScreen::new);
    }

    @Override
    public void render(
            LeagueShopBlockEntity stall,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        if (stall.getLevel() == null) return;
        Direction facing = stall.getBlockState().getValue(LeagueShopBlock.FACING);
        BlockPos behind = stall.getBlockPos().relative(facing.getOpposite());
        // The light of the air he stands in, not of the counter.
        int air = LevelRenderer.getLightColor(stall.getLevel(), behind.above());
        pose.pushPose();
        pose.translate(0.5, 0, 0.5);
        // From here on north is the front.
        pose.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
        if (!stall.away()) smith(stall, facing, partial, pose, buffers, air);
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (stall.getBlockPos().closerToCenterThan(eye, WARES)) wares(stall, pose, buffers, air);
        pose.popPose();
    }

    private void smith(
            LeagueShopBlockEntity stall,
            Direction facing,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light) {
        BlockPos pos = stall.getBlockPos();
        float yaw = 0, pitch = 0;
        var player =
                stall.getLevel().getNearestPlayer(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, LOOKS, false);
        if (player != null) {
            Vec3 eyes = player.getEyePosition(partial),
                    his =
                            Vec3.atBottomCenterOf(pos.relative(facing.getOpposite()))
                                    .add(0, 1.65, 0),
                    way = eyes.subtract(his);
            yaw = Mth.wrapDegrees((float) Math.toDegrees(Mth.atan2(-way.x, way.z)) - facing.toYRot());
            pitch = (float) -Math.toDegrees(Mth.atan2(way.y, way.horizontalDistance()));
        }
        stall.look(Math.abs(yaw) > 100 ? 0 : yaw, Math.abs(yaw) > 100 ? 0 : pitch);
        pose.pushPose();
        pose.translate(0, 0, 0.92);
        pose.scale(0.98F, 0.98F, 0.98F);
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.501, 0);
        smith.draw(pose, buffers, light, stall.age(partial), stall.headYaw(), stall.headPitch(), stall.swing(partial));
        pose.popPose();
    }

    private static void wares(LeagueShopBlockEntity stall, PoseStack pose, MultiBufferSource buffers, int light) {
        List<ItemStack> wares = stall.wares();
        // Half of them on each side of the cloth in the middle.
        int side = Math.min(3, (wares.size() + 1) / 2);
        for (int i = 0; i < Math.min(6, wares.size()); i++) {
            boolean right = i >= side;
            double x = (right ? 0.62 : -1.3) + (i % side + 0.5) * 0.68 / side;
            pose.pushPose();
            pose.translate(x, 1.02, i % 2 == 0 ? -0.18 : 0.12);
            pose.mulPose(Axis.YP.rotationDegrees(180 + (i * 47) % 30 - 15));
            // Leaning back a little, as if on a stand.
            pose.mulPose(Axis.XP.rotationDegrees(-18));
            pose.translate(0, 0.13, 0);
            pose.scale(0.5F, 0.5F, 0.5F);
            Minecraft.getInstance()
                    .getItemRenderer()
                    .renderStatic(
                            wares.get(i),
                            ItemDisplayContext.FIXED,
                            light,
                            OverlayTexture.NO_OVERLAY,
                            pose,
                            buffers,
                            stall.getLevel(),
                            i);
            pose.popPose();
        }
    }

    @Override
    public AABB getRenderBoundingBox(LeagueShopBlockEntity stall) {
        return new AABB(stall.getBlockPos()).inflate(2, 0, 2).expandTowards(0, 2, 0);
    }
}
