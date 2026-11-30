package radio.spacia.codecprofile.mixin;

import com.mojang.renderpearl.backend.opengl.GlSurface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import radio.spacia.codecprofile.CodecProfileMod;
import radio.spacia.codecprofile.FramePresentationEvent;

/** Measures the native swap call separately from rendering and the frame limiter. */
@Mixin(GlSurface.class)
abstract class ProfilePresentationMixin {
    @Unique private final FramePresentationEvent spatialRadio$presentation = new FramePresentationEvent();
    @Unique private boolean spatialRadio$recording;

    @Inject(method = "present()V", at = @At("HEAD"))
    private void beginPresentation(CallbackInfo callback) {
        spatialRadio$recording = CodecProfileMod.profileActive() && spatialRadio$presentation.isEnabled();
        if (spatialRadio$recording) spatialRadio$presentation.begin();
    }

    @Inject(method = "present()V", at = @At("RETURN"))
    private void endPresentation(CallbackInfo callback) {
        if (spatialRadio$recording) {
            spatialRadio$presentation.end();
            spatialRadio$presentation.commit();
            spatialRadio$recording = false;
        }
    }
}
