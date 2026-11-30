package radio.spacia.client.audio;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class AudioCommands {
    public static <S> LiteralArgumentBuilder<S> root() {
        return LiteralArgumentBuilder.<S>literal("radiotone")
            .then(LiteralArgumentBuilder.<S>literal("start").executes(context -> {
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft.player == null) return 0;
                SpatialAudio.startTestTone(minecraft.player.position());
                minecraft.player.sendSystemMessage(Component.literal("Test tone anchored here. Use /radiotone stop to stop it."));
                return 1;
            }))
            .then(LiteralArgumentBuilder.<S>literal("stop").executes(context -> {
                SpatialAudio.stopTestTone();
                return 1;
            }));
    }

    private AudioCommands() {}
}
