package radio.spacia.gametest.mixin;

import java.net.InetAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import radio.spacia.server.ingest.PublicAddressPolicy;

/** Only the client game-test mod permits its local HTTP fixture. */
@Mixin(PublicAddressPolicy.class)
abstract class LocalRadioFixtureMixin {
    @Inject(method = "isPublic", at = @At("HEAD"), cancellable = true)
    private static void allowFixture(InetAddress address, CallbackInfoReturnable<Boolean> result) {
        if (address != null && address.isLoopbackAddress()) result.setReturnValue(true);
    }
}
