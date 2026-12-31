package net.aoba.gui.theme;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.aoba.gui.GuiManager;
import net.aoba.gui.colors.Color;
import net.aoba.managers.SettingManager;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.Setting;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Two-colour gradients for the HUD and the client menu. Colours are built in
 * OKLCh with one shared lightness and chroma, so every point of a gradient has
 * the same brightness whatever hues are picked.
 */
public final class Theme {
	/** The default hues: the client's red running into gold. */
	private static final float RED = 20, GOLD_HUE = 85;
	/** Width of one colour A to colour B run, in screen units. */
	private static final float SPAN = 260;

	public static final BooleanSetting linked = flag("ui_theme_linked", "Same Colors Everywhere", true);
	public static final FloatSetting hudHueA = hue("ui_theme_hud_hue_a", "Color 1", RED);
	public static final FloatSetting hudHueB = hue("ui_theme_hud_hue_b", "Color 2", GOLD_HUE);
	public static final BooleanSetting hudCycle = flag("ui_theme_hud_cycle", "Color Changing", false);
	public static final BooleanSetting hudGradient = flag("ui_theme_hud_text", "Gradient HUD Text", true);
	public static final FloatSetting clientHueA = hue("ui_theme_client_hue_a", "Client Menu Color 1", RED);
	public static final FloatSetting clientHueB = hue("ui_theme_client_hue_b", "Client Menu Color 2", GOLD_HUE);
	public static final BooleanSetting clientCycle = flag("ui_theme_client_cycle", "Client Menu Color Changing", false);
	public static final FloatSetting speed = FloatSetting.builder().id("ui_theme_speed")
			.displayName("Color Change Speed").description("Degrees of hue per second.").defaultValue(40f)
			.minValue(5f).maxValue(180f).step(5f).build();
	public static final FloatSetting brightness = FloatSetting.builder().id("ui_theme_brightness")
			.displayName("Color Brightness").description("Shared by every colour of the gradients.").defaultValue(0.72f)
			.minValue(0.5f).maxValue(0.85f).step(0.01f).build();
	public static final FloatSetting saturation = FloatSetting.builder().id("ui_theme_saturation")
			.displayName("Color Saturation").description("0 is grey.").defaultValue(0.16f).minValue(0f)
			.maxValue(0.22f).step(0.01f).build();

	public static final BooleanSetting neon = flag("ui_neon", "Neon Glow", false);
	public static final FloatSetting neonBright = number("ui_neon_bright", "Neon Brightness", 0.8f, 0.1f, 1.5f, 0.1f);
	public static final FloatSetting neonBloom = number("ui_neon_bloom", "Neon Bloom", 4f, 1f, 8f, 1f);
	public static final BooleanSetting glare = flag("ui_glare", "Moving Glare", false);
	public static final FloatSetting glareSize = number("ui_glare_size", "Glare Size", 140f, 20f, 500f, 10f);
	public static final FloatSetting glareSpeed = number("ui_glare_speed", "Glare Speed", 600f, 100f, 2500f, 50f);
	public static final FloatSetting glareBright = number("ui_glare_bright", "Glare Brightness", 0.3f, 0.05f, 0.8f, 0.05f);

	/** The neon and glare settings, in menu order. */
	public static final List<Setting<?>> EFFECTS = List.of(neon, neonBright, neonBloom, glare, glareSize, glareSpeed,
			glareBright);

	/** Every setting of the theme, in menu order. */
	public static final List<Setting<?>> SETTINGS = List.of(linked, hudHueA, hudHueB, hudCycle, hudGradient,
			clientHueA, clientHueB, clientCycle, speed, brightness, saturation);

	private static final Map<Integer, Shader> SOLIDS = new HashMap<>();

	/** Keeps HUD text readable against the sky. */
	public static final int SHADOW = 0xB0000000;

	private Theme() {
	}

	private static FloatSetting hue(String id, String name, float value) {
		return FloatSetting.builder().id(id).displayName(name)
				.description("Hue: 20 red, 85 gold, 145 green, 250 blue, 320 purple.").defaultValue(value)
				.minValue(0f).maxValue(360f).step(5f).build();
	}

	private static FloatSetting number(String id, String name, float value, float min, float max, float step) {
		return FloatSetting.builder().id(id).displayName(name).defaultValue(value).minValue(min).maxValue(max)
				.step(step).build();
	}

	private static BooleanSetting flag(String id, String name, boolean value) {
		return BooleanSetting.builder().id(id).displayName(name).defaultValue(value).build();
	}

	public static void register() {
		SETTINGS.forEach(SettingManager::registerGlobalSetting);
		EFFECTS.forEach(SettingManager::registerGlobalSetting);
	}

	// ---- colours

	/** Where a screen position falls between colour 1 (0) and colour 2 (1). */
	private static float wave(float position, boolean moving) {
		double t = position / SPAN + (moving ? seconds() * speed.getValue() / 180.0 : 0);
		double f = t - Math.floor(t / 2) * 2;
		return (float) (f > 1 ? 2 - f : f);
	}

	private static double seconds() {
		return (System.currentTimeMillis() % 3_600_000L) / 1000.0;
	}

	private static float blend(float position, float a, float b, boolean cycle) {
		float turn = ((b - a) % 360 + 540) % 360 - 180; // The short way round.
		float hue = a + turn * wave(position, cycle);
		if (cycle)
			hue += (float) (seconds() * speed.getValue());
		return ((hue % 360) + 360) % 360;
	}

	/** HUD colour at a screen position. */
	public static int hud(float position) {
		return accent(blend(position, hudHueA.getValue(), hudHueB.getValue(), hudCycle.getValue()));
	}

	/** Whether the client menu shows the same pair of colours as everything else. */
	public static boolean isClientOnly(Setting<?> setting) {
		return setting == clientHueA || setting == clientHueB || setting == clientCycle;
	}

	private static float hueA(boolean client) {
		return (client && !linked.getValue() ? clientHueA : hudHueA).getValue();
	}

	private static float hueB(boolean client) {
		return (client && !linked.getValue() ? clientHueB : hudHueB).getValue();
	}

	private static boolean cycles(boolean client) {
		return (client && !linked.getValue() ? clientCycle : hudCycle).getValue();
	}

	/** Client menu colour at a position. */
	public static int client(float position) {
		return accent(blend(position, hueA(true), hueB(true), cycles(true)));
	}

	/** A darker fill of the same gradient, for surfaces with light text on them. */
	public static int clientFill(float position) {
		return oklch(brightness.getValue() - 0.2f, saturation.getValue(),
				blend(position, hueA(true), hueB(true), cycles(true)));
	}

	private static int accent(float hue) {
		return oklch(brightness.getValue(), saturation.getValue(), hue);
	}

	/** The first hue of the HUD or the client, following colour changing. */
	private static float baseHue(boolean client) {
		float hue = hueA(client);
		if (cycles(client))
			hue += (float) (seconds() * speed.getValue());
		return hue % 360;
	}

	/** Turns one of the built-in dark reds into the same shade of the picked colour. */
	public static int shade(int argb, boolean client) {
		double[] lch = toOklch(argb);
		double chroma = lch[1] * Math.min(1.0, saturation.getValue() / 0.16);
		return (argb & 0xFF000000) | (oklch(lch[0], chroma, baseHue(client)) & 0xFFFFFF);
	}

	/** {@link #shade} for the HUD that holds still while the colours are changing. */
	public static int still(int argb) {
		double[] lch = toOklch(argb);
		double chroma = lch[1] * Math.min(1.0, saturation.getValue() / 0.16);
		return (argb & 0xFF000000) | (oklch(lch[0], chroma, hudHueA.getValue()) & 0xFFFFFF);
	}

	/** OKLCh to opaque ARGB; chroma is lowered until the colour fits the screen. */
	public static int oklch(double l, double c, double degrees) {
		double h = Math.toRadians(degrees);
		for (int i = 0;; i++) {
			double a = c * Math.cos(h), b = c * Math.sin(h);
			double x = l + 0.3963377774 * a + 0.2158037573 * b;
			double y = l - 0.1055613458 * a - 0.0638541728 * b;
			double z = l - 0.0894841775 * a - 1.2914855480 * b;
			x = x * x * x;
			y = y * y * y;
			z = z * z * z;
			double r = 4.0767416621 * x - 3.3077115913 * y + 0.2309699292 * z;
			double g = -1.2684380046 * x + 2.6097574011 * y - 0.3413193965 * z;
			double bl = -0.0041960863 * x - 0.7034186147 * y + 1.7076147010 * z;
			boolean fits = r >= -0.001 && r <= 1.001 && g >= -0.001 && g <= 1.001 && bl >= -0.001 && bl <= 1.001;
			if (fits || i >= 40)
				return 0xFF000000 | channel(r) << 16 | channel(g) << 8 | channel(bl);
			c *= 0.92;
		}
	}

	private static int channel(double linear) {
		double v = Math.max(0, Math.min(1, linear));
		v = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
		return (int) Math.round(v * 255);
	}

	private static double[] toOklch(int argb) {
		double r = linear((argb >> 16) & 255), g = linear((argb >> 8) & 255), b = linear(argb & 255);
		double x = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
		double y = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
		double z = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
		double l = 0.2104542553 * x + 0.7936177850 * y - 0.0040720468 * z;
		double a = 1.9779984951 * x - 2.4285922050 * y + 0.4505937099 * z;
		double bb = 0.0259040371 * x + 0.7827717662 * y - 0.8086757660 * z;
		return new double[] { l, Math.hypot(a, bb), Math.toDegrees(Math.atan2(bb, a)) };
	}

	private static double linear(int value) {
		double v = value / 255.0;
		return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
	}

	// ---- neon and glare

	/** Fills a rectangle, whatever is drawing. */
	public interface Rects {
		void fill(float x, float y, float width, float height, int argb);
	}

	public static Rects on(Renderer2D renderer) {
		return (x, y, w, h, c) -> renderer.drawBox(x, y, w, h, solid(c));
	}

	public static Rects on(GuiGraphicsExtractor graphics) {
		return (x, y, w, h, c) -> graphics.fill(Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h), c);
	}

	private static int withAlpha(int argb, float alpha) {
		// Coarse steps keep the number of cached shaders small.
		return (argb & 0xFFFFFF) | (Math.max(0, Math.min(255, (int) (alpha * 255))) & 0xFC) << 24;
	}

	private static int glowAlpha(int argb, int ring, int rings) {
		float fade = 1 - (ring - 1f) / rings;
		return withAlpha(argb, neonBright.getValue() * 0.4f * fade * fade);
	}

	/** Light bleeding out of a box, drawn as fading rings. */
	public static void glow(Renderer2D renderer, float x, float y, float w, float h, float radius, int argb) {
		if (!neon.getValue())
			return;
		int rings = Math.round(neonBloom.getValue());
		for (int k = 1; k <= rings; k++)
			renderer.drawRoundedBoxOutline(x - k, y - k, w + k * 2, h + k * 2, radius + k, 1,
					solid(glowAlpha(argb, k, rings)));
	}

	/** The same for the hotbar and slots, which are drawn by the game. */
	public static void glow(Rects out, int x, int y, int w, int h, int argb, float strength) {
		if (!neon.getValue())
			return;
		int rings = Math.max(1, Math.round(neonBloom.getValue() * strength));
		for (int k = 1; k <= rings; k++) {
			int color = glowAlpha(argb, k, rings);
			out.fill(x - k, y - k, w + k * 2, 1, color);
			out.fill(x - k, y + h + k - 1, w + k * 2, 1, color);
			out.fill(x - k, y - k + 1, 1, h + k * 2 - 2, color);
			out.fill(x + w + k - 1, y - k + 1, 1, h + k * 2 - 2, color);
		}
	}

	/** How strongly the moving glare lights a point on screen, 0 to 1. */
	public static float shine(float x, float y) {
		if (!glare.getValue())
			return 0;
		float half = glareSize.getValue() / 2;
		float t = 1 - Math.abs(x + y * 0.6f - glareHead()) / half;
		return t > 0 ? t * t : 0;
	}

	private static float glareHead() {
		double run = 3000 + glareSize.getValue();
		return (float) (seconds() * glareSpeed.getValue() % run) - glareSize.getValue() / 2;
	}

	/**
	 * The part of the glare crossing a box: a slanted band that runs from the first
	 * colour into the second, like an aurora. {@code unit} turns the box's
	 * coordinates into screen ones.
	 */
	public static void glare(Rects out, float x, float y, float w, float h, float cell, float unit, boolean client) {
		if (!glare.getValue())
			return;
		float half = glareSize.getValue() / 2, head = glareHead(), strength = glareBright.getValue();
		for (float cy = y; cy < y + h; cy += cell) {
			float high = Math.min(cell, y + h - cy);
			float middle = (cy + high / 2) * unit * 0.6f;
			float from = (head - half - middle) / unit, to = (head + half - middle) / unit;
			if (to < x || from > x + w)
				continue;
			// Cells stay on one grid so that the band does not shimmer as it moves.
			float first = x + (float) Math.floor(Math.max(0, from - x) / cell) * cell;
			for (float cx = first; cx < Math.min(x + w, to); cx += cell) {
				float wide = Math.min(cell, x + w - cx);
				float offset = ((cx + wide / 2) * unit + middle - head) / half;
				float t = 1 - Math.abs(offset);
				if (t <= 0)
					continue;
				float along = 130 * (offset + 1);
				int color = mixWhite(client ? client(along) : hud(along), t * t * 0.6f);
				int argb = withAlpha(color, strength * t * t);
				if (argb >>> 24 > 0)
					out.fill(cx, cy, wide, high, argb);
			}
		}
	}

	private static int mixWhite(int argb, float amount) {
		int out = argb & 0xFF000000;
		for (int shift = 0; shift < 24; shift += 8) {
			int value = (argb >> shift) & 255;
			out |= (int) (value + (255 - value) * amount) << shift;
		}
		return out;
	}

	// ---- drawing

	public static Shader solid(int argb) {
		if (SOLIDS.size() > 4000)
			SOLIDS.clear();
		return SOLIDS.computeIfAbsent(argb, c -> Shader.solid(color(c)));
	}

	public static Color color(int argb) {
		return new Color((argb >> 16) & 255, (argb >> 8) & 255, argb & 255, (argb >>> 24) & 255);
	}

	/** How wide {@link Renderer2D#drawString} draws a text: it uses a scale of two. */
	public static float width(String text, Font font) {
		return Renderer2D.getStringWidth(text, font) * 2;
	}

	/** HUD text, coloured letter by letter along the gradient. */
	public static void hudText(Renderer2D renderer, String text, float x, float y, Font font) {
		if (!hudGradient.getValue()) {
			renderer.drawShadowString(text, x, y, GuiManager.foregroundColor.getValue(), solid(SHADOW), 2, font);
			return;
		}
		int done = 0;
		while (done < text.length()) {
			int next = done + Character.charCount(text.codePointAt(done));
			float at = x + width(text.substring(0, done), font);
			glowText(renderer, text.substring(done, next), at, y, hud(at + y * 0.8f), font);
			done = next;
		}
	}

	/** Text with a shadow, or with a halo of its own colour when neon is on. */
	public static void glowText(Renderer2D renderer, String text, float x, float y, int argb, Font font) {
		int color = mixWhite(argb, shine(x, y) * 0.8f);
		if (!neon.getValue()) {
			renderer.drawShadowString(text, x, y, solid(color), solid(SHADOW), 2, font);
			return;
		}
		renderer.drawStringWithScale(text, x + 2, y + 2, solid(SHADOW), 2, font);
		Shader halo = solid(withAlpha(argb, neonBright.getValue() * 0.18f));
		float spread = 1 + neonBloom.getValue() * 0.35f;
		for (int i = 0; i < 8; i++) {
			double a = Math.PI / 4 * i;
			renderer.drawStringWithScale(text, x + (float) Math.cos(a) * spread, y + (float) Math.sin(a) * spread, halo,
					2, font);
		}
		renderer.drawStringWithScale(text, x, y, solid(color), 2, font);
	}
}
