package radio.spacia.codecprofile.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import radio.spacia.codecprofile.CodecProfileMod;
import radio.spacia.codecprofile.FramePresentationEvent;

/** Measures the native swap call separately from rendering and the frame limiter. */
@Mixin(targets = "com.mojang.blaze3d.opengl.GlDevice")
abstract class ProfilePresentationMixin {
    @Unique private final FramePresentationEvent spatialRadio$presentation = new FramePresentationEvent();
    @Unique private boolean spatialRadio$recording;

    @Inject(method = "presentFrame()V", at = @At("HEAD"))
    private void beginPresentation(CallbackInfo callback) {
        spatialRadio$recording = CodecProfileMod.profileActive() && spatialRadio$presentation.isEnabled();
        if (spatialRadio$recording) spatialRadio$presentation.begin();
    }

    @Inject(method = "presentFrame()V", at = @At("RETURN"))
    private void endPresentation(CallbackInfo callback) {
        if (spatialRadio$recording) {
            spatialRadio$presentation.end();
            spatialRadio$presentation.commit();
            spatialRadio$recording = false;
        }
    }
}
