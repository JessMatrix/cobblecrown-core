package cobblecrown.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;

/** The Smith. He belongs to his stall and is no entity, so nothing can push, hurt or lose him. */
final class SmithModel {
    static final String KEY = "smith";

    private final CreatureModel<LivingEntity> model;
    private final ModelPart hammer, other;

    SmithModel(EntityModelSet models) {
        ModelPart root = models.bakeLayer(CreatureModel.layer(KEY));
        model = new CreatureModel<>(root, KEY);
        hammer = model.getAnyDescendantWithName("arm_r").orElseThrow();
        other = model.getAnyDescendantWithName("arm_l").orElseThrow();
    }

    /** Draws him with his feet at y 1.5, upside down like every model of the game.
     *  @param blow from 0 to 1 while he swings his hammer, 0 when he holds it, and below 0 to let his arms hang */
    void draw(PoseStack pose, MultiBufferSource buffers, int light, float age, float yaw, float pitch, float blow) {
        model.attackTime = 0;
        model.setupAnim(null, 0, 0, age, yaw, pitch);
        if (blow >= 0) {
            // One hand on the counter, and the hammer up beside him.
            other.xRot -= 0.75F;
            hammer.xRot -= 0.6F + (float) Math.sin(blow * Math.PI) * 1.5F;
            hammer.yRot += 0.75F * (1 - (float) Math.sin(blow * Math.PI));
        }
        model.renderToBuffer(
                pose,
                buffers.getBuffer(RenderType.entityCutoutNoCull(CreatureRenderer.texture(KEY))),
                light,
                OverlayTexture.NO_OVERLAY);
        model.renderToBuffer(
                pose,
                buffers.getBuffer(RenderType.eyes(CreatureRenderer.glow(KEY))),
                0xF000F0,
                OverlayTexture.NO_OVERLAY);
    }
}
