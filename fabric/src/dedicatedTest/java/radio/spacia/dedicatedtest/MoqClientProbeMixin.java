package radio.spacia.dedicatedtest;

import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.function.Consumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import radio.spacia.client.radio.DedicatedClientProbe;
import radio.spacia.transport.MoqAudioClient;
import radio.spacia.media.OpusFrame;

@Mixin(MoqAudioClient.class)
abstract class MoqClientProbeMixin {
    @Inject(method = "connect", at = @At("RETURN"))
    private static void recordConnection(InetSocketAddress endpoint, byte[] fingerprint, byte[] token,
                                         UUID station, Consumer<OpusFrame> receiver, CallbackInfoReturnable<MoqAudioClient> result) {
        DedicatedClientProbe.recordConnection(result.getReturnValue(), endpoint.getPort());
    }
}
