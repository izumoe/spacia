package radio.spacia.client.mixin;

import java.io.IOException;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.SoundOptionsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import radio.spacia.client.audio.ClientRadioSettings;

@Mixin(SoundOptionsScreen.class)
abstract class RadioSoundOptionsMixin extends OptionsSubScreen {
    RadioSoundOptionsMixin(Screen previous, Options options) { super(previous, options, Component.empty()); }

    @Inject(method = "addOptions", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/OptionsList;addSmall([Lnet/minecraft/client/OptionInstance;)V", ordinal = 0))
    private void spatialRadio$addVolume(CallbackInfo callback) {
        list.addBig(new OptionInstance<>("spatial_radio.radio_volume", OptionInstance.noTooltip(),
                (caption, value) -> Component.translatable("options.percent_value", caption, Math.round(value * 100)),
                OptionInstance.UnitDouble.INSTANCE, ClientRadioSettings.volume() / 100.0,
                value -> ClientRadioSettings.setVolume((int)Math.round(value * 100))));
    }

    @Override public void removed() {
        super.removed();
        try { ClientRadioSettings.save(); }
        catch (IOException failure) { org.slf4j.LoggerFactory.getLogger("Spatial Radio").warn("Could not save personal radio settings", failure); }
    }
}
