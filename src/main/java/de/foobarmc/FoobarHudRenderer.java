package de.foobarmc;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

/**
 * Lightweight HUD widget renderer supporting 4 modes, 5 visual designs,
 * preset anchors AND free drag-and-drop normalized positioning.
 * Uses Minecraft 26.2 GuiGraphicsExtractor (OpenGL & Vulkan compatible).
 */
public final class FoobarHudRenderer {
	private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath(FoobarMcClient.MOD_ID, "now_playing");
	private static final Identifier COVER_TEXTURE_ID = Identifier.fromNamespaceAndPath(FoobarMcClient.MOD_ID, "cover_art");
	private static final int COVER_PX = 64;

	private static final BeefwebClient.PlayerStatus PREVIEW_SAMPLE = new BeefwebClient.PlayerStatus(
			"playing",
			"Daft Punk",
			"Veridis Quo",
			"Discovery",
			92.0,
			345.0,
			-6.02,
			-100.0,
			0.0,
			"db",
			false,
			"Shuffle (tracks)",
			"p1",
			0
	);

	public record WidgetBounds(float x, float y, float scaledW, float scaledH, int rawW, int rawH, float scale) {
		public boolean contains(double mx, double my) {
			return mx >= x && mx <= x + scaledW && my >= y && my <= y + scaledH;
		}
	}

	private record Theme(
			int bgTop,
			int bgBottom,
			int borderTop,
			int borderBottom,
			int accent,
			int textPrimary,
			int textSecondary,
			int textMuted,
			int barTrack,
			int barFill,
			int coverPlaceholderBg,
			int coverPlaceholderFg,
			boolean drawBox
	) {
	}

	private static BeefwebEventStream eventStream;
	private static TextureResources coverTexture;
	private static boolean hasCoverTexture = false;

	private FoobarHudRenderer() {
	}

	public static void register(BeefwebEventStream stream) {
		eventStream = stream;
		// Attach after PLAYER_LIST instead of addLast (which maps to deferred SUBTITLES in MC 26.2)
		// so the widget renders reliably in the main HUD pass while screens and toasts draw above it.
		HudElementRegistry.attachElementAfter(VanillaHudElements.PLAYER_LIST, HUD_ID, FoobarHudRenderer::renderHud);
	}

	public static BeefwebClient.PlayerStatus getPreviewOrLiveStatus() {
		if (eventStream != null) {
			BeefwebClient.PlayerStatus live = eventStream.getInterpolatedStatus();
			if (live != null && (!live.isStopped() || !live.formattedTrack().isEmpty())) {
				return live;
			}
		}
		return PREVIEW_SAMPLE;
	}

	public static String diagnoseVisibility(FoobarConfig cfg) {
		if (!cfg.hudEnabled) {
			return FoobarText.tr("foobarmc.msg.hud_reason.hidden_disabled");
		}
		if ("cli".equals(cfg.mode)) {
			return FoobarText.tr("foobarmc.msg.hud_reason.hidden_cli");
		}
		if (eventStream == null || !eventStream.isConnected()) {
			String err = eventStream == null ? "no stream" : eventStream.getLastError();
			return FoobarText.tr("foobarmc.msg.hud_reason.hidden_no_sse", err.isEmpty() ? cfg.beefwebUrl : err);
		}
		BeefwebClient.PlayerStatus status = eventStream.getInterpolatedStatus();
		if (status == null) {
			return FoobarText.tr("foobarmc.msg.hud_reason.hidden_no_sse", "no snapshot");
		}
		if (status.isStopped() && !cfg.hudShowWhenStopped) {
			return FoobarText.tr("foobarmc.msg.hud_reason.hidden_stopped");
		}
		if (status.isPaused() && !cfg.hudShowWhenPaused) {
			return FoobarText.tr("foobarmc.msg.hud_reason.hidden_paused");
		}
		try {
			Minecraft mc = Minecraft.getInstance();
			if (mc != null && mc.gui != null && mc.gui.hud != null) {
				if (mc.gui.hud.isHidden()) {
					return FoobarText.tr("foobarmc.msg.hud_reason.hidden_f1");
				}
				if (cfg.hudHideInF3 && mc.debugEntries != null && mc.debugEntries.isOverlayVisible()) {
					return FoobarText.tr("foobarmc.msg.hud_reason.hidden_f3");
				}
				if (cfg.hudHideInScreens && mc.gui.screen() != null) {
					return FoobarText.tr("foobarmc.msg.hud_reason.hidden_screen");
				}
			}
		} catch (Exception ignored) {
		}
		return FoobarText.tr("foobarmc.msg.hud_reason.visible");
	}

	public static void updateCoverBytes(byte[] bytes) {
		if (bytes == null || bytes.length == 0) {
			Minecraft.getInstance().execute(FoobarHudRenderer::clearCoverTexture);
			return;
		}
		NativeImage prepared = decodeAndResize(bytes);
		if (prepared == null) {
			Minecraft.getInstance().execute(FoobarHudRenderer::clearCoverTexture);
			return;
		}
		Minecraft.getInstance().execute(() -> {
			try {
				Minecraft mc = Minecraft.getInstance();
				if (coverTexture != null) {
					TextureResources old = coverTexture;
					coverTexture = null;
					hasCoverTexture = false;
					mc.getTextureManager().release(COVER_TEXTURE_ID);
					old.close();
				}
				TextureResources resources = TextureResources.from2dImage(() -> "foobar-mc cover", prepared);
				prepared.close();
				coverTexture = resources;
				mc.getTextureManager().registerProvider(COVER_TEXTURE_ID, new ExternalTextureProvider(resources));
				hasCoverTexture = true;
			} catch (Exception e) {
				prepared.close();
				clearCoverTexture();
			}
		});
	}

	private static void clearCoverTexture() {
		hasCoverTexture = false;
		if (coverTexture != null) {
			TextureResources old = coverTexture;
			coverTexture = null;
			try {
				Minecraft.getInstance().getTextureManager().release(COVER_TEXTURE_ID);
			} catch (Exception ignored) {
			}
			old.close();
		}
	}

	private static NativeImage decodeAndResize(byte[] bytes) {
		try {
			BufferedImage src = ImageIO.read(new ByteArrayInputStream(bytes));
			if (src == null || src.getWidth() <= 0 || src.getHeight() <= 0) {
				return null;
			}
			int side = Math.min(src.getWidth(), src.getHeight());
			int sx = (src.getWidth() - side) / 2;
			int sy = (src.getHeight() - side) / 2;

			BufferedImage scaled = new BufferedImage(COVER_PX, COVER_PX, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = scaled.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g.drawImage(src, 0, 0, COVER_PX, COVER_PX, sx, sy, sx + side, sy + side, null);
			g.dispose();

			NativeImage img = new NativeImage(COVER_PX, COVER_PX, false);
			for (int y = 0; y < COVER_PX; y++) {
				for (int x = 0; x < COVER_PX; x++) {
					img.setPixel(x, y, scaled.getRGB(x, y));
				}
			}
			return img;
		} catch (Exception e) {
			FoobarMcClient.LOGGER.debug("Cover decode failed: {}", e.getMessage());
			return null;
		}
	}

	private static void renderHud(GuiGraphicsExtractor graphics) {
		Minecraft mc = Minecraft.getInstance();
		FoobarConfig cfg = FoobarMcClient.getConfig();
		if (cfg == null || !cfg.hudEnabled || "cli".equals(cfg.mode)) {
			return;
		}
		if (mc.gui.hud.isHidden()) {
			return;
		}
		if (mc.gui.screen() instanceof FoobarSettingsScreen || mc.gui.screen() instanceof FoobarHudMoveScreen) {
			return;
		}
		if (cfg.hudHideInScreens && mc.gui.screen() != null) {
			return;
		}
		// Use debugEntries.isOverlayVisible() instead of showDebugScreen():
		// in MC 26.2 showDebugScreen() is also true when any debug entry (e.g. FPS) is "Always On".
		if (cfg.hudHideInF3 && mc.debugEntries.isOverlayVisible()) {
			return;
		}
		if (eventStream == null) {
			return;
		}
		BeefwebClient.PlayerStatus status = eventStream.getInterpolatedStatus();
		if (status == null) {
			return;
		}
		if (status.isPaused() && !cfg.hudShowWhenPaused) {
			return;
		}
		if (status.isStopped() && !cfg.hudShowWhenStopped) {
			return;
		}
		if (status.formattedTrack().isEmpty() && !status.isStopped()) {
			return;
		}

		graphics.nextStratum();
		renderWidget(graphics, mc.font, cfg, status,
				mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
	}

	public static WidgetBounds renderPreview(GuiGraphicsExtractor graphics, Font font, FoobarConfig cfg,
											 int screenWidth, int screenHeight) {
		return renderWidget(graphics, font, cfg, getPreviewOrLiveStatus(), screenWidth, screenHeight);
	}

	public static WidgetBounds computeWidgetBounds(Font font, FoobarConfig cfg, BeefwebClient.PlayerStatus status,
													 int screenWidth, int screenHeight) {
		float scale = (float) Math.clamp(cfg.hudScale, 0.6, 1.6);
		int width;
		int height;
		switch (cfg.hudMode) {
			case "minimal" -> {
				int textW = Math.min(cfg.hudMaxWidth - 16,
						font.width(status.stateSymbol()) + 4 + font.width(status.displayTitle()));
				width = Math.max(76, textW + 18);
				height = 18;
			}
			case "compact" -> {
				int coverSize = (cfg.hudShowCover && hasCoverTexture) ? 16 : 0;
				width = cfg.hudMaxWidth;
				height = Math.max(22, coverSize + 6);
			}
			case "full" -> {
				width = Math.max(170, cfg.hudMaxWidth);
				height = 56;
			}
			default -> { // "card"
				width = Math.max(150, cfg.hudMaxWidth);
				height = 42;
			}
		}

		float scaledW = width * scale;
		float scaledH = height * scale;
		float x;
		float y;
		if ("custom".equals(cfg.hudPosition)) {
			x = (float) (Math.clamp(cfg.hudCustomX, 0.0, 1.0) * Math.max(0f, screenWidth - scaledW));
			y = (float) (Math.clamp(cfg.hudCustomY, 0.0, 1.0) * Math.max(0f, screenHeight - scaledH));
		} else {
			x = computeAnchorX(cfg.hudPosition, screenWidth, scaledW, cfg.hudOffsetX);
			y = computeAnchorY(cfg.hudPosition, screenHeight, scaledH, cfg.hudOffsetY);
		}

		x = Math.max(0f, Math.min(Math.max(0f, screenWidth - scaledW), x));
		y = Math.max(0f, Math.min(Math.max(0f, screenHeight - scaledH), y));
		return new WidgetBounds(x, y, scaledW, scaledH, width, height, scale);
	}

	/**
	 * Applies pixel coordinates to config as normalized 0..1 custom position.
	 */
	public static void applyDraggedPosition(FoobarConfig cfg, WidgetBounds bounds,
											double px, double py, int screenWidth, int screenHeight) {
		double maxX = Math.max(1.0, screenWidth - bounds.scaledW());
		double maxY = Math.max(1.0, screenHeight - bounds.scaledH());
		cfg.hudPosition = "custom";
		cfg.hudCustomX = Math.clamp(px / maxX, 0.0, 1.0);
		cfg.hudCustomY = Math.clamp(py / maxY, 0.0, 1.0);
	}

	private static WidgetBounds renderWidget(GuiGraphicsExtractor graphics, Font font, FoobarConfig cfg,
											 BeefwebClient.PlayerStatus status, int screenWidth, int screenHeight) {
		Theme theme = resolveTheme(cfg.hudDesign, cfg.hudOpacity);
		WidgetBounds b = computeWidgetBounds(font, cfg, status, screenWidth, screenHeight);

		graphics.pose().pushMatrix();
		graphics.pose().translate(b.x(), b.y());
		graphics.pose().scale(b.scale(), b.scale());

		if (theme.drawBox()) {
			drawBox(graphics, b.rawW(), b.rawH(), theme);
		}

		switch (cfg.hudMode) {
			case "minimal" -> drawMinimal(graphics, font, cfg, status, theme, b.rawW(), b.rawH());
			case "compact" -> drawCompact(graphics, font, cfg, status, theme, b.rawW(), b.rawH());
			case "full" -> drawFull(graphics, font, cfg, status, theme, b.rawW(), b.rawH());
			default -> drawCard(graphics, font, cfg, status, theme, b.rawW(), b.rawH());
		}

		graphics.pose().popMatrix();
		return b;
	}

	private static void drawMinimal(GuiGraphicsExtractor g, Font font, FoobarConfig cfg,
									BeefwebClient.PlayerStatus s, Theme t, int w, int h) {
		g.fill(0, 2, 2, h - 2, t.accent());
		g.text(font, s.stateSymbol(), 6, 5, t.accent(), true);
		int symW = font.width(s.stateSymbol()) + 4;
		g.text(font, ellipsize(font, s.displayTitle(), w - 12 - symW), 6 + symW, 5, t.textPrimary(), true);
		if (cfg.hudShowProgress && s.duration() > 0) {
			drawProgressBar(g, 2, h - 2, w - 4, 1, s.position() / s.duration(), t);
		}
	}

	private static void drawCompact(GuiGraphicsExtractor g, Font font, FoobarConfig cfg,
									BeefwebClient.PlayerStatus s, Theme t, int w, int h) {
		int pad = 5;
		int left = pad;
		if (cfg.hudShowCover && hasCoverTexture) {
			int cs = h - 6;
			drawCover(g, font, left, 3, cs, t);
			left += cs + 5;
		} else {
			g.fill(0, 2, 2, h - 2, t.accent());
		}

		String rightInfo = "";
		if (cfg.hudShowTime && s.duration() > 0) {
			rightInfo = BeefwebClient.formatSeconds(s.position()) + "/" + BeefwebClient.formatSeconds(s.duration());
		} else if (cfg.hudShowVolume) {
			rightInfo = s.muted() ? FoobarText.tr("foobarmc.hud.mute") : s.volumePercent() + "%";
		}
		int rightW = rightInfo.isEmpty() ? 0 : font.width(rightInfo) + 6;
		int textY = (h - 8) / 2;

		g.text(font, s.stateSymbol(), left, textY, t.accent(), true);
		int symW = font.width(s.stateSymbol()) + 4;
		int avail = Math.max(20, w - left - symW - rightW - pad);
		String track = s.formattedTrack().isEmpty() ? s.displayTitle() : s.formattedTrack();
		g.text(font, ellipsize(font, track, avail), left + symW, textY, t.textPrimary(), true);

		if (!rightInfo.isEmpty()) {
			g.text(font, rightInfo, w - pad - font.width(rightInfo), textY, t.textSecondary(), true);
		}

		if (cfg.hudShowProgress && s.duration() > 0) {
			drawProgressBar(g, 1, h - 2, w - 2, 2, s.position() / s.duration(), t);
		}
	}

	private static void drawCard(GuiGraphicsExtractor g, Font font, FoobarConfig cfg,
								 BeefwebClient.PlayerStatus s, Theme t, int w, int h) {
		int pad = 6;
		int left = pad;
		if (cfg.hudShowCover) {
			int cs = 30;
			drawCover(g, font, left, (h - cs) / 2, cs, t);
			left += cs + 6;
		}

		int rightEdge = w - pad;
		String badge = cfg.hudShowVolume
				? (s.muted() ? FoobarText.tr("foobarmc.hud.mute") : s.volumePercent() + "%")
				: s.stateSymbol();
		int badgeW = font.width(badge);
		g.text(font, badge, rightEdge - badgeW, 7, t.accent(), true);

		int titleMax = Math.max(24, rightEdge - left - badgeW - 6);
		g.text(font, ellipsize(font, s.displayTitle(), titleMax), left, 7, t.textPrimary(), true);

		String artist = s.artist() == null ? "" : s.artist().trim();
		if (artist.isEmpty()) {
			artist = s.stateLabel();
		}
		int subRightW = 0;
		String timeText = cfg.hudShowTime ? s.formattedTime() : "";
		if (!timeText.isEmpty()) {
			subRightW = font.width(timeText) + 5;
			g.text(font, timeText, rightEdge - font.width(timeText), 18, t.textMuted(), true);
		}
		g.text(font, ellipsize(font, artist, Math.max(20, rightEdge - left - subRightW)), left, 18, t.textSecondary(), true);

		if (cfg.hudShowProgress) {
			double ratio = s.duration() > 0 ? s.position() / s.duration() : 0.0;
			drawProgressBar(g, left, h - 9, rightEdge - left, 3, ratio, t);
		}
	}

	private static void drawFull(GuiGraphicsExtractor g, Font font, FoobarConfig cfg,
								 BeefwebClient.PlayerStatus s, Theme t, int w, int h) {
		int pad = 6;
		int left = pad;
		if (cfg.hudShowCover) {
			int cs = 44;
			drawCover(g, font, left, (h - cs) / 2, cs, t);
			left += cs + 7;
		}
		int rightEdge = w - pad;

		String stateTxt = s.stateSymbol();
		int stateW = font.width(stateTxt);
		g.text(font, stateTxt, rightEdge - stateW, 7, t.accent(), true);
		g.text(font, ellipsize(font, s.displayTitle(), Math.max(24, rightEdge - left - stateW - 5)), left, 7, t.textPrimary(), true);

		String artist = (s.artist() == null || s.artist().isBlank()) ? s.stateLabel() : s.artist().trim();
		g.text(font, ellipsize(font, artist, Math.max(24, rightEdge - left)), left, 18, t.textSecondary(), true);

		String metaLeft = (s.album() == null ? "" : s.album().trim());
		if (metaLeft.isEmpty() && s.playbackMode() != null && !s.playbackMode().isBlank()) {
			metaLeft = s.playbackMode();
		}
		String volTxt = s.muted() ? FoobarText.tr("foobarmc.hud.mute") : s.volumePercent() + "%";
		int volW = font.width(volTxt) + 4;
		g.text(font, volTxt, rightEdge - font.width(volTxt), 29, t.textMuted(), true);
		g.text(font, ellipsize(font, metaLeft, Math.max(20, rightEdge - left - volW)), left, 29, t.textMuted(), true);

		if (cfg.hudShowProgress) {
			int barY = 43;
			int barH = 3;
			if (cfg.hudShowTime && s.duration() > 0) {
				String cur = BeefwebClient.formatSeconds(s.position());
				String tot = BeefwebClient.formatSeconds(s.duration());
				int curW = font.width(cur);
				int totW = font.width(tot);
				g.text(font, cur, left, 40, t.textMuted(), true);
				g.text(font, tot, rightEdge - totW, 40, t.textMuted(), true);
				drawProgressBar(g, left + curW + 4, barY, Math.max(20, rightEdge - left - curW - totW - 8),
						barH, s.position() / s.duration(), t);
			} else {
				double ratio = s.duration() > 0 ? s.position() / s.duration() : 0.0;
				drawProgressBar(g, left, barY, rightEdge - left, barH, ratio, t);
			}
		}
	}

	private static void drawCover(GuiGraphicsExtractor g, Font font, int x, int y, int size, Theme t) {
		if (hasCoverTexture) {
			g.blit(GuiPipeline.TEXTURED, COVER_TEXTURE_ID, x, y, 0f, 0f, size, size, COVER_PX, COVER_PX, COVER_PX, COVER_PX);
			drawBorder(g, x - 1, y - 1, size + 2, size + 2, withAlpha(t.accent(), 0x55));
		} else {
			g.fill(x, y, x + size, y + size, t.coverPlaceholderBg());
			drawBorder(g, x, y, size, size, t.borderTop());
			String note = "♪";
			int nx = x + (size - font.width(note)) / 2;
			int ny = y + (size - 8) / 2;
			g.text(font, note, nx, ny, t.coverPlaceholderFg(), true);
		}
	}

	private static void drawBox(GuiGraphicsExtractor g, int w, int h, Theme t) {
		g.fillGradient(0, 0, w, h, t.bgTop(), t.bgBottom());
		g.fill(0, 0, w, 1, t.borderTop());
		g.fill(0, h - 1, w, h, t.borderBottom());
		g.fillGradient(0, 1, 1, h - 1, t.borderTop(), t.borderBottom());
		g.fillGradient(w - 1, 1, w, h - 1, t.borderTop(), t.borderBottom());
	}

	public static void drawBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
		g.fill(x, y, x + w, y + 1, color);
		g.fill(x, y + h - 1, x + w, y + h, color);
		g.fill(x, y + 1, x + 1, y + h - 1, color);
		g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	private static void drawProgressBar(GuiGraphicsExtractor g, int x, int y, int w, int h, double ratio, Theme t) {
		double r = Double.isNaN(ratio) ? 0.0 : Math.clamp(ratio, 0.0, 1.0);
		g.fill(x, y, x + w, y + h, t.barTrack());
		int fillW = (int) Math.round(w * r);
		if (fillW > 0) {
			g.fill(x, y, x + fillW, y + h, t.barFill());
		}
	}

	private static float computeAnchorX(String pos, int screenW, float widgetW, int offsetX) {
		return switch (pos) {
			case "top-center" -> (screenW - widgetW) / 2f + offsetX;
			case "top-right", "bottom-right" -> screenW - widgetW - offsetX;
			default -> offsetX;
		};
	}

	private static float computeAnchorY(String pos, int screenH, float widgetH, int offsetY) {
		return switch (pos) {
			case "bottom-left", "bottom-right" -> screenH - widgetH - offsetY;
			default -> offsetY;
		};
	}

	private static String ellipsize(Font font, String text, int maxWidth) {
		if (text == null || text.isEmpty() || maxWidth <= 4) {
			return "";
		}
		if (font.width(text) <= maxWidth) {
			return text;
		}
		String ellipsis = "…";
		int target = maxWidth - font.width(ellipsis);
		if (target <= 0) {
			return "";
		}
		return font.plainSubstrByWidth(text, target) + ellipsis;
	}

	private static Theme resolveTheme(String design, int opacityPct) {
		int a = Math.clamp((int) Math.round(opacityPct * 2.55), 0, 255);
		int bgAlpha = a;
		int borderAlpha = Math.min(255, a + 20);
		return switch (design) {
			case "dark" -> new Theme(
					argb(bgAlpha, 0x12, 0x14, 0x1A),
					argb(bgAlpha, 0x0C, 0x0E, 0x13),
					argb(Math.min(255, borderAlpha / 2), 0x8A, 0x99, 0xB8),
					argb(Math.min(255, borderAlpha / 3), 0x45, 0x4E, 0x61),
					0xFF6BA6FF,
					0xFFFFFFFF,
					0xFFB6C0D2,
					0xFF8892A6,
					0x55FFFFFF,
					0xFF6BA6FF,
					argb(Math.min(255, bgAlpha), 0x1E, 0x22, 0x2E),
					0xFF6BA6FF,
					true
			);
			case "glass" -> new Theme(
					argb((int) (bgAlpha * 0.62), 0x1E, 0x26, 0x36),
					argb((int) (bgAlpha * 0.50), 0x12, 0x18, 0x24),
					argb(Math.min(255, (int) (borderAlpha * 0.58)), 0xE2, 0xF0, 0xFF),
					argb(Math.min(255, (int) (borderAlpha * 0.30)), 0x9C, 0xB8, 0xDC),
					0xFF9DE2FF,
					0xFFFFFFFF,
					0xFFD5E6FA,
					0xFFA8C0DC,
					0x44FFFFFF,
					0xFF9DE2FF,
					argb((int) (bgAlpha * 0.65), 0x2B, 0x36, 0x4A),
					0xFF9DE2FF,
					true
			);
			case "vanilla" -> new Theme(
					argb(bgAlpha, 0x10, 0x00, 0x10),
					argb(bgAlpha, 0x10, 0x00, 0x10),
					argb(borderAlpha, 0x50, 0x00, 0xFF),
					argb(borderAlpha, 0x28, 0x00, 0x7F),
					0xFF80FF20,
					0xFFFFFFFF,
					0xFFAAAAAA,
					0xFF7F7F7F,
					0x66000000,
					0xFF80FF20,
					argb(bgAlpha, 0x1D, 0x0A, 0x24),
					0xFF80FF20,
					true
			);
			case "clean" -> new Theme(
					0x00000000,
					0x00000000,
					0x00000000,
					0x00000000,
					0xFFF5B23A,
					0xFFFFFFFF,
					0xFFDDDDDD,
					0xFFBBBBBB,
					0x66000000,
					0xFFF5B23A,
					0x66000000,
					0xFFF5B23A,
					false
			);
			default -> new Theme(
					argb(bgAlpha, 0x1D, 0x1A, 0x15),
					argb(bgAlpha, 0x13, 0x11, 0x0E),
					argb(Math.min(255, (int) (borderAlpha * 0.85)), 0xF5, 0xB2, 0x3A),
					argb(Math.min(255, (int) (borderAlpha * 0.45)), 0x8F, 0x64, 0x1D),
					0xFFF5B23A,
					0xFFFFF8EC,
					0xFFD5C7B0,
					0xFFA59782,
					0x55FFFFFF,
					0xFFF5B23A,
					argb(bgAlpha, 0x2B, 0x24, 0x1A),
					0xFFF5B23A,
					true
			);
		};
	}

	private static int argb(int a, int r, int g, int b) {
		return ((a & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
	}

	private static int withAlpha(int color, int alpha) {
		return ((alpha & 0xFF) << 24) | (color & 0x00FFFFFF);
	}
}
