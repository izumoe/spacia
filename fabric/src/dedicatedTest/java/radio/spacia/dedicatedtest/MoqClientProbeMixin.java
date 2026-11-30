package radio.spacia.dedicatedtest;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import radio.spacia.client.radio.DedicatedClientProbe;
import radio.spacia.transport.MoqAudioClient;

@Mixin(MoqAudioClient.class)
abstract class MoqClientProbeMixin {
    @Inject(method = "connect", at = @At("RETURN"))
    private static void recordConnection(CallbackInfoReturnable<MoqAudioClient> result) {
        DedicatedClientProbe.recordConnection(result.getReturnValue());
    }
}
