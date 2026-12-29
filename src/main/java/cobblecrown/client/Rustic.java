package cobblecrown.client;

import cobblecrown.CobbleCrown;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/** The parchment look shared by the altar and Contract Board screens. */
final class Rustic {
    static final int INK = 0xFF2E1B0C,
            HEAD = 0xFF6A2206,
            DIM = 0xFF513619,
            GREEN = 0xFF17500F,
            RED = 0xFF96100C,
            LINE = 0xFF6B4A28,
            CREAM = 0xFFF0DDB0;
    static final ResourceLocation SCROLL = CobbleCrown.id("textures/gui/ancient_scroll.png"),
            BOARD = CobbleCrown.id("textures/gui/contract_board.png");
    private static final int ROLLER = 14, OPENING = 450;

    private Rustic() {}

    static void draw(GuiGraphics g, ResourceLocation texture, int x, int y, int u, int v, int width, int height) {
        RenderSystem.enableBlend();
        g.blit(texture, x, y, u, v, width, height, 512, 512);
        RenderSystem.disableBlend();
    }

    /** Ink has no shadow. */
    static void text(GuiGraphics g, String text, int x, int y, int color) {
        g.drawString(Minecraft.getInstance().font, text, x, y, color, false);
    }

    static void centered(GuiGraphics g, String text, int x, int y, int color) {
        text(g, text, x - Minecraft.getInstance().font.width(text) / 2, y, color);
    }

    /** Shrinks text that is too wide, because a cut off number would be wrong. */
    static void fitted(GuiGraphics g, String text, int x, int y, int width, int color) {
        float scale = Math.min(
                1, (float) width / Math.max(1, Minecraft.getInstance().font.width(text)));
        g.pose().pushPose();
        g.pose().translate(x, y + (1 - scale) * 4, 0);
        g.pose().scale(scale, scale, 1);
        text(g, text, 0, 0, color);
        g.pose().popPose();
    }

    static void slot(GuiGraphics g, ItemStack stack, int x, int y, int border) {
        g.fill(x, y, x + 20, y + 20, 0x50351E0C);
        g.renderOutline(x, y, 20, 20, border);
        g.renderItem(stack, x + 2, y + 2);
    }

    /** A scroll that unrolls from its middle. Draw what is written on it between begin and end. */
    static final class Scroll {
        private final long opened = Util.getMillis();
        private int half;

        void begin(GuiGraphics g, int left, int top, int width, int height) {
            float left01 = 1 - Mth.clamp((Util.getMillis() - opened) / (float) OPENING, 0, 1);
            half = Math.max(1, Math.round(height / 2F * (1 - left01 * left01 * left01)));
            int middle = top + height / 2;
            g.enableScissor(left, middle - half, left + width, middle + half);
            draw(g, SCROLL, left, top, 0, 0, width, height);
        }

        void end(GuiGraphics g, int left, int top, int height) {
            g.disableScissor();
            int middle = top + height / 2;
            g.pose().pushPose();
            // Above the items, which are drawn towards the viewer.
            g.pose().translate(0, 0, 250);
            draw(g, SCROLL, left - 8, middle - half - 11, 0, 220, 320, ROLLER);
            draw(g, SCROLL, left - 8, middle + half - 3, 0, 400, 320, ROLLER);
            g.pose().popPose();
        }
    }

    /** A button cut from a plank. The rotten ones are for the altar scrolls. */
    static final class Plank extends Button {
        private final boolean rotten;

        Plank(int x, int y, int width, int height, boolean rotten, Component text, OnPress press) {
            super(x, y, width, height, text, press, DEFAULT_NARRATION);
            this.rotten = rotten;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            int v = (!active ? 280 : isHoveredOrFocused() ? 260 : 240) + (rotten ? 80 : 0),
                    w = getWidth(),
                    h = getHeight(),
                    x = getX(),
                    y = getY();
            // The four corners of the plank, so any size keeps its edges.
            draw(g, SCROLL, x, y, 0, v, w / 2, h / 2);
            draw(g, SCROLL, x + w / 2, y, 200 - (w - w / 2), v, w - w / 2, h / 2);
            draw(g, SCROLL, x, y + h / 2, 0, v + 20 - (h - h / 2), w / 2, h - h / 2);
            draw(g, SCROLL, x + w / 2, y + h / 2, 200 - (w - w / 2), v + 20 - (h - h / 2), w - w / 2, h - h / 2);
            Font font = Minecraft.getInstance().font;
            g.drawCenteredString(font, getMessage(), x + w / 2, y + (h - 8) / 2, active ? CREAM : 0xFF9A8262);
        }
    }
}
