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

@Mixin(OpusCodec.Decoder.class)
abstract class ProfileDecoderMixin {
    @Unique private ConcentusCodec.Decoder spatialRadio$managed;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void createManaged(int channels, CallbackInfo callback) {
        if (CodecProfileMod.managed()) spatialRadio$managed = new ConcentusCodec.Decoder(channels);
    }

    @Inject(method = "decode", at = @At("HEAD"), cancellable = true)
    private void decodeManaged(byte[] packet, CallbackInfoReturnable<short[]> result) {
        CodecProfileMod.decoded(spatialRadio$managed != null);
        if (spatialRadio$managed != null) result.setReturnValue(spatialRadio$managed.decode(packet));
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void closeManaged(CallbackInfo callback) {
        if (spatialRadio$managed != null) { spatialRadio$managed.close(); spatialRadio$managed = null; }
    }
}
