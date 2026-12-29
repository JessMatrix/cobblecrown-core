package cobblecrown.client;

import cobblecrown.CobbleCrown;
import cobblecrown.Config;
import cobblecrown.Content;
import cobblecrown.altar.Altar;
import cobblecrown.altar.AltarCoreBlockEntity;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Drawn around an altar core: the offerings, the crystal, ghost blocks where parts are missing, and red boxes around blocks that are in the way. */
@EventBusSubscriber(modid = CobbleCrown.ID, value = Dist.CLIENT)
public final class AltarPreview implements BlockEntityRenderer<AltarCoreBlockEntity> {
    private static final int MAX_BOXES = 400;
    /** Switched on the build screen. */
    static boolean shown = true;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Content.ALTAR_ENTITY.get(), context -> new AltarPreview());
    }

    @Override
    public void render(
            AltarCoreBlockEntity core,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        if (core.getLevel() == null) return;
        offerings(core, partial, pose, buffers);
        if (!core.crystal().isEmpty()) crystal(core, partial, pose, buffers);
        if (!shown) return;
        core.refresh();
        if (core.missing().isEmpty()) return;
        BlockPos floor = core.getBlockPos().below(core.kind().coreUp);
        Map<BlockPos, BlockState> ghosts = new HashMap<>();
        for (Altar.Part p : core.missing()) {
            BlockPos pos = floor.offset(p.x(), p.y(), p.z());
            if (core.getLevel().getBlockState(pos).isAir())
                ghosts.put(pos, Content.altarBlock(p.block()).defaultBlockState());
        }
        float alpha = 0.42f + 0.1f * (float) Math.sin((core.getLevel().getGameTime() % 40 + partial) * Math.PI / 20);
        VertexConsumer buffer = buffers.getBuffer(Sheets.translucentCullBlockSheet());
        var models = Minecraft.getInstance().getBlockRenderer();
        RandomSource random = RandomSource.create();
        ghosts.forEach((pos, state) -> {
            pose.pushPose();
            move(pose, core, pos);
            var model = models.getBlockModel(state);
            for (Direction side : Direction.values()) {
                // Faces between two ghosts, or against a solid block, would only be clutter.
                BlockPos next = pos.relative(side);
                BlockState neighbour = ghosts.getOrDefault(next, core.getLevel().getBlockState(next));
                if (neighbour.isFaceSturdy(core.getLevel(), next, side.getOpposite())) continue;
                random.setSeed(42);
                draw(buffer, pose, model.getQuads(state, side, random, ModelData.EMPTY, null), alpha);
            }
            random.setSeed(42);
            draw(buffer, pose, model.getQuads(state, null, random, ModelData.EMPTY, null), alpha);
            pose.popPose();
        });
        if (core.blocked().isEmpty()) return;
        // Finish the ghosts first, so the boxes end up on top of them.
        if (buffers instanceof MultiBufferSource.BufferSource source)
            source.endBatch(Sheets.translucentCullBlockSheet());
        VertexConsumer lines = buffers.getBuffer(Boxes.TYPE);
        AABB box = new AABB(0, 0, 0, 1, 1, 1).inflate(0.01);
        core.blocked().stream().limit(MAX_BOXES).forEach(pos -> {
            pose.pushPose();
            move(pose, core, pos);
            LevelRenderer.renderLineBox(pose, lines, box, 1, 0.15f, 0.15f, 1);
            pose.popPose();
        });
        if (buffers instanceof MultiBufferSource.BufferSource source) source.endBatch(Boxes.TYPE);
    }

    private static void offerings(AltarCoreBlockEntity core, float partial, PoseStack pose, MultiBufferSource buffers) {
        String[] items = core.offerings();
        Altar.Kind kind = core.kind();
        for (int slot = 0; slot < Math.min(items.length, kind.pedestalCount()); slot++) {
            if (items[slot].isEmpty()
                    || !core.getLevel()
                            .getBlockState(core.getBlockPos().offset(kind.pedestalSpot(slot)))
                            .is(Content.ALTAR_PEDESTAL.get())) continue;
            var at = kind.itemSpot(slot);
            pose.pushPose();
            pose.translate(at.x, at.y, at.z);
            pose.mulPose(Axis.YP.rotationDegrees((core.getLevel().getGameTime() % 180 + partial) * 2));
            pose.scale(0.6f, 0.6f, 0.6f);
            Minecraft.getInstance()
                    .getItemRenderer()
                    .renderStatic(
                            Config.stack(items[slot], 1),
                            ItemDisplayContext.NONE,
                            LightTexture.FULL_BRIGHT,
                            OverlayTexture.NO_OVERLAY,
                            pose,
                            buffers,
                            core.getLevel(),
                            slot);
            pose.popPose();
        }
    }

    private static void crystal(AltarCoreBlockEntity core, float partial, PoseStack pose, MultiBufferSource buffers) {
        Altar.Kind kind = core.kind();
        double middle = Altar.CRYSTAL_MIDDLE * kind.crystalSize;
        float grown = core.crystalGrown(partial);
        for (Altar.Piece p : Altar.crystal(kind, core.crystal())) {
            float width = Math.max(0.01f, (float) p.width() * grown),
                    height = Math.max(0.01f, (float) p.height() * grown);
            pose.pushPose();
            pose.translate(0.5, kind.crystalUp + middle + (p.y() - middle) * grown, 0.5);
            pose.scale(width, height, width);
            pose.translate(-0.5, -0.5, -0.5);
            Minecraft.getInstance()
                    .getBlockRenderer()
                    .renderSingleBlock(
                            Content.altarBlock(p.block()).defaultBlockState(),
                            pose,
                            buffers,
                            LightTexture.FULL_BRIGHT,
                            OverlayTexture.NO_OVERLAY,
                            ModelData.EMPTY,
                            null);
            pose.popPose();
        }
    }

    /** Lines that show through everything. */
    private static final class Boxes extends RenderStateShard {
        static final RenderType TYPE = RenderType.create(
                "cobblecrown_altar_boxes",
                DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES,
                1536,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(RENDERTYPE_LINES_SHADER)
                        .setLineState(new LineStateShard(OptionalDouble.of(4)))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(NO_DEPTH_TEST)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false));

        private Boxes() {
            super("", () -> {}, () -> {});
        }
    }

    private static void move(PoseStack pose, AltarCoreBlockEntity core, BlockPos pos) {
        pose.translate(
                pos.getX() - core.getBlockPos().getX(),
                pos.getY() - core.getBlockPos().getY(),
                pos.getZ() - core.getBlockPos().getZ());
    }

    private static void draw(VertexConsumer buffer, PoseStack pose, List<BakedQuad> quads, float alpha) {
        for (BakedQuad quad : quads)
            buffer.putBulkData(
                    pose.last(), quad, 1, 1, 1, alpha, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, true);
    }

    @Override
    public boolean shouldRenderOffScreen(AltarCoreBlockEntity core) {
        return true;
    }

    @Override
    public AABB getRenderBoundingBox(AltarCoreBlockEntity core) {
        return new AABB(core.getBlockPos()).inflate(15, core.kind().height, 15).expandTowards(0, 22, 0);
    }

    /** The crystal can be seen from far away. */
    @Override
    public int getViewDistance() {
        return 256;
    }
}
