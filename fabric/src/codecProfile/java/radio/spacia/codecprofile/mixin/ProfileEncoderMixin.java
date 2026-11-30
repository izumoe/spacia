package radio.spacia.codecprofile.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import radio.spacia.codecs.ConcentusCodec;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.codecprofile.CodecProfileMod;

/** Native handles still initialize once; only steady-state codec calls are redirected. */
@Mixin(OpusCodec.Encoder.class)
abstract class ProfileEncoderMixin {
    @Unique private ConcentusCodec.Encoder spatialRadio$managed;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void createManaged(int channels, int bitrate, CallbackInfo callback) {
        if (CodecProfileMod.managed()) spatialRadio$managed = new ConcentusCodec.Encoder(channels, bitrate);
    }

    @Inject(method = "encode", at = @At("HEAD"), cancellable = true)
    private void encodeManaged(short[] samples, CallbackInfoReturnable<byte[]> result) {
        CodecProfileMod.encoded(spatialRadio$managed != null);
        if (spatialRadio$managed != null) result.setReturnValue(spatialRadio$managed.encode(samples));
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void closeManaged(CallbackInfo callback) {
        if (spatialRadio$managed != null) { spatialRadio$managed.close(); spatialRadio$managed = null; }
    }
}
