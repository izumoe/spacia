package radio.spacia.codecprofile.mixin;

import java.net.InetAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import radio.spacia.server.ingest.PublicAddressPolicy;

/** The isolated HTTP fixture binds to loopback; production address checks remain unchanged. */
@Mixin(PublicAddressPolicy.class)
abstract class ProfileLoopbackMixin {
    @Inject(method = "isPublic", at = @At("HEAD"), cancellable = true)
    private static void allowLocalFixture(InetAddress address, CallbackInfoReturnable<Boolean> result) {
        if (address != null && address.isLoopbackAddress()) result.setReturnValue(true);
    }
}
