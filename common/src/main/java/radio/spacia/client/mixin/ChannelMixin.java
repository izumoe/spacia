package radio.spacia.client.mixin;

import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import radio.spacia.client.audio.PcmAudioStream;
import radio.spacia.client.audio.SoundPhysicsBridge;

@Mixin(Channel.class)
abstract class ChannelMixin {
    @Shadow private int streamingBufferSize;
    @Shadow @Final private int source;
    @Shadow private AudioStream stream;
    @Unique private int spatialRadio$physicsTicks;

    @Inject(method = "setSelfPosition", at = @At("RETURN"))
    private void spatialRadio$updateAcoustics(Vec3 position, CallbackInfo callback) {
        if (stream instanceof PcmAudioStream && --spatialRadio$physicsTicks <= 0) {
            spatialRadio$physicsTicks = 5;
            SoundPhysicsBridge.update(source, position);
        }
    }

    @Inject(method = "attachBufferStream", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/audio/Channel;pumpBuffers(I)V"))
    private void spatialRadio$bufferDuration(AudioStream stream, CallbackInfo callback) {
        if (stream instanceof PcmAudioStream) streamingBufferSize = PcmAudioStream.BUFFER_BYTES;
    }
}
