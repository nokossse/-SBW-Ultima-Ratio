package com.nokosse.ultimaratio.client.screen;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.tools.RenderDistanceHelper;
import com.google.gson.JsonElement;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.nokosse.ultimaratio.entity.Loadout;
import com.nokosse.ultimaratio.entity.RafaleEntity;
import com.nokosse.ultimaratio.network.LoadoutMessage;
import com.nokosse.ultimaratio.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * The jet in 3D: drag to turn it, right-drag to move it, scroll to zoom; hover a pylon to light it up, click it to choose what
 * it carries (both sides at once). The vehicle's menu stays open on the server meanwhile.
 */
public class LoadoutScreen extends Screen {
    private static final int MENU_WIDTH = 120;
    private static final int MENU_ROW = 18;
    private static final float START_YAW = 35F;
    private static final float START_PITCH = 30F;
    private static final int MENU_HEADER = 14;
    /** Lines shown at once; the rest scrolls. */
    private static final int MENU_VISIBLE = 4;
    private static final int BAR_WIDTH = 8;
    private static final int THUMB_HEIGHT = 15;
    /** Side of a pylon's square in the bar at the bottom. */
    private static final int CELL = 24;
    private final Screen inventory;
    private final VehicleEntity vehicle;
    private final List<Loadout.Station> stations;
    /** Client-only copy that is drawn: level, gear down, and every station showing its store whatever the ammo. */
    private RafaleEntity preview;
    private float yaw = START_YAW;
    private float pitch = START_PITCH;
    private float zoom = 1F;
    private double panX;
    private double panY;
    private double dragged;
    private int selected = -1;
    private int menuX;
    private int menuY;
    private int menuHeight;
    private int scroll;
    private boolean draggingBar;
    /** The copy's landing gear only: the real jet keeps its own. */
    private boolean gearUp;
    /** The press was on a button: its release must not also pick the pylon under it. */
    private boolean onWidget;
    /** A press happened on this screen: the release of the click that opened it must not pick a pylon. */
    private boolean pressed;
    private String shownOverride;
    /** Stores picked but not applied yet, null when the screen follows the jet. Lost on leaving the screen. */
    private String[] pending;
    private Button apply;
    private Button clear;
    /** Shift held: the store tooltips name the item to put in the inventory instead. */
    private boolean shift;

    public LoadoutScreen(Screen inventory, VehicleEntity vehicle) {
        super(Component.translatable("gui.ultimaratio.loadout"));
        this.inventory = inventory;
        this.vehicle = vehicle;
        this.stations = Loadout.stations(vehicle);
    }

    @Override
    protected void init() {
        if (this.preview == null && this.vehicle.getType().create(this.vehicle.level()) instanceof RafaleEntity jet) {
            jet.loadoutPreview = true;
            this.preview = jet;
        }
        this.addRenderableWidget(Button.builder(Component.translatable("gui.ultimaratio.loadout.back"),
                button -> this.minecraft.setScreen(this.inventory)).bounds(8, 6, 60, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.ultimaratio.loadout.reset"), button -> {
            this.yaw = START_YAW;
            this.pitch = START_PITCH;
            this.zoom = 1F;
            this.panX = 0;
            this.panY = 0;
        }).bounds(this.width - 88, 6, 80, 20).build());
        this.addRenderableWidget(Button.builder(gearLabel(), button -> {
            this.gearUp = !this.gearUp;
            if (this.preview != null) {
                this.preview.previewGear(this.gearUp);
            }
            button.setMessage(gearLabel());
        }).bounds(this.width - 88, 30, 80, 20).build());
        // bottom-left presets, staged like any other choice; a narrow window puts them above the bar
        for (int i = 0; i < Loadout.PRESETS.size(); i++) {
            int preset = i;
            this.addRenderableWidget(Button.builder(Component.translatable("gui.ultimaratio.loadout.preset." + Loadout.PRESETS.get(i)), button -> {
                this.stage(Loadout.preset(this.stations, preset));
                this.select(-1);
            }).bounds(8, this.presetY() + i * 22, 80, 20).build());
        }
        // left of the bar: empties every station; once emptied, brings back what the jet carries
        this.clear = this.addRenderableWidget(Button.builder(Component.translatable("gui.ultimaratio.loadout.clear"), button -> {
            if (this.restores()) {
                this.stage(Loadout.current(this.vehicle));
                this.pending = null;
            } else {
                this.stage(new String[this.stations.size()]);
            }
            this.select(-1);
        }).bounds(this.barX() - 66, this.barY() + 2, 60, 20).build());
        // right of the bar: sends the stations that changed, one message each
        this.apply = this.addRenderableWidget(Button.builder(Component.translatable("gui.ultimaratio.loadout.apply"), button -> {
            String[] current = Loadout.current(this.vehicle);
            for (int i = 0; i < current.length; i++) {
                if (!Objects.equals(current[i], this.pending[i])) {
                    ModNetwork.CHANNEL.sendToServer(new LoadoutMessage(i, this.pending[i] == null ? "" : this.pending[i]));
                }
            }
            this.pending = null;
            this.select(-1);
        }).bounds(this.barX() + this.cells() * (CELL + 2) + 4, this.barY() + 2, 60, 20).build());
        if (this.selected >= 0) {
            List<String> choices = this.choices(this.selected);
            // at the click, pushed back inside the screen
            this.menuHeight = MENU_HEADER + visibleRows() * MENU_ROW + 2;
            this.menuX = Mth.clamp(this.menuX, 4, this.width - MENU_WIDTH - 4);
            // would cover the load line or the bar: open upwards instead
            int bottom = this.barY() - 16;
            if (this.menuY + this.menuHeight > bottom) {
                this.menuY = Math.min(this.menuY, bottom) - this.menuHeight;
            }
            this.menuY = Math.max(this.menuY, 4);
            this.scroll = Mth.clamp(this.scroll, 0, maxScroll());
            for (int i = 0; i < visibleRows(); i++) {
                this.addStore(this.menuY + MENU_HEADER + i * MENU_ROW, choices.get(this.scroll + i));
            }
        }
    }

    /** "Empty" (null), then the stores the station accepts. */
    private List<String> choices(int station) {
        List<String> choices = new ArrayList<>();
        choices.add(null);
        choices.addAll(this.stations.get(station).stores());
        return choices;
    }

    /** What the selected station accepts, plus "empty". */
    private int choiceCount() {
        return this.selected < 0 ? 1 : this.stations.get(this.selected).stores().size() + 1;
    }

    private int visibleRows() {
        return Math.min(MENU_VISIBLE, choiceCount());
    }

    private int maxScroll() {
        return choiceCount() - visibleRows();
    }

    private boolean inMenu(double mouseX, double mouseY) {
        return this.selected >= 0 && mouseX >= this.menuX && mouseX < this.menuX + MENU_WIDTH
                && mouseY >= this.menuY && mouseY < this.menuY + this.menuHeight;
    }

    private void scrollTo(int line) {
        line = Mth.clamp(line, 0, maxScroll());
        if (line != this.scroll) {
            this.scroll = line;
            this.rebuildWidgets();
        }
    }

    /** The scroller follows the mouse, its middle under the cursor. */
    private void dragBar(double mouseY) {
        double travel = visibleRows() * MENU_ROW - THUMB_HEIGHT;
        double at = (mouseY - this.menuY - MENU_HEADER - THUMB_HEIGHT / 2.0) / travel;
        this.scrollTo((int) Math.round(at * maxScroll()));
    }

    private void scrollBar(GuiGraphics graphics) {
        int x = this.menuX + MENU_WIDTH - 2 - BAR_WIDTH;
        int y = this.menuY + MENU_HEADER;
        int height = visibleRows() * MENU_ROW;
        graphics.fill(x, y, x + BAR_WIDTH, y + height, 0xFF000000);
        int thumb = y + (maxScroll() == 0 ? 0 : (height - THUMB_HEIGHT) * this.scroll / maxScroll());
        graphics.fill(x, thumb, x + BAR_WIDTH, thumb + THUMB_HEIGHT, 0xFF808080);
        graphics.fill(x, thumb, x + BAR_WIDTH - 1, thumb + THUMB_HEIGHT - 1, 0xFFC0C0C0);
    }

    private Component gearLabel() {
        return Component.translatable(this.gearUp ? "gui.ultimaratio.loadout.gear_down" : "gui.ultimaratio.loadout.gear_up");
    }

    private void addStore(int y, String store) {
        Button button = Button.builder(storeName(store), b -> {
            String[] choice = this.chosen().clone();
            choice[this.selected] = store;
            this.stage(choice);
            this.select(-1);
        }).bounds(this.menuX + 2, y, MENU_WIDTH - 6 - BAR_WIDTH, MENU_ROW).build();
        if (store != null) {
            // what this choice adds on this station, both sides of a pair counted
            String[] only = new String[this.stations.size()];
            only[this.selected] = store;
            button.setTooltip(Tooltip.create(this.shift ? needed(this.selected, store) : help(store).append(Component.literal("\n").append(Component.translatable(
                    "gui.ultimaratio.loadout.adds", percent(Loadout.load(this.stations, only)))).withStyle(ChatFormatting.AQUA))));
        }
        this.addRenderableWidget(button);
    }

    /** The preview was emptied while the jet still carries something: CLEAR turns into RESTORE. */
    private boolean restores() {
        return this.pending != null && empty(this.pending) && !empty(Loadout.current(this.vehicle));
    }

    private static boolean empty(String[] choice) {
        return Arrays.stream(choice).allMatch(Objects::isNull);
    }

    private String[] chosen() {
        return this.pending != null ? this.pending : Loadout.current(this.vehicle);
    }

    /** Shows a choice on the drawn copy only, until APPLY. */
    private void stage(String[] choice) {
        this.pending = choice;
        if (this.preview != null) {
            this.preview.setOverride(Loadout.override(this.vehicle, choice));
        }
    }

    /** The inventory item that loads this station with the store, and how many (both sides of a pair). */
    private Component needed(int station, String store) {
        return Component.translatable("gui.ultimaratio.loadout.needed").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("\n" + Loadout.rounds(store) * this.stations.get(station).sides() + " x ")
                        .append(ammo(store).getHoverName()).withStyle(ChatFormatting.YELLOW));
    }

    /** The store's type in white, then "+" lines in green, "~" (average) in orange and "-" lines in red. */
    private static MutableComponent help(String store) {
        MutableComponent help = Component.empty();
        String[] lines = I18n.get("gui.ultimaratio.loadout.help." + store.toLowerCase(Locale.ROOT)).split("\n");
        help.append(Component.literal(lines[0]).withStyle(ChatFormatting.WHITE));
        for (int i = 1; i < lines.length; i++) {
            ChatFormatting color = switch (lines[i].charAt(0)) {
                case '+' -> ChatFormatting.GREEN;
                case '~' -> ChatFormatting.GOLD;
                default -> ChatFormatting.RED;
            };
            String sign = lines[i].charAt(0) == '+' ? "+ " : "- ";
            help.append(Component.literal("\n" + sign + lines[i].substring(1)).withStyle(color));
        }
        return help;
    }

    /** 0.09 -> "9", 0.045 -> "4.5". */
    private static String percent(double load) {
        return java.math.BigDecimal.valueOf(Math.round(load * 1000), 1).stripTrailingZeros().toPlainString();
    }

    /** Top of the preset buttons: bottom-left, or above the bar when the window is too narrow for both. */
    private int presetY() {
        int bottom = this.barX() - 66 >= 92 ? this.height - 8 : this.barY() - 16;
        return bottom - Loadout.PRESETS.size() * 22 + 2;
    }

    private int barX() {
        return (this.width - this.cells() * (CELL + 2)) / 2;
    }

    /** War Thunder style, one square per pylon, mirrored: 1 2 3 4 5 4 3 2 1. */
    private int cells() {
        return this.stations.stream().mapToInt(Loadout.Station::sides).sum();
    }

    private int stationOf(int cell) {
        return Math.min(cell, this.cells() - 1 - cell);
    }

    private int barY() {
        return this.height - CELL - 14;
    }

    /** The square of the bottom bar under the mouse, or -1. */
    private int cellAt(double mouseX, double mouseY) {
        double x = mouseX - this.barX();
        if (x < 0 || mouseY < this.barY() || mouseY >= this.barY() + CELL) {
            return -1;
        }
        int cell = (int) (x / (CELL + 2));
        return cell < this.cells() && x - cell * (CELL + 2) < CELL ? cell : -1;
    }

    /** What hangs on each pylon, shown as its missile item. */
    private void bar(GuiGraphics graphics, String[] carried, int hovered) {
        for (int cell = 0; cell < this.cells(); cell++) {
            int i = this.stationOf(cell);
            int x = this.barX() + cell * (CELL + 2);
            int y = this.barY();
            int border = i == this.selected ? 0xFFFF8C00 : i == hovered ? 0xFF00B3FF : 0xFF555555;
            graphics.fill(x, y, x + CELL, y + CELL, border);
            graphics.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, 0xE0101010);
            ItemStack icon = ammo(carried[i]);
            if (!icon.isEmpty()) {
                icon.setCount(Loadout.rounds(carried[i]));
                graphics.renderItem(icon, x + 4, y + 4);
                graphics.renderItemDecorations(this.font, icon, x + 4, y + 4);
            }
            graphics.drawCenteredString(this.font, String.valueOf(i + 1), x + CELL / 2, y + CELL + 3, border == 0xFF555555 ? 0xC0C0C0 : border);
        }
    }

    /** The missile item the store is loaded with. */
    private static ItemStack ammo(String store) {
        if (store == null) {
            return ItemStack.EMPTY;
        }
        if (Loadout.stores().get(store).has("Pod")) {
            return new ItemStack(com.nokosse.ultimaratio.init.ModBlocks.EW_JAMMING_POD.get());
        }
        JsonElement type = Loadout.stores().get(store).getAsJsonObject("Weapon").get("AmmoType");
        if (type.isJsonArray()) {
            type = type.getAsJsonArray().get(0).getAsJsonObject().get("Ammo");
        }
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(type.getAsString())));
    }

    private void select(int station) {
        this.selected = station;
        this.scroll = 0;
        this.rebuildWidgets();
    }

    private Component slotName(int station) {
        return Component.translatable("gui.ultimaratio.loadout.slot", station + 1);
    }

    private static Component storeName(String store) {
        if (store == null) {
            return Component.translatable("gui.ultimaratio.loadout.empty");
        }
        // AGM-65 has a %1$s for its guidance mode: left blank here
        var name = Component.translatable(Loadout.stores().get(store).getAsJsonObject("Weapon").get("Name").getAsString(), "");
        return Loadout.rounds(store) > 1 ? name.append(" x" + Loadout.rounds(store)) : name;
    }

    @Override
    public void tick() {
        // taking off (or losing the jet) closes the whole inventory
        if (!this.vehicle.isAlive() || !Loadout.parked(this.vehicle)) {
            this.onClose();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        if (this.preview == null) {
            return;
        }
        if (this.shift != hasShiftDown()) {
            this.shift = hasShiftDown();
            this.rebuildWidgets();
        }
        if (this.pending == null && !this.vehicle.getOverride().equals(this.shownOverride)) {
            this.shownOverride = this.vehicle.getOverride();
            if (!this.shownOverride.isEmpty()) {
                this.preview.setOverride(this.shownOverride);
            }
        }

        PoseStack view = new PoseStack();
        view.translate(this.width / 2.0 + this.panX, this.height / 2.0 + this.panY, 300);
        float scale = Math.min(this.width, this.height) / 14F * this.zoom;
        view.scale(scale, scale, -scale);
        view.mulPose(Axis.XP.rotationDegrees(180F + this.pitch));
        view.mulPose(Axis.YP.rotationDegrees(this.yaw));
        view.translate(0, -1.6, 0);

        int hovered = this.pickAt(mouseX, mouseY);
        this.preview.highlight = hovered;
        this.preview.selected = this.selected;

        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.mulPoseMatrix(view.last().pose());
        RenderDistanceHelper.markGuiRenderTimestamp();
        Lighting.setupForEntityInInventory();
        var dispatcher = this.minecraft.getEntityRenderDispatcher();
        dispatcher.setRenderShadow(false);
        dispatcher.render(this.preview, 0, 0, 0, 0F, 1F, pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT);
        graphics.flush();
        dispatcher.setRenderShadow(true);
        pose.popPose();
        Lighting.setupFor3DItems();

        // forget the model's depth, so that widgets, texts and tooltips all draw in front of it
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        if (this.selected >= 0) {
            graphics.fill(this.menuX, this.menuY, this.menuX + MENU_WIDTH, this.menuY + this.menuHeight, 0xE0101010);
            graphics.drawCenteredString(this.font, this.slotName(this.selected), this.menuX + MENU_WIDTH / 2, this.menuY + 3, 0xFF8C00);
            this.scrollBar(graphics);
        }
        this.apply.active = this.pending != null && !Arrays.equals(this.pending, Loadout.current(this.vehicle));
        this.clear.setMessage(Component.translatable(this.restores() ? "gui.ultimaratio.loadout.restore" : "gui.ultimaratio.loadout.clear"));
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 12, 0xFFFFFF);
        // the controls, under the back button
        String[] controls = I18n.get("gui.ultimaratio.loadout.controls").split("\n");
        for (int i = 0; i < controls.length; i++) {
            graphics.drawString(this.font, controls[i], 8, 34 + i * 11, 0x909090);
        }
        graphics.drawString(this.font, Component.translatable("gui.ultimaratio.loadout.presets"), 8, this.presetY() - 11, 0x909090);
        String[] carried = this.chosen();
        this.bar(graphics, carried, hovered);
        double load = Loadout.load(this.stations, carried);
        graphics.drawCenteredString(this.font, Component.translatable("gui.ultimaratio.loadout.load",
                percent(load), String.format(Locale.ROOT, "%.2f", 1 + load)), this.width / 2, this.barY() - 12,
                load * 100 < 33.5 ? 0x55FF55 : load * 100 < 66.5 ? 0xFFFF55 : 0xFF5555);
        int cell = this.cellAt(mouseX, mouseY);
        if (cell >= 0 && !this.inMenu(mouseX, mouseY)) {
            int station = this.stationOf(cell);
            Component name = this.slotName(station).copy().append(" : ").append(storeName(carried[station]));
            if (this.shift && carried[station] != null) {
                // the needed text is two lines: split at its line break
                List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
                lines.add(name.getVisualOrderText());
                lines.addAll(this.font.split(needed(station, carried[station]), 220));
                graphics.renderTooltip(this.font, lines, mouseX, mouseY);
            } else {
                graphics.renderTooltip(this.font, name, mouseX, mouseY);
            }
        }
    }

    /** What the mouse points at: a square of the bar, else a pylon of the model; nothing through the menu. */
    private int pickAt(double mouseX, double mouseY) {
        if (this.inMenu(mouseX, mouseY)) {
            return -1;
        }
        int cell = this.cellAt(mouseX, mouseY);
        return cell >= 0 ? this.stationOf(cell) : this.stationAt(mouseX, mouseY);
    }

    /** The pylon pair whose drawn axis is nearest to the mouse, or -1 when none is close. */
    private int stationAt(double mouseX, double mouseY) {
        float[][][] pylons = this.preview == null ? null : this.preview.pylonsOnScreen;
        if (pylons == null) {
            return -1;
        }
        int best = -1;
        double bestDistance = 16 * Math.max(1F, this.zoom);
        for (int i = 0; i < pylons.length; i++) {
            for (float[] axis : pylons[i]) {
                if (axis == null) {
                    continue;
                }
                double dx = axis[2] - axis[0], dy = axis[3] - axis[1];
                double t = Mth.clamp(((mouseX - axis[0]) * dx + (mouseY - axis[1]) * dy) / Math.max(1e-6, dx * dx + dy * dy), 0, 1);
                double distance = Math.hypot(mouseX - axis[0] - t * dx, mouseY - axis[1] - t * dy);
                if (distance < bestDistance) {
                    best = i;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        this.dragged = 0;
        this.pressed = true;
        if (button == 1 && this.selected >= 0) {
            this.select(-1);
            this.onWidget = true;
            return true;
        }
        int barX = this.menuX + MENU_WIDTH - 2 - BAR_WIDTH;
        this.draggingBar = button == 0 && this.inMenu(mouseX, mouseY) && mouseX >= barX && mouseY >= this.menuY + MENU_HEADER;
        if (this.draggingBar) {
            this.onWidget = true;
            this.dragBar(mouseY);
            return true;
        }
        this.onWidget = super.mouseClicked(mouseX, mouseY, button);
        return this.onWidget;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingBar) {
            this.dragBar(mouseY);
            return true;
        }
        this.dragged += Math.abs(dragX) + Math.abs(dragY);
        if (button == 1) {
            this.panX += dragX;
            this.panY += dragY;
        } else {
            this.yaw += (float) dragX * 0.6F;
            this.pitch = Mth.clamp(this.pitch + (float) dragY * 0.6F, -89F, 89F);
        }
        return true;
    }

    /**
     * A click that did not turn the jet, on a pylon or its square in the bar: opens its menu, or closes it if it is the one
     * open. A click anywhere else outside the menu, or on the menu's title, closes it.
     */
    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.draggingBar = false;
        boolean title = this.inMenu(mouseX, mouseY) && mouseY < this.menuY + MENU_HEADER;
        if (button == 0 && this.pressed && !this.onWidget && this.dragged < 3 && (title || !this.inMenu(mouseX, mouseY))) {
            int station = this.pickAt(mouseX, mouseY);
            if (station == this.selected) {
                station = -1;
            }
            if (station >= 0) {
                this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.6F));
                int cell = this.cellAt(mouseX, mouseY);
                boolean fromBar = cell >= 0;
                this.selected = station; // visibleRows() counts this station's stores
                this.menuX = fromBar ? this.barX() + cell * (CELL + 2) + (CELL - MENU_WIDTH) / 2 : (int) mouseX + 6;
                // from the bar, init opens it above
                this.menuY = fromBar ? this.barY() : (int) mouseY;
            }
            this.select(station);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (this.inMenu(mouseX, mouseY)) {
            this.scrollTo(this.scroll - (int) Math.signum(delta));
            return true;
        }
        // over a square of the bar: the wheel goes through the stores of that pylon
        int cell = this.cellAt(mouseX, mouseY);
        if (cell >= 0) {
            int station = this.stationOf(cell);
            List<String> choices = this.choices(station);
            String[] choice = this.chosen().clone();
            choice[station] = choices.get(Math.floorMod(choices.indexOf(choice[station]) - (int) Math.signum(delta), choices.size()));
            this.stage(choice);
            return true;
        }
        this.zoom = Mth.clamp(this.zoom * (float) Math.pow(1.15, delta), 0.4F, 5F);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (this.minecraft.options.keyInventory.matches(key, scanCode)) {
            this.onClose();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        this.minecraft.player.closeContainer();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
