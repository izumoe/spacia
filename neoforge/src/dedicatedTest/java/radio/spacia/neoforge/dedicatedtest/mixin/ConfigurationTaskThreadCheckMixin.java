package radio.spacia.neoforge.dedicatedtest.mixin;

import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class ConfigurationTaskThreadCheckMixin {
    @Inject(method = "finishCurrentTask", at = @At("HEAD"))
    private void checkConfigurationThread(ConfigurationTask.Type type, CallbackInfo callback) {
        var listener = (ServerConfigurationPacketListenerImpl)(Object)this;
        if (!listener.getPacketProcessor().isSameThread()) {
            throw new IllegalStateException("Configuration completed outside the server thread: " + type);
        }
    }
}
