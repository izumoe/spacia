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

@Mixin(OpusCodec.Decoder.class)
abstract class ProfileDecoderMixin {
    @Unique private NativeOpusCodec.Decoder spatialRadio$native;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void createNative(int channels, CallbackInfo callback) {
        if (!CodecProfileMod.managed()) spatialRadio$native = new NativeOpusCodec.Decoder(channels);
    }

    @Inject(method = "decode", at = @At("HEAD"), cancellable = true)
    private void decodeNative(byte[] packet, CallbackInfoReturnable<short[]> result) {
        CodecProfileMod.decoded(spatialRadio$native == null);
        if (spatialRadio$native != null) result.setReturnValue(spatialRadio$native.decode(packet));
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void closeNative(CallbackInfo callback) {
        if (spatialRadio$native != null) { spatialRadio$native.close(); spatialRadio$native = null; }
    }
}
