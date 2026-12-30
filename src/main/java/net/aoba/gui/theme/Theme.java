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

	public static final FloatSetting hudHueA = hue("ui_theme_hud_hue_a", "HUD Color 1", RED);
	public static final FloatSetting hudHueB = hue("ui_theme_hud_hue_b", "HUD Color 2", GOLD_HUE);
	public static final BooleanSetting hudCycle = flag("ui_theme_hud_cycle", "HUD Color Changing", false);
	public static final BooleanSetting hudGradient = flag("ui_theme_hud_text", "Gradient HUD Text", true);
	public static final FloatSetting clientHueA = hue("ui_theme_client_hue_a", "Client Color 1", RED);
	public static final FloatSetting clientHueB = hue("ui_theme_client_hue_b", "Client Color 2", GOLD_HUE);
	public static final BooleanSetting clientCycle = flag("ui_theme_client_cycle", "Client Color Changing", false);
	public static final FloatSetting speed = FloatSetting.builder().id("ui_theme_speed")
			.displayName("Color Change Speed").description("Degrees of hue per second.").defaultValue(40f)
			.minValue(5f).maxValue(180f).step(5f).build();
	public static final FloatSetting brightness = FloatSetting.builder().id("ui_theme_brightness")
			.displayName("Color Brightness").description("Shared by every colour of the gradients.").defaultValue(0.72f)
			.minValue(0.5f).maxValue(0.85f).step(0.01f).build();
	public static final FloatSetting saturation = FloatSetting.builder().id("ui_theme_saturation")
			.displayName("Color Saturation").description("0 is grey.").defaultValue(0.16f).minValue(0f)
			.maxValue(0.22f).step(0.01f).build();

	/** Every setting of the theme, in menu order. */
	public static final List<Setting<?>> SETTINGS = List.of(hudHueA, hudHueB, hudCycle, hudGradient, clientHueA,
			clientHueB, clientCycle, speed, brightness, saturation);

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

	private static BooleanSetting flag(String id, String name, boolean value) {
		return BooleanSetting.builder().id(id).displayName(name).defaultValue(value).build();
	}

	public static void register() {
		SETTINGS.forEach(SettingManager::registerGlobalSetting);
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

	/** Client menu colour at a position. */
	public static int client(float position) {
		return accent(blend(position, clientHueA.getValue(), clientHueB.getValue(), clientCycle.getValue()));
	}

	/** A darker fill of the same gradient, for surfaces with light text on them. */
	public static int clientFill(float position) {
		return oklch(brightness.getValue() - 0.2f, saturation.getValue(),
				blend(position, clientHueA.getValue(), clientHueB.getValue(), clientCycle.getValue()));
	}

	private static int accent(float hue) {
		return oklch(brightness.getValue(), saturation.getValue(), hue);
	}

	/** The first hue of the HUD or the client, following colour changing. */
	private static float baseHue(boolean client) {
		float hue = client ? clientHueA.getValue() : hudHueA.getValue();
		if (client ? clientCycle.getValue() : hudCycle.getValue())
			hue += (float) (seconds() * speed.getValue());
		return hue % 360;
	}

	/** Turns one of the built-in dark reds into the same shade of the picked colour. */
	public static int shade(int argb, boolean client) {
		double[] lch = toOklch(argb);
		double chroma = lch[1] * Math.min(1.0, saturation.getValue() / 0.16);
		return (argb & 0xFF000000) | (oklch(lch[0], chroma, baseHue(client)) & 0xFFFFFF);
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
			renderer.drawShadowString(text.substring(done, next), at, y, solid(hud(at + y * 0.8f)), solid(SHADOW), 2, font);
			done = next;
		}
	}
}
