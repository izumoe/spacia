package radio.spacia.neoforge.dedicatedtest.mixin;

import java.util.function.Consumer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.config.PrepareSpawnTask;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fails before an off-thread spawn can corrupt the real world's chunk queues. */
@Mixin(PrepareSpawnTask.class)
abstract class PrepareSpawnThreadCheckMixin {
    @Shadow @Final private MinecraftServer server;

    @Inject(method = "start", at = @At("HEAD"))
    private void checkSpawnThread(Consumer<Packet<?>> sender, CallbackInfo callback) {
        if (!server.packetProcessor().isSameThread()) {
            throw new IllegalStateException("Spawn preparation ran outside the server thread: " + Thread.currentThread().getName());
        }
        LoggerFactory.getLogger("Spatial Radio tests").info("Verified spawn preparation on server thread");
    }
}
