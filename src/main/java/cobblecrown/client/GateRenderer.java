package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Content;
import cobblecrown.dungeon.Gate;
import cobblecrown.dungeon.GateCoreBlock;
import cobblecrown.dungeon.GateCoreBlockEntity;
import cobblecrown.dungeon.RuneBlock;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/** Draws the gate's doors while they are open or moving. */
@EventBusSubscriber(modid = CobbleCrown.ID, value = Dist.CLIENT)
public final class GateRenderer implements BlockEntityRenderer<GateCoreBlockEntity> {
    private static final RenderType DOOR =
            RenderType.entityCutoutNoCull(CobbleCrown.id("textures/block/gate_door.png"));
    /** Half of the doorway, the doors' height, and half of their thickness. */
    private static final float WIDE = Gate.WIDTH / 2F, TALL = Gate.HEIGHT, THICK = 0.25F;

    /** The stone of the runes, and their glow, in the colours of the dungeon. */
    @SubscribeEvent
    public static void colours(RegisterColorHandlersEvent.Block event) {
        event.register(
                (state, level, pos, index) -> {
                    var hue = state.getValue(RuneBlock.HUE);
                    return 0xFF000000 | (index == 1 ? hue.glow : hue.stone);
                },
                cobblecrown.Content.RUNE.get());
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Content.GATE_ENTITY.get(), context -> new GateRenderer());
    }

    @Override
    public void render(
            GateCoreBlockEntity core,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        if (core.getLevel() == null) return;
        float opened = core.opened(partial);
        if (opened >= 0) doors(core, opened, pose, buffers);
    }

    private static void doors(GateCoreBlockEntity core, float opened, PoseStack pose, MultiBufferSource buffers) {
        Direction facing = core.getBlockState().getValue(GateCoreBlock.FACING);
        BlockPos middle = Gate.at(core.getBlockPos(), facing, 0, 3, Gate.DOOR);
        int light = LevelRenderer.getLightColor(core.getLevel(), middle);
        VertexConsumer buffer = buffers.getBuffer(DOOR);
        pose.pushPose();
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
        pose.translate(0, 0, Gate.DOOR);
        for (int side : new int[] {1, -1}) {
            pose.pushPose();
            pose.translate(side * WIDE, 0, 0);
            pose.mulPose(Axis.YP.rotationDegrees(side * -88 * opened));
            leaf(buffer, pose.last(), side, light);
            pose.popPose();
        }
        pose.popPose();
    }

    /** One door, from its hinge at 0 to the middle. From the front, side 1 is the left door. */
    private static void leaf(VertexConsumer buffer, PoseStack.Pose pose, int side, int light) {
        float end = -side * WIDE, hinge = side > 0 ? 0 : 1;
        for (int face : new int[] {-1, 1}) {
            float z = face * THICK;
            vertex(buffer, pose, 0, 0, z, hinge, 1, 0, face, light);
            vertex(buffer, pose, end, 0, z, 0.5F, 1, 0, face, light);
            vertex(buffer, pose, end, TALL, z, 0.5F, 0, 0, face, light);
            vertex(buffer, pose, 0, TALL, z, hinge, 0, 0, face, light);
        }
        // The edge where the doors meet: a strip of the iron rim.
        float u = 0.5F - side * 3 / 144F, v = 0.5F - side * 1 / 144F;
        vertex(buffer, pose, end, 0, -THICK, u, 1, -side, 0, light);
        vertex(buffer, pose, end, 0, THICK, v, 1, -side, 0, light);
        vertex(buffer, pose, end, TALL, THICK, v, 0, -side, 0, light);
        vertex(buffer, pose, end, TALL, -THICK, u, 0, -side, 0, light);
    }

    private static void vertex(
            VertexConsumer buffer,
            PoseStack.Pose pose,
            float x,
            float y,
            float z,
            float u,
            float v,
            float normalX,
            float normalZ,
            int light) {
        buffer.addVertex(pose, x, y, z)
                .setColor(-1)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, normalX, 0, normalZ);
    }

    @Override
    public boolean shouldRenderOffScreen(GateCoreBlockEntity core) {
        return true;
    }

    @Override
    public AABB getRenderBoundingBox(GateCoreBlockEntity core) {
        return new AABB(core.getBlockPos()).inflate(15, 2, 15).expandTowards(0, Gate.TOP, 0);
    }

    @Override
    public int getViewDistance() {
        return 256;
    }
}
