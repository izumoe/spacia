package radio.spacia.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.audio.Library;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import radio.spacia.client.audio.PcmSound;

@Mixin(SoundEngine.class)
abstract class SoundEngineMixin {
    @ModifyArg(method = "play", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/sounds/ChannelAccess;createHandle(Lcom/mojang/blaze3d/audio/Library$Pool;)Ljava/util/concurrent/CompletableFuture;"), index = 0)
    private Library.Pool spatialRadio$sourcePool(Library.Pool pool, @Local(argsOnly = true) SoundInstance instance) {
        // Pool selection budgets handles; the radio still attaches and consumes streaming PCM.
        return instance instanceof PcmSound ? Library.Pool.STATIC : pool;
    }
}
