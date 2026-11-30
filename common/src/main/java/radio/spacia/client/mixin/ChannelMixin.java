package radio.spacia.client.mixin;

import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.sounds.AudioStream;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import radio.spacia.client.audio.PcmAudioStream;

@Mixin(Channel.class)
abstract class ChannelMixin {
    @Shadow private int streamingBufferSize;

    @Inject(method = "attachBufferStream", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/audio/Channel;pumpBuffers(I)V"))
    private void spatialRadio$bufferDuration(AudioStream stream, CallbackInfo callback) {
        if (stream instanceof PcmAudioStream) streamingBufferSize = PcmAudioStream.BUFFER_BYTES;
    }
}
