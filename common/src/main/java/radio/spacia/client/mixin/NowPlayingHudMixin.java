package radio.spacia.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import radio.spacia.integration.client.RadioStreamClient;

@Mixin(Hud.class)
abstract class NowPlayingHudMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private int toolHighlightTimer;
    @Shadow private ItemStack lastToolHighlight;
    @Shadow private boolean isHidden;
    @Unique private String spatialRadio$title = "";
    @Unique private int spatialRadio$availableWidth = -1;
    @Unique private Component spatialRadio$text = Component.empty();
    @Unique private int spatialRadio$textWidth;
    @Unique private Font spatialRadio$font;

    @Inject(method = "tick()V", at = @At("RETURN"))
    private void spatialRadio$tickNowPlaying(CallbackInfo callback) {
        RadioStreamClient.tickNowPlaying(isHidden || toolHighlightTimer > 0 && !lastToolHighlight.isEmpty());
    }

    @Inject(method = "extractSelectedItemName", at = @At("RETURN"))
    private void spatialRadio$extractNowPlaying(GuiGraphicsExtractor graphics, CallbackInfo callback) {
        if (toolHighlightTimer > 0 && !lastToolHighlight.isEmpty()) return;
        var playing = RadioStreamClient.nowPlaying();
        String title = playing.title();
        if (title.isEmpty()) return;
        Font font = minecraft.font;
        int availableWidth = Math.max(0, graphics.guiWidth() - 20);
        if (availableWidth == 0) return;
        if (!title.equals(spatialRadio$title) || availableWidth != spatialRadio$availableWidth || font != spatialRadio$font) {
            spatialRadio$title = title;
            spatialRadio$availableWidth = availableWidth;
            spatialRadio$font = font;
            String clipped = title;
            if (font.width(title) > availableWidth) {
                int ellipsisWidth = font.width("…");
                clipped = availableWidth < ellipsisWidth ? font.plainSubstrByWidth(title, availableWidth)
                        : font.plainSubstrByWidth(title, availableWidth - ellipsisWidth) + "…";
            }
            spatialRadio$text = Component.literal(clipped);
            spatialRadio$textWidth = font.width(spatialRadio$text);
        }
        int x = (graphics.guiWidth() - spatialRadio$textWidth) / 2;
        int y = graphics.guiHeight() - 59;
        if (!minecraft.gameMode.canHurtPlayer()) y += 14;
        graphics.textWithBackdrop(font, spatialRadio$text, x, y, spatialRadio$textWidth, ARGB.white(playing.alpha()));
    }
}
