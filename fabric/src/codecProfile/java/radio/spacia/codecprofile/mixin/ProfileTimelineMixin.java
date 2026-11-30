package radio.spacia.codecprofile.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import radio.spacia.client.audio.PcmTimeline;
import radio.spacia.codecprofile.CodecProfileMod;

@Mixin(PcmTimeline.class)
abstract class ProfileTimelineMixin {
    @Inject(method = "clear", at = @At("HEAD"))
    private void countClear(CallbackInfo callback) { CodecProfileMod.clearedTimeline(); }
}
