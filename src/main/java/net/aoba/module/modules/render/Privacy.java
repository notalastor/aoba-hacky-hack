package net.aoba.module.modules.render;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.aoba.Aoba;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.StringSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * For screenshots and streams: hides your name and skin, shows shifted coordinates, and
 * stops blocks being randomly rotated, which gives away where you are. Only your own screen
 * changes; nothing different is sent to the server.
 */
public class Privacy extends Module {
	private final BooleanSetting hideName = BooleanSetting.builder().id("privacy_name").displayName("Hide Name")
			.defaultValue(true).build();
	private final StringSetting alias = StringSetting.builder().id("privacy_alias").displayName("Shown Name")
			.defaultValue("You").build();
	private final BooleanSetting hideSkin = BooleanSetting.builder().id("privacy_skin").displayName("Hide Skins")
			.defaultValue(true).build();
	private final BooleanSetting fakeCoords = BooleanSetting.builder().id("privacy_coords")
			.displayName("Fake Coordinates").defaultValue(true).build();
	private final BooleanSetting letters = BooleanSetting.builder().id("privacy_letters")
			.displayName("Random Letters").description("Shows letters instead of X and Z. Needs Fake Coordinates.")
			.defaultValue(false).build();
	private final FloatSetting offsetX = FloatSetting.builder().id("privacy_offset_x").displayName("X Shift")
			.defaultValue(12000f).minValue(-100000f).maxValue(100000f).step(1000f).build();
	private final FloatSetting offsetZ = FloatSetting.builder().id("privacy_offset_z").displayName("Z Shift")
			.defaultValue(-7000f).minValue(-100000f).maxValue(100000f).step(1000f).build();
	private final BooleanSetting noRotation = BooleanSetting.builder().id("privacy_rotation")
			.displayName("No Block Rotations").defaultValue(true).onUpdate(v -> redraw()).build();

	/** Lines of the debug screen that carry a position. */
	private static final Pattern DEBUG = Pattern.compile("^(XYZ: |Block: |Chunk: |Targeted Block: |Targeted Fluid: )");
	private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");

	public Privacy() {
		super("Privacy");
		setCategory(Category.of("Render"));
		setDescription("Hides your name, skin, coordinates and block rotations on your screen.");
		addSettings(hideName, alias, hideSkin, fakeCoords, letters, offsetX, offsetZ, noRotation);
	}

	@Override
	public void onEnable() {
		redraw();
	}

	@Override
	public void onDisable() {
		redraw();
	}

	@Override
	public void onToggle() {
	}

	private static void redraw() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level != null && mc.levelRenderer != null)
			mc.levelRenderer.invalidateCompiledGeometry(mc.level, mc.options, mc.gameRenderer.mainCamera(),
					mc.getBlockColors());
	}

	private static Privacy active() {
		if (Aoba.getInstance() == null || Aoba.getInstance().moduleManager == null)
			return null;
		Privacy privacy = Aoba.getInstance().moduleManager.privacy;
		return privacy != null && privacy.state.getValue() ? privacy : null;
	}

	public static boolean hidesSkins() {
		Privacy p = active();
		return p != null && p.hideSkin.getValue();
	}

	public static boolean hidesRotations() {
		Privacy p = active();
		return p != null && p.noRotation.getValue();
	}

	/** X as it should be shown. */
	public static double x(double x) {
		Privacy p = active();
		return p != null && p.fakeCoords.getValue() ? x + p.offsetX.getValue().intValue() : x;
	}

	public static double z(double z) {
		Privacy p = active();
		return p != null && p.fakeCoords.getValue() ? z + p.offsetZ.getValue().intValue() : z;
	}

	public static String coords(BlockPos pos) {
		return blockX(pos.getX()) + " " + pos.getY() + " " + blockZ(pos.getZ());
	}

	/** A block X ready to be written: as it is, shifted, or letters. */
	public static String blockX(int x) {
		return scrambles() ? letters(x, 'x') : Integer.toString((int) x(x));
	}

	public static String blockZ(int z) {
		return scrambles() ? letters(z, 'z') : Integer.toString((int) z(z));
	}

	/** The same with one decimal. */
	public static String exactX(double x) {
		return scrambles() ? letters((int) Math.floor(x), 'x') : String.format("%.1f", x(x));
	}

	public static String exactZ(double z) {
		return scrambles() ? letters((int) Math.floor(z), 'z') : String.format("%.1f", z(z));
	}

	private static boolean scrambles() {
		Privacy p = active();
		return p != null && p.fakeCoords.getValue() && p.letters.getValue();
	}

	/** New every launch, so letters cannot be matched to numbers from another session. */
	private static final long SALT = new java.security.SecureRandom().nextLong();

	/** Random capitals, the same for the same value so the text does not flicker. */
	private static String letters(int value, char axis) {
		java.util.Random random = new java.util.Random(SALT ^ ((long) value * 0x9E3779B97F4A7C15L + axis));
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < 5; i++)
			out.append((char) ('A' + random.nextInt(26)));
		return out.toString();
	}

	/** Every piece of text drawn passes through here. */
	public static String filter(String text) {
		Privacy p = active();
		if (p == null || text == null || text.isEmpty())
			return text;
		if (p.hideName.getValue()) {
			String name = Minecraft.getInstance().getUser().getName();
			if (name.length() > 2 && text.contains(name))
				text = text.replace(name, p.alias.getValue());
		}
		if (p.fakeCoords.getValue() && DEBUG.matcher(text).find())
			text = shift(text);
		return text;
	}

	/** Shifts the first and last numbers of a position line: x and z. */
	private static String shift(String line) {
		int colon = line.indexOf(": ") + 2;
		String head = line.substring(0, colon), rest = line.substring(colon);
		StringBuilder out = new StringBuilder(head);
		Matcher matcher = NUMBER.matcher(rest);
		int index = 0, last = 0;
		// Chunk lines count in chunks.
		int scale = head.startsWith("Chunk") ? 16 : 1;
		while (matcher.find()) {
			out.append(rest, last, matcher.start());
			String number = matcher.group();
			if ((index == 0 || index == 2) && scrambles()) {
				number = letters((int) Math.floor(Double.parseDouble(number)), index == 0 ? 'x' : 'z');
			} else if (index == 0 || index == 2) {
				Privacy p = active();
				double add = (index == 0 ? p.offsetX : p.offsetZ).getValue().intValue() / scale;
				double value = Double.parseDouble(number) + add;
				number = number.contains(".") ? String.format(java.util.Locale.ROOT, "%.3f", value)
						: Long.toString((long) value);
			}
			out.append(number);
			last = matcher.end();
			index++;
		}
		return out.append(rest.substring(last)).toString();
	}
}
