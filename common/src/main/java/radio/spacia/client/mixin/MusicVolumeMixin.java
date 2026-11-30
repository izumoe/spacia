package radio.spacia.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import radio.spacia.client.audio.SpatialAudio;

@Mixin(SoundEngine.class)
abstract class MusicVolumeMixin {
    @ModifyReturnValue(method = "calculateVolume(FLnet/minecraft/sounds/SoundSource;)F", at = @At("RETURN"))
    private float spatialRadio$musicVolume(float volume, float instanceVolume, SoundSource source) {
        return source == SoundSource.MUSIC ? volume * SpatialAudio.musicGain() : volume;
    }
}
