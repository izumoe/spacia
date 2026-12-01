package radio.spacia.neoforge.dedicatedtest.mixin;

import java.nio.ByteBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import radio.spacia.client.audio.PcmAudioStream;
import radio.spacia.neoforge.dedicatedtest.client.NeoForgeClientProbe;

@Mixin(PcmAudioStream.class)
abstract class NeoForgePcmReadProbeMixin {
    @Inject(method = "read", at = @At("RETURN"))
    private void recordRead(int expectedSize, CallbackInfoReturnable<ByteBuffer> result) {
        NeoForgeClientProbe.recordPcm(result.getReturnValue());
    }
}
