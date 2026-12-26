package de.foobarmc;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import java.net.URI;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Clean 3-tab settings screen with:
 * - automatic game language (de_de/de_at/de_ch & en_us fallback),
 * - live draggable HUD preview + dedicated full-screen drag overlay,
 * - live Beefweb SSE diagnostic status banner,
 * - built-in Beefweb setup guide.
 */
public final class FoobarSettingsScreen extends Screen {
	private static final String BEEFWEB_COMPONENT_URL = "https://www.foobar2000.org/components/view/foo_beefweb";

	private enum Tab {
		HUD("foobarmc.gui.tab.hud"),
		CONNECTION("foobarmc.gui.tab.connection"),
		GUIDE("foobarmc.gui.tab.guide");

		final String labelKey;

		Tab(String labelKey) {
			this.labelKey = labelKey;
		}
	}

	private final Screen parent;
	private final FoobarConfig draft;
	private Tab activeTab = Tab.HUD;

	private String testStatus = "";
	private boolean testOk = true;
	private String hudNotice = "";

	// Direct drag support on the live preview widget inside HUD tab
	private boolean draggingPreview = false;
	private double grabOffsetX = 0;
	private double grabOffsetY = 0;
	private FoobarHudRenderer.WidgetBounds lastPreviewBounds;

	private EditBox pathBox;
	private EditBox urlBox;
	private EditBox userBox;
	private EditBox passBox;

	public FoobarSettingsScreen(Screen parent) {
		super(FoobarText.comp("foobarmc.gui.title"));
		this.parent = parent;
		this.draft = FoobarMcClient.getConfig().copy();
	}

	@Override
	protected void init() {
		clearWidgets();

		int centerX = this.width / 2;
		int tabW = 104;
		int tabGap = 6;
		int tabsTotalW = tabW * 3 + tabGap * 2;
		int tabStartX = centerX - tabsTotalW / 2;
		int tabY = 20;

		for (int i = 0; i < Tab.values().length; i++) {
			Tab tab = Tab.values()[i];
			String text = FoobarText.tr(tab.labelKey);
			String label = (tab == activeTab ? "» " + text + " «" : text);
			Button btn = Button.builder(Component.literal(label), b -> {
				flushEditBoxes();
				hudNotice = "";
				activeTab = tab;
				rebuildWidgets();
			}).bounds(tabStartX + i * (tabW + tabGap), tabY, tabW, 18).build();
			btn.active = tab != activeTab;
			addRenderableWidget(btn);
		}

		switch (activeTab) {
			case HUD -> initHudTab(centerX);
			case CONNECTION -> initConnectionTab(centerX);
			case GUIDE -> initGuideTab(centerX);
		}

		int bottomY = this.height - 26;
		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.gui.hud_defaults"), b -> {
			draft.resetHudDefaults();
			rebuildWidgets();
		}).bounds(centerX - 156, bottomY, 96, 20).build());

		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.common.save"), b -> saveAndClose())
				.bounds(centerX - 54, bottomY, 108, 20).build());

		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.common.cancel"), b -> onClose())
				.bounds(centerX + 60, bottomY, 96, 20).build());
	}

	private void initHudTab(int centerX) {
		int colW = 152;
		int gap = 8;
		int leftX = centerX - colW - gap / 2;
		int rightX = centerX + gap / 2;
		int y = 52;
		int rowH = 21;

		// Row 1: Enable & Mode
		addRenderableWidget(CycleButton.booleanBuilder(
						FoobarText.comp("foobarmc.common.on").withStyle(ChatFormatting.GREEN),
						FoobarText.comp("foobarmc.common.off").withStyle(ChatFormatting.RED),
						draft.hudEnabled)
				.create(leftX, y, colW, 19, FoobarText.comp("foobarmc.gui.hud_widget"),
						(b, v) -> {
							draft.hudEnabled = v;
							if (v && "cli".equals(draft.mode)) {
								draft.mode = "auto";
								hudNotice = FoobarText.tr("foobarmc.gui.auto_switched");
							} else {
								hudNotice = "";
							}
						}));

		addRenderableWidget(CycleButton.<String>builder(v -> FoobarText.comp("foobarmc.hud_mode." + v), draft.hudMode)
				.withValues(Arrays.asList(FoobarConfig.HUD_MODES))
				.create(rightX, y, colW, 19, FoobarText.comp("foobarmc.gui.mode"),
						(b, v) -> draft.hudMode = v));
		y += rowH;

		// Row 2: Design & Position
		addRenderableWidget(CycleButton.<String>builder(v -> FoobarText.comp("foobarmc.hud_design." + v), draft.hudDesign)
				.withValues(Arrays.asList(FoobarConfig.HUD_DESIGNS))
				.create(leftX, y, colW, 19, FoobarText.comp("foobarmc.gui.design"),
						(b, v) -> draft.hudDesign = v));

		addRenderableWidget(CycleButton.<String>builder(v -> FoobarText.comp("foobarmc.hud_pos." + v), draft.hudPosition)
				.withValues(Arrays.asList(FoobarConfig.HUD_POSITIONS))
				.create(rightX, y, colW, 19, FoobarText.comp("foobarmc.gui.position"),
						(b, v) -> draft.hudPosition = v));
		y += rowH;

		// Row 3: Cover & Progress
		addRenderableWidget(onOff(leftX, y, colW, "foobarmc.gui.cover", draft.hudShowCover, v -> draft.hudShowCover = v));
		addRenderableWidget(onOff(rightX, y, colW, "foobarmc.gui.progress", draft.hudShowProgress, v -> draft.hudShowProgress = v));
		y += rowH;

		// Row 4: Time & Volume
		addRenderableWidget(onOff(leftX, y, colW, "foobarmc.gui.time", draft.hudShowTime, v -> draft.hudShowTime = v));
		addRenderableWidget(onOff(rightX, y, colW, "foobarmc.gui.volume", draft.hudShowVolume, v -> draft.hudShowVolume = v));
		y += rowH;

		// Row 5: Paused & Stopped
		addRenderableWidget(onOff(leftX, y, colW, "foobarmc.gui.show_paused", draft.hudShowWhenPaused, v -> draft.hudShowWhenPaused = v));
		addRenderableWidget(onOff(rightX, y, colW, "foobarmc.gui.show_stopped", draft.hudShowWhenStopped, v -> draft.hudShowWhenStopped = v));
		y += rowH;

		// Row 6: Hide in F3 & Hide in Screens
		addRenderableWidget(onOff(leftX, y, colW, "foobarmc.gui.hide_f3", draft.hudHideInF3, v -> draft.hudHideInF3 = v));
		addRenderableWidget(onOff(rightX, y, colW, "foobarmc.gui.hide_screens", draft.hudHideInScreens, v -> draft.hudHideInScreens = v));
		y += rowH;

		// Row 7: Scale, Opacity, Width
		int thirdW = 100;
		int tGap = 6;
		int triX = centerX - (thirdW * 3 + tGap * 2) / 2;
		addRenderableWidget(new IntSlider(triX, y, thirdW, 19, FoobarText.tr("foobarmc.gui.scale"), 60, 160,
				(int) Math.round(draft.hudScale * 100), "%",
				val -> draft.hudScale = val / 100.0));
		addRenderableWidget(new IntSlider(triX + thirdW + tGap, y, thirdW, 19, FoobarText.tr("foobarmc.gui.opacity"), 20, 100,
				draft.hudOpacity, "%",
				val -> draft.hudOpacity = val));
		addRenderableWidget(new IntSlider(triX + (thirdW + tGap) * 2, y, thirdW, 19, FoobarText.tr("foobarmc.gui.width"), 140, 360,
				draft.hudMaxWidth, "",
				val -> draft.hudMaxWidth = val));
		y += rowH;

		// Row 8: Full-screen Drag Positioning button + Offset X/Y fine control
		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.gui.move_widget"), b ->
				this.minecraft.gui.setScreen(new FoobarHudMoveScreen(this, draft, false)))
				.bounds(leftX, y, colW, 19).build());
		addRenderableWidget(new IntSlider(rightX, y, (colW - 4) / 2, 19, "X", -200, 200,
				draft.hudOffsetX, "",
				val -> {
					draft.hudOffsetX = val;
					if ("custom".equals(draft.hudPosition)) {
						draft.hudPosition = "top-left";
					}
				}));
		addRenderableWidget(new IntSlider(rightX + (colW - 4) / 2 + 4, y, (colW - 4) / 2, 19, "Y", -200, 200,
				draft.hudOffsetY, "",
				val -> {
					draft.hudOffsetY = val;
					if ("custom".equals(draft.hudPosition)) {
						draft.hudPosition = "top-left";
					}
				}));
	}

	private void initConnectionTab(int centerX) {
		int fullW = 312;
		int colW = 152;
		int gap = 8;
		int leftX = centerX - fullW / 2;
		int rightX = centerX + gap / 2;
		int y = 56;

		addRenderableWidget(CycleButton.<String>builder(v -> FoobarText.comp("foobarmc.backend." + v), draft.mode)
				.withValues(Arrays.asList(FoobarConfig.MODES))
				.create(leftX, y, colW, 20, FoobarText.comp("foobarmc.gui.backend"),
						(b, v) -> draft.mode = v));

		addRenderableWidget(CycleButton.<String>builder(v -> FoobarText.comp("foobarmc.feedback." + v), draft.feedback)
				.withValues(Arrays.asList(FoobarConfig.FEEDBACK_MODES))
				.create(rightX, y, colW, 20, FoobarText.comp("foobarmc.gui.feedback"),
						(b, v) -> draft.feedback = v));
		y += 38;

		pathBox = new EditBox(this.font, leftX, y, fullW, 20, FoobarText.comp("foobarmc.gui.label.path"));
		pathBox.setMaxLength(512);
		pathBox.setValue(draft.executablePath);
		pathBox.setHint(Component.literal("C:\\Program Files\\foobar2000\\foobar2000.exe"));
		pathBox.setResponder(v -> draft.executablePath = FoobarConfig.stripOuterQuotes(v.trim()));
		addRenderableWidget(pathBox);
		y += 36;

		urlBox = new EditBox(this.font, leftX, y, fullW, 20, FoobarText.comp("foobarmc.gui.label.url"));
		urlBox.setMaxLength(256);
		urlBox.setValue(draft.beefwebUrl);
		urlBox.setHint(Component.literal("http://127.0.0.1:8880"));
		urlBox.setResponder(v -> draft.beefwebUrl = v.trim());
		addRenderableWidget(urlBox);
		y += 36;

		userBox = new EditBox(this.font, leftX, y, colW, 20, FoobarText.comp("foobarmc.gui.label.user"));
		userBox.setMaxLength(128);
		userBox.setValue(draft.beefwebUsername);
		userBox.setHint(FoobarText.comp("foobarmc.common.optional"));
		userBox.setResponder(v -> draft.beefwebUsername = v);
		addRenderableWidget(userBox);

		passBox = new EditBox(this.font, rightX, y, colW, 20, FoobarText.comp("foobarmc.gui.label.pass"));
		passBox.setMaxLength(128);
		passBox.setValue(draft.beefwebPassword);
		passBox.setHint(FoobarText.comp("foobarmc.common.optional"));
		passBox.setResponder(v -> draft.beefwebPassword = v);
		addRenderableWidget(passBox);
		y += 28;

		addRenderableWidget(onOff(leftX, y, colW, "foobarmc.gui.hide_on_launch", draft.hideOnLaunch,
				v -> draft.hideOnLaunch = v));

		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.gui.test_beefweb"), b -> runConnectionTest())
				.bounds(rightX, y, colW, 20).build());
	}


	private void openUrl(String url) {
		try {
			ConfirmLinkScreen.confirmLinkNow(this, URI.create(url));
		} catch (Exception ignored) {
		}
	}

	private void initGuideTab(int centerX) {
		int btnY = this.height - 52;
		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.gui.btn.download"), b ->
				openUrl(BEEFWEB_COMPONENT_URL))
				.bounds(centerX - 156, btnY, 152, 20).build());

		addRenderableWidget(Button.builder(FoobarText.comp("foobarmc.gui.btn.webui"), b ->
				openUrl(draft.beefwebUrl))
				.bounds(centerX + 4, btnY, 152, 20).build());
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (activeTab == Tab.HUD && draft.hudEnabled && event.button() == 0 && lastPreviewBounds != null) {
			// Check widgets first so buttons remain clickable if overlapping
			if (super.mouseClicked(event, doubleClick)) {
				return true;
			}
			if (lastPreviewBounds.contains(event.x(), event.y())) {
				draggingPreview = true;
				grabOffsetX = event.x() - lastPreviewBounds.x();
				grabOffsetY = event.y() - lastPreviewBounds.y();
				return true;
			}
			return false;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (draggingPreview && event.button() == 0 && lastPreviewBounds != null) {
			FoobarHudRenderer.applyDraggedPosition(draft, lastPreviewBounds,
					event.x() - grabOffsetX, event.y() - grabOffsetY, this.width, this.height);
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (draggingPreview && event.button() == 0) {
			draggingPreview = false;
			rebuildWidgets(); // Updates Position CycleButton to "Custom (Dragged)"
			return true;
		}
		return super.mouseReleased(event);
	}

	private void runConnectionTest() {
		flushEditBoxes();
		testOk = true;
		testStatus = FoobarText.tr("foobarmc.gui.testing");
		FoobarConfig snapshot = draft.copy();
		FoobarMcClient.runSilent(() -> {
			BeefwebClient client = new BeefwebClient();
			boolean ok = client.isReachable(snapshot);
			String msg;
			if (ok) {
				try {
					BeefwebClient.PlayerStatus s = client.getStatus(snapshot);
					String tr = s.formattedTrack();
					msg = FoobarText.tr("foobarmc.gui.connected",
							s.stateLabel() + (tr.isEmpty() ? "" : " – " + tr));
				} catch (Exception e) {
					ok = false;
					msg = FoobarText.tr("foobarmc.gui.error", e.getMessage());
				}
			} else {
				msg = FoobarText.tr("foobarmc.gui.unreachable", snapshot.beefwebUrl);
			}
			boolean finalOk = ok;
			String finalMsg = msg;
			this.minecraft.execute(() -> {
				this.testOk = finalOk;
				this.testStatus = finalMsg;
			});
		});
	}

	private void flushEditBoxes() {
		if (pathBox != null) draft.executablePath = FoobarConfig.stripOuterQuotes(pathBox.getValue().trim());
		if (urlBox != null) draft.beefwebUrl = urlBox.getValue().trim();
		if (userBox != null) draft.beefwebUsername = userBox.getValue();
		if (passBox != null) draft.beefwebPassword = passBox.getValue();
		draft.normalize();
	}

	private void saveAndClose() {
		flushEditBoxes();
		FoobarConfig live = FoobarMcClient.getConfig();
		live.copyFrom(draft);
		live.save();
		FoobarMcClient.onConfigUpdated();
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		super.extractRenderState(g);

		int centerX = this.width / 2;
		g.centeredText(this.font, this.title, centerX, 8, 0xFFF5B23A);

		// Compact live SSE diagnostic line right below tabs
		renderSseStatusLine(g, centerX, 41);

		if (activeTab == Tab.HUD) {
			String hint = !hudNotice.isEmpty() ? hudNotice : FoobarText.tr("foobarmc.gui.drag_hint");
			int hintColor = !hudNotice.isEmpty() ? 0xFFFFD166 : 0xFFAAAAAA;
			g.centeredText(this.font, hint, centerX, this.height - 38, hintColor);
		} else if (activeTab == Tab.CONNECTION) {
			int leftX = centerX - 156;
			g.text(this.font, FoobarText.tr("foobarmc.gui.label.path"), leftX, 83, 0xFFCCCCCC, true);
			g.text(this.font, FoobarText.tr("foobarmc.gui.label.url"), leftX, 119, 0xFFCCCCCC, true);
			g.text(this.font, FoobarText.tr("foobarmc.gui.label.user"), leftX, 155, 0xFFCCCCCC, true);
			g.text(this.font, FoobarText.tr("foobarmc.gui.label.pass"), centerX + 4, 155, 0xFFCCCCCC, true);
			if (!testStatus.isEmpty()) {
				int color = testOk ? 0xFF55FF55 : 0xFFFF5555;
				g.centeredText(this.font, testStatus, centerX, 222, color);
			}
		} else if (activeTab == Tab.GUIDE) {
			int leftX = centerX - 156;
			int y = 54;
			for (int i = 0; i <= 11; i++) {
				String line = FoobarText.tr("foobarmc.guide." + i);
				g.text(this.font, line, leftX, y, 0xFFFFFFFF, true);
				y += 11;
			}
		}

		// Live draggable HUD preview
		if (activeTab == Tab.HUD && draft.hudEnabled) {
			lastPreviewBounds = FoobarHudRenderer.renderPreview(g, this.font, draft, this.width, this.height);
			double mouseX = this.minecraft.mouseHandler.getScaledXPos(this.minecraft.getWindow());
			double mouseY = this.minecraft.mouseHandler.getScaledYPos(this.minecraft.getWindow());
			if (draggingPreview || lastPreviewBounds.contains(mouseX, mouseY)) {
				FoobarHudRenderer.drawBorder(g,
						Math.round(lastPreviewBounds.x()) - 1,
						Math.round(lastPreviewBounds.y()) - 1,
						Math.round(lastPreviewBounds.scaledW()) + 2,
						Math.round(lastPreviewBounds.scaledH()) + 2,
						draggingPreview ? 0xFFF5B23A : 0xAAFFFFFF);
			}
		} else {
			lastPreviewBounds = null;
		}
	}

	private void renderSseStatusLine(GuiGraphicsExtractor g, int centerX, int y) {
		String text;
		int color;
		BeefwebEventStream stream = FoobarMcClient.getEventStream();
		if (!draft.hudEnabled) {
			text = FoobarText.tr("foobarmc.gui.sse.disabled");
			color = 0xFF999999;
		} else if ("cli".equals(draft.mode)) {
			text = FoobarText.tr("foobarmc.gui.sse.cli");
			color = 0xFFFFAA33;
		} else if (stream != null && stream.isConnected()) {
			text = FoobarText.tr("foobarmc.gui.sse.connected", draft.beefwebUrl);
			color = 0xFF55FF55;
		} else {
			text = FoobarText.tr("foobarmc.gui.sse.disconnected", draft.beefwebUrl);
			color = 0xFFFF6666;
		}
		g.centeredText(this.font, text, centerX, y, color);
	}

	private static CycleButton<Boolean> onOff(int x, int y, int w, String labelKey, boolean initial,
											  java.util.function.Consumer<Boolean> onChange) {
		return CycleButton.booleanBuilder(
						FoobarText.comp("foobarmc.common.on").withStyle(ChatFormatting.GREEN),
						FoobarText.comp("foobarmc.common.off").withStyle(ChatFormatting.GRAY),
						initial)
				.create(x, y, w, 19, FoobarText.comp(labelKey), (b, v) -> onChange.accept(v));
	}

	private static final class IntSlider extends AbstractSliderButton {
		private final String label;
		private final int min;
		private final int max;
		private final String unit;
		private final IntConsumer onChange;

		IntSlider(int x, int y, int width, int height, String label, int min, int max, int current,
				  String unit, IntConsumer onChange) {
			super(x, y, width, height, Component.empty(), normalize(current, min, max));
			this.label = label;
			this.min = min;
			this.max = max;
			this.unit = unit;
			this.onChange = onChange;
			updateMessage();
		}

		private static double normalize(int val, int min, int max) {
			if (max <= min) return 0.0;
			return Math.clamp((val - min) / (double) (max - min), 0.0, 1.0);
		}

		private int currentInt() {
			return (int) Math.round(min + this.value * (max - min));
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal(String.format(Locale.ROOT, "%s: %d%s", label, currentInt(), unit)));
		}

		@Override
		protected void applyValue() {
			onChange.accept(currentInt());
		}
	}
}
