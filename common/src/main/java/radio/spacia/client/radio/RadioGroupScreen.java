package radio.spacia.client.radio;

import java.util.UUID;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import radio.spacia.protocol.GroupDelete;
import radio.spacia.protocol.GroupSave;
import radio.spacia.protocol.RadioLink;

final class RadioGroupScreen extends Screen {
    final RadioScreen radio;
    private boolean editing;
    private UUID editId;
    private String name = "", error, pageLabel;
    private int left, top, panelWidth, panelHeight, rows, page, pages;
    private Button save;
    private EditBox nameBox;

    RadioGroupScreen(RadioScreen radio) {
        super(Component.translatable("spatial_radio.group")); this.radio = radio;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(300, width - 24); left = (width - panelWidth) / 2;
        rows = Math.clamp(radio.data.groups().size(), 2, Math.clamp((height - 140) / 22, 2, 6));
        panelHeight = editing ? 170 : 116 + rows * 22; top = (height - panelHeight) / 2;
        if (editing) { editor(); return; }
        pages = Math.max(1, (radio.data.groups().size() + rows - 1) / rows); page = Math.clamp(page, 0, pages - 1);
        pageLabel = (page + 1) + " / " + pages;
        for (int i = 0; i < rows && page * rows + i < radio.data.groups().size(); i++) {
            var group = radio.data.groups().get(page * rows + i);
            var choose = addRenderableWidget(Button.builder(Component.literal(group.name()), button ->
                    RadioScreen.send(new RadioLink(radio.data.pos(), radio.data.radio(), group.id())))
                    .bounds(left, top + 32 + i * 22, panelWidth, 20).build());
            choose.active = !group.id().equals(radio.data.group());
        }
        if (pages > 1) {
            var previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> { page--; rebuildWidgets(); })
                    .bounds(left, top + 36 + rows * 22, 24, 20).build());
            previous.active = page > 0;
            var next = addRenderableWidget(Button.builder(Component.literal(">"), button -> { page++; rebuildWidgets(); })
                    .bounds(left + panelWidth - 24, top + 36 + rows * 22, 24, 20).build());
            next.active = page + 1 < pages;
        }
        int third = (panelWidth - 10) / 3, bottom = top + 62 + rows * 22;
        addRenderableWidget(Button.builder(Component.translatable("spatial_radio.new_group"), button -> edit(null, ""))
                .bounds(left, bottom, third, 20).build());
        var current = radio.data.groups().stream().filter(group -> group.id().equals(radio.data.group())).findFirst().orElse(null);
        var edit = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.edit"), button -> edit(current.id(), current.name()))
                .bounds(left + third + 5, bottom, third, 20).build());
        edit.active = current != null;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(left + (third + 5) * 2, bottom, panelWidth - (third + 5) * 2, 20).build());
        var unlink = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.unlink"), button ->
                RadioScreen.send(new RadioLink(radio.data.pos(), radio.data.radio(), null)))
                .bounds(left, bottom + 26, panelWidth, 20).build());
        unlink.active = radio.data.group() != null;
    }

    private void edit(UUID id, String name) {
        var editor = new RadioGroupScreen(radio);
        editor.editing = true; editor.editId = id; editor.name = name; editor.page = page;
        minecraft.gui.setScreen(editor);
    }

    private void editor() {
        nameBox = addRenderableWidget(new EditBox(font, left, top + 48, panelWidth, 20, Component.translatable("spatial_radio.name")));
        var box = nameBox;
        box.setMaxLength(48); box.setValue(name);
        int half = (panelWidth - 6) / 2;
        save = addRenderableWidget(Button.builder(Component.translatable("spatial_radio.save"), button -> {
            button.active = false; error = null;
            RadioScreen.send(new GroupSave(radio.data.pos(), radio.data.radio(), editId, name));
        }).bounds(left, top + 136, half, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
                .bounds(left + half + 6, top + 136, panelWidth - half - 6, 20).build());
        if (editId != null) {
            addRenderableWidget(Button.builder(Component.translatable("spatial_radio.delete"), button -> minecraft.gui.setScreen(new ConfirmScreen(answer -> {
                minecraft.gui.setScreen(this);
                if (answer) RadioScreen.send(new GroupDelete(radio.data.pos(), radio.data.radio(), editId));
            }, Component.translatable("spatial_radio.delete_group"), Component.literal(name), Component.translatable("spatial_radio.delete"), CommonComponents.GUI_CANCEL)))
                    .bounds(left + panelWidth - 70, top + 10, 70, 20).build());
        }
        box.setResponder(value -> { name = value; save.active = !name.isBlank(); });
        save.active = !name.isBlank();
    }

    @Override protected void setInitialFocus() {
        if (editing) setInitialFocus(nameBox);
        else super.setInitialFocus();
    }

    void showError(Component message) {
        error = font.plainSubstrByWidth(message.getString(), panelWidth);
        if (editing) save.active = !name.isBlank();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(left - 8, top, left + panelWidth + 8, top + panelHeight, 0xe8202228);
        graphics.text(font, title, left, top + 14, 0xffffffff);
        if (editing) graphics.text(font, Component.translatable("spatial_radio.name"), left, top + 34, 0xffc3c6cc);
        else if (pages > 1) graphics.centeredText(font, pageLabel, width / 2, top + 42 + rows * 22, 0xffc3c6cc);
        if (error != null) graphics.text(font, error, left, top + (editing ? 92 : 22 + rows * 22), 0xffff9990);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { radio.tick(); }
    @Override public void onClose() {
        if (editing) {
            var groups = new RadioGroupScreen(radio); groups.page = page;
            minecraft.gui.setScreen(groups);
        }
        else minecraft.gui.setScreen(radio);
    }
}
