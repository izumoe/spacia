package radio.spacia.codecprofile.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker.FramerateThrottleReason;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import radio.spacia.codecprofile.CodecProfileMod;

@Mixin(Minecraft.class)
abstract class ProfileFrameMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void recordFrame(boolean advanceGameTime, CallbackInfo callback) {
        var client = (Minecraft)(Object)this;
        CodecProfileMod.frame(client.level != null && client.player != null && !client.isPaused()
                && client.gui.screen() == null && client.gui.overlay() == null
                && client.getFramerateLimitTracker().getThrottleReason() == FramerateThrottleReason.NONE);
    }
}
