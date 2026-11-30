package radio.spacia.dedicatedtest;

import java.nio.ByteBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import radio.spacia.client.audio.PcmAudioStream;
import radio.spacia.client.radio.DedicatedClientProbe;

/** Observe the actual PCM returned to Minecraft's native sound channel. */
@Mixin(PcmAudioStream.class)
abstract class PcmReadProbeMixin {
    @Inject(method = "read", at = @At("RETURN"))
    private void recordRead(int expectedSize, CallbackInfoReturnable<ByteBuffer> result) {
        DedicatedClientProbe.recordPcm(result.getReturnValue());
    }
}
