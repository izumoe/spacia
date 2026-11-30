package radio.spacia.neoforge.mixin;

import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.neoforged.neoforge.network.payload.CommonRegisterPayload;
import net.neoforged.neoforge.network.payload.CommonVersionPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class ConfigurationPayloadThreadMixin {
    @Inject(method = "handleCustomPayload", at = @At("HEAD"))
    private void ensureConfigurationThread(ServerboundCustomPayloadPacket packet, CallbackInfo callback) {
        var listener = (ServerCommonPacketListenerImpl)(Object)this;
        // These handshakes can advance configuration directly into world spawning.
        if (listener.protocol() == ConnectionProtocol.CONFIGURATION
                && (packet.payload() instanceof CommonVersionPayload || packet.payload() instanceof CommonRegisterPayload)) {
            PacketUtils.ensureRunningOnSameThread(packet, listener, listener.getPacketProcessor());
        }
    }
}
