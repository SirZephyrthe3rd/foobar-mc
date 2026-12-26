package de.foobarmc;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * Full-screen drag-and-drop overlay to place the HUD widget anywhere with pixel precision.
 * Supports mouse dragging, magnetic center snap lines, arrow-key nudging, and Shift for ±10 px.
 */
public final class FoobarHudMoveScreen extends Screen {
	private static final int SNAP_THRESHOLD_PX = 5;

	private final Screen parent;
	private final FoobarConfig targetConfig;
	private final boolean saveOnDone;
	private final FoobarConfig backup;

	private boolean dragging = false;
	private double grabOffsetX = 0;
	private double grabOffsetY = 0;
	private boolean snappedCenterX = false;
	private boolean snappedCenterY = false;

	public FoobarHudMoveScreen(Screen parent, FoobarConfig targetConfig, boolean saveOnDone) {
		super(FoobarText.comp("foobarmc.move.title"));
		this.parent = parent;
		this.targetConfig = targetConfig;
		this.saveOnDone = saveOnDone;
		this.backup = targetConfig.copy();
	}

	@Override
	protected void init() {
		clearWidgets();
		int cx = this.width / 2;
		int y = this.height - 30;
		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.common.reset"), b -> resetPosition())
				.bounds(cx - 130, y, 80, 20).build());
		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.common.done"), b -> finishAndSave())
				.bounds(cx - 42, y, 84, 20).build());
		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.common.cancel"), b -> onClose())
				.bounds(cx + 50, y, 80, 20).build());
	}

	private void resetPosition() {
		targetConfig.hudPosition = "top-left";
		targetConfig.hudOffsetX = 8;
		targetConfig.hudOffsetY = 8;
		targetConfig.hudCustomX = 0.02;
		targetConfig.hudCustomY = 0.03;
		snappedCenterX = false;
		snappedCenterY = false;
	}

	private void finishAndSave() {
		if (saveOnDone) {
			targetConfig.save();
			FoobarMcClient.onConfigUpdated();
		}
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public void onClose() {
		targetConfig.copyFrom(backup);
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == 0) {
			FoobarHudRenderer.WidgetBounds b = currentBounds();
			if (b.contains(event.x(), event.y())) {
				dragging = true;
				grabOffsetX = event.x() - b.x();
				grabOffsetY = event.y() - b.y();
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (dragging && event.button() == 0) {
			FoobarHudRenderer.WidgetBounds b = currentBounds();
			double targetX = event.x() - grabOffsetX;
			double targetY = event.y() - grabOffsetY;

			// Magnetic center snap
			double widgetCenterX = targetX + b.scaledW() / 2.0;
			double widgetCenterY = targetY + b.scaledH() / 2.0;
			double screenCenterX = this.width / 2.0;
			double screenCenterY = this.height / 2.0;
			snappedCenterX = Math.abs(widgetCenterX - screenCenterX) <= SNAP_THRESHOLD_PX;
			snappedCenterY = Math.abs(widgetCenterY - screenCenterY) <= SNAP_THRESHOLD_PX;
			if (snappedCenterX) {
				targetX = screenCenterX - b.scaledW() / 2.0;
			}
			if (snappedCenterY) {
				targetY = screenCenterY - b.scaledH() / 2.0;
			}

			FoobarHudRenderer.applyDraggedPosition(targetConfig, b, targetX, targetY, this.width, this.height);
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (dragging && event.button() == 0) {
			dragging = false;
			snappedCenterX = false;
			snappedCenterY = false;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int step = (event.modifiers() & InputConstants.MOD_SHIFT) != 0 ? 10 : 1;
		int key = event.key();
		if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT
				|| key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
			FoobarHudRenderer.WidgetBounds b = currentBounds();
			double dx = key == InputConstants.KEY_LEFT ? -step : (key == InputConstants.KEY_RIGHT ? step : 0);
			double dy = key == InputConstants.KEY_UP ? -step : (key == InputConstants.KEY_DOWN ? step : 0);
			FoobarHudRenderer.applyDraggedPosition(targetConfig, b, b.x() + dx, b.y() + dy, this.width, this.height);
			return true;
		}
		if (key == InputConstants.KEY_R) {
			resetPosition();
			return true;
		}
		if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
			finishAndSave();
			return true;
		}
		return super.keyPressed(event);
	}

	private FoobarHudRenderer.WidgetBounds currentBounds() {
		return FoobarHudRenderer.computeWidgetBounds(this.font, targetConfig,
				FoobarHudRenderer.getPreviewOrLiveStatus(), this.width, this.height);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		// Subtle translucent overlay so the live game world remains visible behind the widget
		g.fill(0, 0, this.width, this.height, 0x44000000);

		// Subtle alignment grid
		int grid = 32;
		for (int gx = grid; gx < this.width; gx += grid) {
			g.fill(gx, 0, gx + 1, this.height, 0x16FFFFFF);
		}
		for (int gy = grid; gy < this.height; gy += grid) {
			g.fill(0, gy, this.width, gy + 1, 0x16FFFFFF);
		}

		// Center crosshair / magnetic snap highlight
		int cx = this.width / 2;
		int cy = this.height / 2;
		g.fill(cx, 0, cx + 1, this.height, snappedCenterX ? 0xFFF5B23A : 0x33F5B23A);
		g.fill(0, cy, this.width, cy + 1, snappedCenterY ? 0xFFF5B23A : 0x33F5B23A);

		// Render the actual widget + subtle dashed/solid amber selection box
		FoobarHudRenderer.WidgetBounds b = FoobarHudRenderer.renderPreview(g, this.font, targetConfig, this.width, this.height);
		int bx = Math.round(b.x()) - 1;
		int by = Math.round(b.y()) - 1;
		int bw = Math.round(b.scaledW()) + 2;
		int bh = Math.round(b.scaledH()) + 2;
		double mouseX = this.minecraft.mouseHandler.getScaledXPos(this.minecraft.getWindow());
		double mouseY = this.minecraft.mouseHandler.getScaledYPos(this.minecraft.getWindow());
		boolean hovered = b.contains(mouseX, mouseY);
		int frameColor = dragging ? 0xFFF5B23A : (hovered ? 0xCCFFFFFF : 0x77F5B23A);
		FoobarHudRenderer.drawBorder(g, bx, by, bw, bh, frameColor);

		// Top info bar
		int pctX = (int) Math.round(targetConfig.hudCustomX * 100.0);
		int pctY = (int) Math.round(targetConfig.hudCustomY * 100.0);
		String posLabel = FoobarText.tr("foobarmc.hud_pos." + targetConfig.hudPosition);
		String coords = FoobarText.tr("foobarmc.move.coords",
				Math.round(b.x()), Math.round(b.y()), pctX, pctY, posLabel);
		String hint = FoobarText.tr("foobarmc.move.hint");

		int barH = 30;
		g.fill(0, 0, this.width, barH, 0x99000000);
		g.centeredText(this.font, Component.literal(coords), cx, 6, 0xFFF5B23A);
		g.centeredText(this.font, Component.literal(hint), cx, 18, 0xFFDDDDDD);

		super.extractRenderState(g);
	}
}
