package radio.spacia.neoforge.dedicatedtest.mixin;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import radio.spacia.neoforge.SpatialRadioNeoForge;
import radio.spacia.protocol.RadioPanel;

@Mixin(SpatialRadioNeoForge.class)
abstract class RadioPanelSendProbeMixin {
    @Inject(method = "send", at = @At("HEAD"))
    private static void recordPanelSend(ServerPlayer player, CustomPacketPayload payload, CallbackInfo callback) {
        if (payload instanceof RadioPanel panel) {
            LoggerFactory.getLogger("Spatial Radio tests").info("Radio panel send player={} hasChannel={} open={} pos={}",
                    player.getScoreboardName(), player.connection.hasChannel(payload.type()), panel.open(), panel.pos());
        }
    }
}
