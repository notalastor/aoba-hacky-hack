package net.aoba.gui.theme;

import static net.aoba.AobaClient.MC;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * The hotbar and container screens in the HUD colours. Containers are recoloured
 * at run time from the game's (or resource pack's) own textures: a dark base
 * layer and a white edge layer that is tinted along the HUD gradient.
 */
public final class VanillaSkin {
	/** A recoloured texture, rebuilt when the HUD hue or saturation changes. */
	private record Skin(Identifier base, Identifier edges, Identifier glow, int width, int height, int key) {
	}

	private static final Map<Identifier, Skin> SKINS = new HashMap<>();
	private static final int PANEL = 0xF0120508, SLOT = 0xFF2C0E17, HOLE = 0xFF0A0204;

	private VanillaSkin() {
	}

	private static int key() {
		// While colour changing, the dark layer keeps the first hue; only the edges move.
		return (Math.round(Theme.hudHueA.getValue()) * 100 + Math.round(Theme.saturation.getValue() * 100)) * 16
				+ Math.round(Theme.neonBloom.getValue());
	}

	private static int dark(int argb) {
		return Theme.still(argb);
	}

	// ---- containers

	/** Draws the themed version of a container texture; false leaves vanilla to draw it. */
	public static boolean container(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier texture, int x,
			int y, float u, float v, int width, int height, int textureWidth, int textureHeight) {
		String path = texture.getPath();
		if (!texture.getNamespace().equals("minecraft") || !path.startsWith("textures/gui/"))
			return false;
		if (backdrop(graphics, path, x, y, width, height))
			return true;
		if (!path.startsWith("textures/gui/container/") && !path.equals("textures/gui/recipe_book.png")
				&& !path.equals("textures/gui/advancements/window.png"))
			return false;
		Skin skin = skin(texture);
		if (skin == null)
			return false;
		graphics.blit(pipeline, skin.base, x, y, u, v, width, height, textureWidth, textureHeight);
		if (Theme.neon.getValue()) {
			int alpha = Math.min(255, (int) (Theme.neonBright.getValue() * 200));
			for (int sx = 0; sx < width; sx += 8)
				graphics.blit(pipeline, skin.glow, x + sx, y, u + sx, v, Math.min(8, width - sx), height, textureWidth,
						textureHeight, Theme.hud((x + sx) * 2 + y) & 0xFFFFFF | alpha << 24);
		}
		for (int sx = 0; sx < width; sx += 8)
			graphics.blit(pipeline, skin.edges, x + sx, y, u + sx, v, Math.min(8, width - sx), height, textureWidth,
					textureHeight, Theme.hud((x + sx) * 2 + y));
		Theme.glare(Theme.on(graphics), x, y, width, height, 3, scale(), false);
		return true;
	}

	/** Game GUI units to the window units the glare runs in. */
	private static float scale() {
		return MC.getWindow().getGuiScale();
	}

	/** Creative inventory tabs are sprites; theme them too. */
	public static boolean sprite(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite, int x,
			int y, int width, int height) {
		if (!sprite.getNamespace().equals("minecraft"))
			return false;
		String path = sprite.getPath();
		if (path.equals("hud/hotbar"))
			hotbar(graphics, x, y);
		else if (path.equals("hud/hotbar_selection"))
			outline(graphics, x, y, width, height, 2, 255);
		else if (path.equals("hud/hotbar_offhand_left"))
			slot(graphics, x, y + 1, 22);
		else if (path.equals("hud/hotbar_offhand_right"))
			slot(graphics, x + 7, y + 1, 22);
		else if (path.startsWith("container/creative_inventory/tab_")) {
			Skin skin = skin(Identifier.fromNamespaceAndPath("minecraft", "textures/gui/sprites/" + path + ".png"));
			if (skin == null)
				return false;
			graphics.blit(pipeline, skin.base, x, y, 0, 0, width, height, skin.width, skin.height);
			graphics.blit(pipeline, skin.edges, x, y, 0, 0, width, height, skin.width, skin.height,
					Theme.hud(x * 2 + y));
		} else
			return false;
		return true;
	}

	private static Skin skin(Identifier source) {
		int key = key() * 2 + (Theme.hudCycle.getValue() ? 1 : 0);
		Skin skin = SKINS.get(source);
		if (skin != null && skin.key == key)
			return skin;
		try (InputStream in = MC.getResourceManager().getResource(source).orElseThrow().open();
				NativeImage image = NativeImage.read(in)) {
			int w = image.getWidth(), h = image.getHeight();
			String name = source.getPath().replace("textures/gui/", "").replace(".png", "");
			Identifier baseId = Identifier.fromNamespaceAndPath("aoba", "dynamic/skin/" + name);
			Identifier edgeId = Identifier.fromNamespaceAndPath("aoba", "dynamic/skin_edges/" + name);
			DynamicTexture base = new DynamicTexture(() -> "aoba_skin", w, h, true);
			DynamicTexture edges = new DynamicTexture(() -> "aoba_skin_edges", w, h, true);
			for (int y = 0; y < h; y++)
				for (int x = 0; x < w; x++)
					recolour(image, x, y, base.getPixels(), edges.getPixels());
			Identifier glowId = Identifier.fromNamespaceAndPath("aoba", "dynamic/skin_glow/" + name);
			DynamicTexture glow = new DynamicTexture(() -> "aoba_skin_glow", w, h, true);
			bloom(edges.getPixels(), glow.getPixels(), Math.round(Theme.neonBloom.getValue()));
			base.upload();
			edges.upload();
			glow.upload();
			MC.getTextureManager().register(glowId, glow);
			MC.getTextureManager().register(baseId, base);
			MC.getTextureManager().register(edgeId, edges);
			skin = new Skin(baseId, edgeId, glowId, w, h, key);
			SKINS.put(source, skin);
			return skin;
		} catch (Exception e) {
			com.mojang.logging.LogUtils.getLogger().warn("Could not theme {}", source, e);
			return null;
		}
	}

	/** Blurs the edge layer into the soft light around it. */
	private static void bloom(NativeImage edges, NativeImage glow, int radius) {
		int w = edges.getWidth(), h = edges.getHeight();
		float[] light = new float[w * h];
		for (int y = 0; y < h; y++)
			for (int x = 0; x < w; x++)
				light[y * w + x] = edges.getPixel(x, y) >>> 24;
		for (int pass = 0; pass < 2; pass++) {
			light = blur(light, w, h, radius, 1, w);
			light = blur(light, w, h, radius, w, h);
		}
		for (int y = 0; y < h; y++)
			for (int x = 0; x < w; x++)
				glow.setPixel(x, y, Math.min(255, (int) (light[y * w + x] * 1.8f)) << 24 | 0xFFFFFF);
	}

	/** A box blur along one axis: {@code step} apart, {@code length} to a line. */
	private static float[] blur(float[] in, int w, int h, int radius, int step, int length) {
		float[] out = new float[in.length];
		for (int i = 0; i < in.length; i++) {
			int at = step == 1 ? i % w : i / w;
			float sum = 0;
			for (int k = Math.max(-radius, -at); k <= Math.min(radius, length - 1 - at); k++)
				sum += in[i + k * step];
			out[i] = sum / (radius * 2 + 1);
		}
		return out;
	}

	/** Grey vanilla shades become dark fills and coloured edges; anything coloured is kept. */
	private static void recolour(NativeImage image, int x, int y, NativeImage base, NativeImage edges) {
		int argb = image.getPixel(x, y);
		int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
		int fill = argb, edge = 0;
		if ((argb >>> 24) > 200 && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 12) {
			if (flat(image, x, y)) { // Only lines get the accent; areas stay dark.
				fill = dark(r < 20 ? HOLE : r >= 120 && r < 160 ? SLOT : PANEL);
			} else if (r >= 250) { // Lit edge.
				fill = dark(PANEL);
				edge = 0x70FFFFFF;
			} else if (r >= 160) { // Panel.
				fill = dark(PANEL);
			} else if (r >= 120) { // Slot.
				fill = dark(SLOT);
			} else if (r >= 60) { // Shadow.
				fill = dark(PANEL);
				edge = 0x60FFFFFF;
			} else if (r >= 20) { // Slot edge.
				fill = dark(PANEL);
				edge = 0x90FFFFFF;
			} else { // Outline.
				fill = dark(PANEL);
				edge = 0xE0FFFFFF;
			}
		}
		base.setPixel(x, y, fill);
		edges.setPixel(x, y, edge);
	}

	/** Whether a pixel sits inside a plain area rather than on a line. */
	private static boolean flat(NativeImage image, int x, int y) {
		if (x < 2 || y < 2 || x >= image.getWidth() - 2 || y >= image.getHeight() - 2)
			return false;
		int argb = image.getPixel(x, y);
		for (int i = 1; i <= 2; i++)
			if (image.getPixel(x - i, y) != argb || image.getPixel(x + i, y) != argb || image.getPixel(x, y - i) != argb
					|| image.getPixel(x, y + i) != argb)
				return false;
		return true;
	}

	/** Neon around the durability bar of an item in a slot. */
	public static void durability(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
		if (stack.isBarVisible())
			Theme.glow(Theme.on(graphics), x + 2, y + 13, stack.getBarWidth(), 1, 0xFF000000 | stack.getBarColor(), 0.6f);
	}

	// ---- menu widgets

	/** Set while a vanilla icon is redrawn with a tint, so it is not themed twice. */
	private static boolean tinting;

	/** Draws a menu widget sprite in the client design; false leaves vanilla to draw it. */
	public static boolean widget(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite, int x,
			int y, int width, int height, float alpha) {
		if (tinting || !sprite.getNamespace().equals("minecraft"))
			return false;
		String path = sprite.getPath();
		if (path.startsWith("hud/"))
			return false;
		boolean lit = path.endsWith("highlighted") || path.endsWith("selected"), off = path.endsWith("disabled");

		if (path.startsWith("widget/button") || path.startsWith("widget/realms_button")
				|| path.startsWith("friends/button"))
			panel(graphics, x, y, width, height, lit, off, width >= 98, alpha);
		else if (path.startsWith("widget/slider_handle"))
			block(graphics, x, y, width, height, lit, alpha);
		else if (path.startsWith("widget/slider") || path.contains("text_field"))
			panel(graphics, x, y, width, height, lit, off, false, alpha);
		else if (path.startsWith("widget/checkbox")) {
			panel(graphics, x, y, width, height, path.endsWith("highlighted"), false, false, alpha);
			if (path.contains("selected"))
				block(graphics, x + 4, y + 4, width - 8, height - 8, true, alpha);
		} else if (path.startsWith("widget/tab")) {
			panel(graphics, x, y, width, height, path.contains("highlighted") || path.contains("selected"), false,
					false, alpha);
			if (path.contains("selected"))
				block(graphics, x + 4, y + height - 3, width - 8, 2, true, alpha);
		} else if (path.equals("recipe_book/button") || path.equals("recipe_book/button_highlighted"))
			bookButton(graphics, x, y, width, height, lit, alpha);
		else if (path.equals("widget/scroller_background"))
			graphics.fill(x, y, x + width, y + height, fade(Theme.shade(0xC8120508, false), alpha));
		else if (path.endsWith("scroller") || path.endsWith("scroller_disabled"))
			block(graphics, x, y, width, height, !off, alpha);
		else if (path.equals("tooltip/background")) // The sprite has a wide clear margin.
			graphics.fill(x + 8, y + 8, x + width - 8, y + height - 8, fade(Theme.shade(0xF4120508, false), alpha));
		else if (path.equals("tooltip/frame"))
			outline(graphics, x + 9, y + 9, width - 18, height - 18, 1, (int) (255 * alpha));
		else if (path.equals("popup/background") || path.startsWith("friends/background")
				|| path.equals("friends/toast_background") || path.equals("social_interactions/background")
				|| path.equals("recipe_book/overlay_recipe") || path.startsWith("container/inventory/effect_background")
				|| path.equals("container/bundle/slot_background") || path.equals("toast/advancement")
				|| path.equals("toast/recipe") || path.equals("toast/system") || path.equals("toast/tutorial")
				|| path.equals("toast/now_playing"))
			panel(graphics, x, y, width, height, false, false, width >= 98, alpha);
		else if (path.startsWith("recipe_book/slot_"))
			panel(graphics, x, y, width, height, !path.contains("uncraftable"), path.contains("uncraftable"), false,
					alpha);
		else if (path.startsWith("recipe_book/tab") || path.equals("gamemode_switcher/slot")
				|| path.startsWith("container/stonecutter/recipe")
				|| path.startsWith("container/enchanting_table/enchantment_slot")
				|| path.startsWith("container/beacon/button") || path.startsWith("container/loom/pattern"))
			panel(graphics, x, y, width, height, lit, off, false, alpha);
		else if (path.equals("gamemode_switcher/selection"))
			outline(graphics, x, y, width, height, 2, (int) (255 * alpha));
		else if (path.startsWith("widget/page_") || path.startsWith("widget/cross_button")
				|| path.endsWith("locked_button") || path.contains("locked_button_")
				|| path.startsWith("recipe_book/") || path.startsWith("social_interactions/"))
			tinted(graphics, pipeline, sprite, x, y, width, height, alpha);
		else
			return false;
		return true;
	}

	/** The recipe book button: an open book drawn for a 20 by 18 button. */
	private static void bookButton(GuiGraphicsExtractor graphics, int x, int y, int width, int height, boolean lit,
			float alpha) {
		panel(graphics, x, y, width, height, lit, false, false, alpha);
		int left = x + width / 2 - 7, top = y + height / 2 - 5;
		int page = fade(lit ? 0xFFFFF4E4 : 0xFFE8DCC8, alpha), ink = fade(Theme.shade(0xFF5A2A34, false), alpha);
		// Two pages, dipping toward the spine.
		graphics.fill(left + 1, top, left + 6, top + 8, page);
		graphics.fill(left + 8, top, left + 13, top + 8, page);
		graphics.fill(left + 6, top + 1, left + 8, top + 9, page);
		for (int line = top + 2; line <= top + 6; line += 2) {
			graphics.fill(left + 2, line, left + 5, line + 1, ink);
			graphics.fill(left + 9, line, left + 12, line + 1, ink);
		}
		// The cover under and beside them, in the gradient.
		for (int sx = 0; sx < 14; sx += 2) {
			int color = fade(colour(left + sx, top, 255), alpha);
			int drop = sx >= 6 && sx < 8 ? 1 : 0;
			graphics.fill(left + sx, top + 8 + drop, left + sx + 2, top + 10 + drop, color);
		}
		graphics.fill(left, top + 1, left + 1, top + 8, fade(colour(left, top, 255), alpha));
		graphics.fill(left + 13, top + 1, left + 14, top + 8, fade(colour(left + 13, top, 255), alpha));
		graphics.fill(left + 6, top + 1, left + 8, top + 2, ink);
		graphics.fill(left + 7, top + 2, left + 8, top + 9, ink);
	}

	/** Icons keep their shape and shading and take on the theme colour. */
	private static void tinted(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite, int x, int y,
			int width, int height, float alpha) {
		tinting = true;
		try {
			graphics.blitSprite(pipeline, sprite, x, y, width, height,
					fade(Theme.hud(x * 2 + y) | 0xFF000000, alpha));
		} finally {
			tinting = false;
		}
	}

	/** The framed dark box every button, field and popup is made of. */
	public static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, boolean lit,
			boolean off, boolean brackets, float alpha) {
		int edge = off ? 0x60 : lit ? 0xFF : 0xB0;

		// The corners are left out for a slightly rounded shape.
		int fill = fade(Theme.shade(lit ? 0xE8361019 : 0xD8120508, false), alpha);
		graphics.fill(x + 1, y, x + width - 1, y + height, fill);
		graphics.fill(x, y + 1, x + 1, y + height - 1, fill);
		graphics.fill(x + width - 1, y + 1, x + width, y + height - 1, fill);

		if (!off)
			Theme.glow(Theme.on(graphics), x, y, width, height, fade(colour(x + width / 2, y, 255), alpha),
					lit ? 1.5f : 0.75f);
		for (int sx = 1; sx < width - 1; sx += 4) {
			int color = fade(colour(x + sx, y, edge), alpha);
			int to = x + Math.min(width - 1, sx + 4);
			graphics.fill(x + sx, y, to, y + 1, color);
			graphics.fill(x + sx, y + height - 1, to, y + height, color);
		}
		graphics.fill(x, y + 1, x + 1, y + height - 1, fade(colour(x, y, edge), alpha));
		graphics.fill(x + width - 1, y + 1, x + width, y + height - 1, fade(colour(x + width, y, edge), alpha));

		// Corner brackets, as on the armor panel.
		int arm = Math.min(6, height / 3);
		for (int corner = 0; brackets && corner < 4; corner++) {
			boolean right = (corner & 1) != 0, bottom = corner > 1;
			int cx = right ? x + width - 3 : x + 2, cy = bottom ? y + height - 3 : y + 2;
			int color = fade(colour(cx, cy, off ? 0x60 : 0xFF), alpha);
			graphics.fill(right ? cx - arm + 1 : cx, cy, right ? cx + 1 : cx + arm, cy + 1, color);
			graphics.fill(cx, bottom ? cy - arm + 1 : cy, cx + 1, bottom ? cy + 1 : cy + arm, color);
		}
		if (alpha > 0.99f && !off)
			Theme.glare(Theme.on(graphics), x + 1, y + 1, width - 2, height - 2, 2, scale(), false);
	}

	/** A solid accent piece: slider handles, scroll bars and ticks. */
	private static void block(GuiGraphicsExtractor graphics, int x, int y, int width, int height, boolean lit,
			float alpha) {
		int color = fade(colour(x, y, lit ? 0xFF : 0xC0), alpha);
		Theme.glow(Theme.on(graphics), x, y, width, height, color, 0.75f);
		graphics.fill(x, y, x + width, y + height, color);
	}

	/** Sodium's teal accents, turned into the gradient; other colours stay. */
	public static int sodiumAccent(int argb, int x, int y) {
		int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
		if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 24)
			return argb;
		return colour(x, y, argb >>> 24);
	}

	/** A rectangle of Sodium's video settings, in the client's design. */
	public static void sodiumRect(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2, int argb) {
		int alpha = argb >>> 24, width = x2 - x1, height = y2 - y1;
		int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
		if (Math.max(r, Math.max(g, b)) >= 64 || alpha < 0x30) {
			graphics.fill(x1, y1, x2, y2, sodiumAccent(argb, x1 + width / 2, y1));
			return;
		}
		boolean lit = alpha >= 0xD0;
		// Rows and buttons get the framed look; large areas are only tinted.
		if (width >= 40 && height >= 14 && height <= 40)
			panel(graphics, x1, y1, width, height, lit, false, false, alpha < 0x80 ? 0.6f : 1f);
		else
			graphics.fill(x1, y1, x2, y2, Theme.shade(alpha << 24 | 0x1C080B, false));
	}

	private static int fade(int argb, float alpha) {
		return (argb & 0xFFFFFF) | (int) ((argb >>> 24) * Math.max(0, Math.min(1, alpha))) << 24;
	}

	// ---- menu backgrounds

	/** The dirt-like backdrops and separator strips of the menus. */
	private static boolean backdrop(GuiGraphicsExtractor graphics, String path, int x, int y, int width, int height) {
		Screen screen = MC.gui.screen();
		// The title and pause screens keep their own background.
		if (screen instanceof TitleScreen || screen instanceof PauseScreen)
			return false;
		if (path.endsWith("menu_list_background.png"))
			graphics.fill(x, y, x + width, y + height, Theme.shade(0x80120508, false));
		else if (path.endsWith("menu_background.png"))
			graphics.fill(x, y, x + width, y + height, Theme.shade(0x9C120508, false));
		else if (path.endsWith("tab_header_background.png"))
			graphics.fill(x, y, x + width, y + height, Theme.shade(0xE0120508, false));
		else if (path.endsWith("_separator.png")) {
			for (int sx = 0; sx < width; sx += 4)
				graphics.fill(x + sx, y, x + Math.min(width, sx + 4), y + 1, colour(x + sx, y, 0xE0));
			Theme.glow(Theme.on(graphics), x, y, width, 1, colour(x + width / 2, y, 255), 0.75f);
		} else
			return false;
		return true;
	}

	// ---- hotbar

	private static void hotbar(GuiGraphicsExtractor graphics, int x, int y) {
		graphics.fill(x, y, x + 182, y + 22, Theme.shade(0xC8120508, false));
		for (int i = 0; i < 9; i++) {
			graphics.fill(x + 2 + i * 20, y + 2, x + 20 + i * 20, y + 20, Theme.shade(0xB02C0E17, false));
			outline(graphics, x + 1 + i * 20, y + 1, 20, 20, 1, 90);
		}
		outline(graphics, x, y, 182, 22, 1, 255);
		Theme.glare(Theme.on(graphics), x, y, 182, 22, 2, scale(), false);
	}

	private static void slot(GuiGraphicsExtractor graphics, int x, int y, int size) {
		graphics.fill(x, y, x + size, y + size, Theme.shade(0xC8120508, false));
		outline(graphics, x, y, size, size, 1, 255);
	}

	/** A rectangle outline that follows the HUD gradient from left to right. */
	private static void outline(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int thick,
			int alpha) {
		Theme.glow(Theme.on(graphics), x, y, width, height, colour(x + width / 2, y, 255), alpha == 255 ? 1 : 0.4f);
		for (int sx = 0; sx < width; sx += 4) {
			int to = x + Math.min(width, sx + 4);
			int color = colour(x + sx, y, alpha);
			graphics.fill(x + sx, y, to, y + thick, color);
			graphics.fill(x + sx, y + height - thick, to, y + height, color);
		}
		graphics.fill(x, y + thick, x + thick, y + height - thick, colour(x, y, alpha));
		graphics.fill(x + width - thick, y + thick, x + width, y + height - thick, colour(x + width, y, alpha));
	}

	private static int colour(int x, int y, int alpha) {
		return (Theme.hud(x * 2 + y) & 0xFFFFFF) | alpha << 24;
	}
}
