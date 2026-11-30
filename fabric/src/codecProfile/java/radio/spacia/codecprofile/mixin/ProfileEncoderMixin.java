package radio.spacia.codecprofile.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import radio.spacia.codecs.NativeOpusCodec;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.codecprofile.CodecProfileMod;

/** The production encoder initializes normally; the native reference redirects steady-state calls. */
@Mixin(OpusCodec.Encoder.class)
abstract class ProfileEncoderMixin {
    @Unique private NativeOpusCodec.Encoder spatialRadio$native;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void createNative(int channels, int bitrate, CallbackInfo callback) {
        if (!CodecProfileMod.managed()) spatialRadio$native = new NativeOpusCodec.Encoder(channels, bitrate);
    }

    @Inject(method = "encode", at = @At("HEAD"), cancellable = true)
    private void encodeNative(short[] samples, CallbackInfoReturnable<byte[]> result) {
        CodecProfileMod.encoded(spatialRadio$native == null);
        if (spatialRadio$native != null) result.setReturnValue(spatialRadio$native.encode(samples));
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void closeNative(CallbackInfo callback) {
        if (spatialRadio$native != null) { spatialRadio$native.close(); spatialRadio$native = null; }
    }
}
