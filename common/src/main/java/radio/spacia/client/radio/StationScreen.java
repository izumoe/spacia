package radio.spacia.client.radio;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import radio.spacia.protocol.RadioPanel;
import radio.spacia.protocol.StationDelete;
import radio.spacia.protocol.StationSave;

final class StationScreen extends Screen {
    final RadioScreen radio;
    private final RadioPanel.StationInfo station;
    private String name, url;
    private boolean isPublic;
    private Component error;
    private Button save;
    private EditBox nameBox;
    private int left, top, panelWidth;

    StationScreen(RadioScreen radio, RadioPanel.StationInfo station) {
        super(Component.translatable(station == null ? "spatial_radio.new_station" : "spatial_radio.edit_station"));
        this.radio = radio; this.station = station;
        name = station == null ? "" : station.name(); url = station == null ? "" : station.url();
        isPublic = station != null && station.isPublic();
    }

    @Override
    protected void init() {
        panelWidth = Math.min(300, width - 24); left = (width - panelWidth) / 2; top = (height - 208) / 2;
        nameBox = addRenderableWidget(new EditBox(font, left, top + 42, panelWidth, 20, Component.translatable("spatial_radio.name")));
        nameBox.setMaxLength(48); nameBox.setValue(name);
        var urlBox = addRenderableWidget(new EditBox(font, left, top + 86, panelWidth, 20, Component.translatable("spatial_radio.stream_url")));
        urlBox.setMaxLength(4096); urlBox.setValue(url);
        addRenderableWidget(Button.builder(visibility(), button -> {
            isPublic = !isPublic; button.setMessage(visibility());
        }).bounds(left, top + 116, panelWidth, 20).build());
        int half = (panelWidth - 6) / 2;
        save = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.save"), button -> {
            button.active = false; error = null;
            RadioScreen.send(new StationSave(radio.data.pos(), radio.data.radio(), station == null ? null : station.id(), name, url, isPublic));
        }).bounds(left, top + 174, half, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
                .bounds(left + half + 6, top + 174, panelWidth - half - 6, 20).build());
        if (station != null) {
            addRenderableWidget(Button.builder(Component.translatable("spatial_radio.delete"), button -> minecraft.gui.setScreen(new ConfirmScreen(answer -> {
                minecraft.gui.setScreen(this);
                if (answer) RadioScreen.send(new StationDelete(radio.data.pos(), radio.data.radio(), station.id()));
            }, Component.translatable("spatial_radio.delete_station"), Component.literal(station.name()),
                    Component.translatable("spatial_radio.delete"), CommonComponents.GUI_CANCEL)))
                    .bounds(left + panelWidth - 70, top + 10, 70, 20).build());
        }
        nameBox.setResponder(value -> { name = value; validate(); });
        urlBox.setResponder(value -> { url = value; validate(); });
        validate();
    }

    @Override protected void setInitialFocus() { setInitialFocus(nameBox); }

    private Component visibility() { return Component.translatable(isPublic ? "spatial_radio.public" : "spatial_radio.private"); }
    private void validate() { save.active = !name.isBlank() && !url.isBlank(); }
    void showError(Component message) { error = message; validate(); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(left - 8, top, left + panelWidth + 8, top + 208, 0xe8202228);
        graphics.text(font, title, left, top + 14, 0xffffffff);
        graphics.text(font, Component.translatable("spatial_radio.name"), left, top + 28, 0xffc3c6cc);
        graphics.text(font, Component.translatable("spatial_radio.stream_url"), left, top + 72, 0xffc3c6cc);
        if (error != null) graphics.text(font, font.plainSubstrByWidth(error.getString(), panelWidth), left, top + 148, 0xffff9990);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.gui.setScreen(radio); }
    @Override public void tick() { radio.tick(); }
}
