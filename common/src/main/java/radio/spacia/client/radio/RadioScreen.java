package radio.spacia.client.radio;

import java.io.IOException;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import radio.spacia.protocol.RadioConfigure;
import radio.spacia.protocol.RadioChannelConfigure;
import radio.spacia.protocol.RadioTiltConfigure;
import radio.spacia.protocol.RadioRedstoneConfigure;
import radio.spacia.protocol.RadioError;
import radio.spacia.protocol.RadioPanel;
import radio.spacia.protocol.PlaybackStatus;
import radio.spacia.radio.SpeakerChannel;
import radio.spacia.radio.WallSpeakerBlock;
import radio.spacia.integration.client.RadioStreamClient;
import radio.spacia.client.audio.ClientRadioSettings;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class RadioScreen extends Screen {
    private static Consumer<CustomPacketPayload> sender;
    final RadioPanel data;
    private boolean publicTab;
    private int page;
    private int volume;
    private boolean enabled;
    private boolean shownPower;
    private Button powerButton;
    private UUID station;
    private String error;
    private String selectedName, pageLabel;
    private PlaybackStatus playbackStatus;
    private String statusText, displayedName;
    private int statusWidth;
    private List<RadioPanel.StationInfo> visible;
    private int left, top, panelWidth, rows, pages;

    public static void initialize(Consumer<CustomPacketPayload> send) { sender = send; }

    public static void accept(RadioPanel data) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || !minecraft.level.isLoaded(data.pos())) return;
        Screen current = minecraft.gui.screen();
        boolean matching = current instanceof RadioScreen radio && radio.data.radio().equals(data.radio())
                || current instanceof StationScreen editor && editor.radio.data.radio().equals(data.radio())
                || current instanceof RadioGroupScreen groups && groups.radio.data.radio().equals(data.radio());
        if (!data.open() && !matching) return;
        var screen = new RadioScreen(data);
        if (current instanceof RadioScreen previous && previous.data.radio().equals(data.radio())) {
            screen.publicTab = previous.publicTab; screen.page = previous.page;
        }
        minecraft.gui.setScreen(screen);
    }

    public static void error(RadioError packet) {
        Screen screen = Minecraft.getInstance().gui.screen();
        Component message = Component.translatable("spatial_radio.error." + packet.key());
        if (screen instanceof RadioScreen radio && radio.data.radio().equals(packet.radio())) {
            radio.error = radio.font.plainSubstrByWidth(message.getString(), radio.panelWidth);
        }
        else if (screen instanceof StationScreen editor && editor.radio.data.radio().equals(packet.radio())) editor.showError(message);
        else if (screen instanceof RadioGroupScreen groups && groups.radio.data.radio().equals(packet.radio())) groups.showError(message);
    }

    private RadioScreen(RadioPanel data) {
        super(Minecraft.getInstance().level.getBlockState(data.pos()).getBlock().getName());
        this.data = data; volume = data.volume(); enabled = data.enabled(); station = data.station();
        publicTab = data.stations().stream().noneMatch(RadioPanel.StationInfo::mine);
    }

    static void send(CustomPacketPayload packet) { sender.accept(packet); }

    @Override
    protected void init() {
        panelWidth = Math.min(300, width - 24);
        visible = new ArrayList<>();
        selectedName = Component.translatable("spatial_radio.no_station").getString();
        int mineCount = 0, publicCount = 0;
        for (var row : data.stations()) {
            if (row.mine()) mineCount++;
            if (row.isPublic()) publicCount++;
            if (publicTab ? row.isPublic() : row.mine()) visible.add(row);
            if (row.id().equals(station)) selectedName = row.name();
        }
        visible.sort(Comparator.comparing(row -> !ClientRadioSettings.isFavourite(row.id())));
        selectedName = font.plainSubstrByWidth(selectedName, panelWidth);
        playbackStatus = null;
        rows = Math.clamp(Math.max(mineCount, publicCount), 2, Math.clamp((height - 182) / 22, 2, 6));
        left = (width - panelWidth) / 2; top = (height - (176 + rows * 22)) / 2;
        shownPower = data.redstone() ? minecraft.level.getBlockState(data.pos()).getValueOrElse(BlockStateProperties.LIT, false) : enabled;
        powerButton = addRenderableWidget(Button.builder(Component.translatable(shownPower ? "spatial_radio.on" : "spatial_radio.off"), button -> {
            enabled = !enabled;
            button.setMessage(Component.translatable(enabled ? "spatial_radio.on" : "spatial_radio.off"));
            apply();
        }).bounds(left, top + 28, 48, 20).build());
        powerButton.active = data.editable() && station != null && !data.redstone();
        var redstone = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.redstone",
                Component.translatable(data.redstone() ? "spatial_radio.on" : "spatial_radio.off")), button -> {
            error = null; button.active = false;
            send(new RadioRedstoneConfigure(data.pos(), data.radio(), !data.redstone()));
        }).bounds(left + 54, top + 28, 96, 20).build());
        redstone.active = data.editable();
        var slider = addRenderableWidget(new VolumeSlider(left + 156, top + 28, panelWidth - 156));
        slider.active = data.editable();
        var groupName = data.groups().stream().filter(group -> group.id().equals(data.group())).findFirst();
        boolean wall = minecraft.level.getBlockState(data.pos()).hasProperty(WallSpeakerBlock.TILT);
        var groupButton = addRenderableWidget(Button.builder(groupName.<Component>map(group -> Component.literal(group.name()))
                .orElse(Component.translatable("spatial_radio.link_speakers")), button -> minecraft.gui.setScreen(new RadioGroupScreen(this)))
                .bounds(left, top + 71, panelWidth - (wall ? 142 : 82), 20).build());
        groupButton.active = data.editable();
        var channelButton = addRenderableWidget(Button.builder(Component.translatable(switch (data.channel()) {
            case MONO -> "spatial_radio.channel_mono";
            case LEFT -> "spatial_radio.channel_left";
            case RIGHT -> "spatial_radio.channel_right";
        }), button -> {
            error = null;
            button.active = false;
            send(new RadioChannelConfigure(data.pos(), data.radio(), switch (data.channel()) {
                case MONO -> SpeakerChannel.LEFT;
                case LEFT -> SpeakerChannel.RIGHT;
                case RIGHT -> SpeakerChannel.MONO;
            }));
        }).bounds(left + panelWidth - (wall ? 136 : 76), top + 71, wall ? 60 : 76, 20).build());
        channelButton.active = data.editable();
        if (wall) {
            var down = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.aim_down"), button -> {
                error = null; button.active = false;
                send(new RadioTiltConfigure(data.pos(), data.radio(), data.tilt() - 1));
            }).bounds(left + panelWidth - 70, top + 71, 32, 20).build());
            down.active = data.editable() && data.tilt() > -2;
            var up = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.aim_up"), button -> {
                error = null; button.active = false;
                send(new RadioTiltConfigure(data.pos(), data.radio(), data.tilt() + 1));
            }).bounds(left + panelWidth - 32, top + 71, 32, 20).build());
            up.active = data.editable() && data.tilt() < 2;
        }
        int half = (panelWidth - 6) / 2;
        var mine = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.my_stations"), button -> {
            publicTab = false; page = 0; rebuildWidgets();
        }).bounds(left, top + 97, half, 20).build());
        mine.active = publicTab;
        var shared = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.public"), button -> {
            publicTab = true; page = 0; rebuildWidgets();
        }).bounds(left + half + 6, top + 97, panelWidth - half - 6, 20).build());
        shared.active = !publicTab;
        pages = Math.max(1, (visible.size() + rows - 1) / rows);
        page = Math.clamp(page, 0, pages - 1);
        pageLabel = (page + 1) + " / " + pages;
        for (int i = 0; i < rows && page * rows + i < visible.size(); i++) {
            var row = visible.get(page * rows + i);
            var choose = addRenderableWidget(Button.builder(Component.literal(row.name()), button -> {
                station = row.id(); apply();
            }).bounds(left, top + 122 + i * 22, panelWidth - 24, 20).build());
            choose.active = data.editable() && !row.id().equals(station);
            boolean favourite = ClientRadioSettings.isFavourite(row.id());
            var action = Component.translatable(favourite ? "spatial_radio.unfavourite" : "spatial_radio.favourite", row.name());
            addRenderableWidget(Button.builder(Component.literal(favourite ? "★" : "☆"), button -> {
                ClientRadioSettings.setFavourite(row.id(), !favourite);
                try { ClientRadioSettings.save(); }
                catch (IOException failure) { org.slf4j.LoggerFactory.getLogger("Spatial Radio").warn("Could not save personal radio settings", failure); }
                rebuildWidgets();
            }).bounds(left + panelWidth - 20, top + 122 + i * 22, 20, 20)
                    .tooltip(Tooltip.create(action)).createNarration(ignored -> action.copy()).build());
        }
        if (pages > 1) {
            var previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> { page--; rebuildWidgets(); })
                    .bounds(left, top + 126 + rows * 22, 24, 20).build());
            previous.active = page > 0;
            var next = addRenderableWidget(Button.builder(Component.literal(">"), button -> { page++; rebuildWidgets(); })
                    .bounds(left + panelWidth - 24, top + 126 + rows * 22, 24, 20).build());
            next.active = page + 1 < pages;
        }
        int third = (panelWidth - 10) / 3, bottom = top + 150 + rows * 22;
        var create = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.new_station"), button ->
                minecraft.gui.setScreen(new StationScreen(this, null))).bounds(left, bottom, third, 20).build());
        create.active = data.editable();
        var selected = data.stations().stream().filter(row -> row.id().equals(station)).findFirst().orElse(null);
        var edit = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.edit"), button ->
                minecraft.gui.setScreen(new StationScreen(this, selected))).bounds(left + third + 5, bottom, third, 20).build());
        edit.active = data.editable() && selected != null && selected.mine();
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(left + (third + 5) * 2, bottom, panelWidth - (third + 5) * 2, 20).build());
        updateStatus();
    }

    private void apply() {
        error = null;
        send(new RadioConfigure(data.pos(), data.radio(), station, enabled, volume));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(left - 8, top, left + panelWidth + 8, top + 176 + rows * 22, 0xe8202228);
        graphics.centeredText(font, title, width / 2, top + 10, 0xffffffff);
        if (error == null) {
            graphics.text(font, displayedName, left, top + 55, 0xffc3c6cc);
            graphics.text(font, statusText, left + panelWidth - statusWidth, top + 55, 0xffc3c6cc);
        } else graphics.centeredText(font, error, width / 2, top + 55, 0xffff9990);
        if (visible.isEmpty()) graphics.centeredText(font, Component.translatable("spatial_radio.no_stations"), width / 2, top + 131, 0xffa9adb5);
        if (pages > 1) graphics.centeredText(font, pageLabel, width / 2, top + 132 + rows * 22, 0xffc3c6cc);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void tick() {
        if (minecraft.player == null || minecraft.level == null || !minecraft.level.isLoaded(data.pos())
                || !(minecraft.level.getBlockEntity(data.pos()) instanceof radio.spacia.radio.RadioBlockEntity)
                || minecraft.player.position().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(data.pos())) > 64) { onClose(); return; }
        updateStatus();
    }

    private void updateStatus() {
        boolean powered = minecraft.level != null && minecraft.level.getBlockState(data.pos()).getValueOrElse(BlockStateProperties.LIT, false);
        if (data.redstone() && shownPower != powered) {
            shownPower = powered;
            powerButton.setMessage(Component.translatable(powered ? "spatial_radio.on" : "spatial_radio.off"));
        }
        var status = powered && station != null && volume == 0 ? PlaybackStatus.MUTED : RadioStreamClient.status(data.radio(), station, powered);
        if (status == playbackStatus) return;
        playbackStatus = status;
        statusText = Component.translatable("spatial_radio.status." + status.name().toLowerCase(Locale.ROOT)).getString();
        statusWidth = font.width(statusText);
        displayedName = font.plainSubstrByWidth(selectedName, Math.max(0, panelWidth - statusWidth - 12));
    }

    private final class VolumeSlider extends AbstractSliderButton {
        VolumeSlider(int x, int y, int width) {
            super(x, y, width, 20, CommonComponents.EMPTY, volume / 100.0);
            updateMessage();
        }
        @Override protected void updateMessage() { setMessage(Component.translatable("spatial_radio.volume", volume)); }
        @Override protected void applyValue() { volume = (int)Math.round(value * 100); }
        @Override public void onRelease(MouseButtonEvent event) { super.onRelease(event); apply(); }
        @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
            int previous = volume;
            boolean handled = super.keyPressed(event);
            if (previous != volume) apply();
            return handled;
        }
    }
}
