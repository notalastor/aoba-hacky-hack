package net.aoba.gui.screens;

import net.aoba.gui.theme.Theme;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.utils.types.MouseButton;
import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.GuiSfx;
import net.aoba.gui.colors.Color;
import net.aoba.gui.navigation.HudWindow;
import net.aoba.gui.screens.ModulePanel.Ui;
import net.aoba.gui.types.Rectangle;
import net.aoba.managers.SettingManager;
import net.aoba.module.AntiCheat;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.Setting;
import net.aoba.settings.types.BlocksSetting;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.ColorSetting;
import net.aoba.settings.types.EntitiesSetting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.FontSetting;
import net.aoba.settings.types.HotbarSetting;
import net.aoba.settings.types.IntegerSetting;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.settings.types.RangeSetting;
import net.aoba.settings.types.ShaderSetting;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.input.Keybind;
import net.aoba.utils.types.Range;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

/**
 * The client menu: tabs, a sidebar and cards in three columns. Clicking a card
 * opens its settings underneath. Laid out in its own units and scaled to fit
 * the window.
 */
public class AobaClickScreen extends Screen {
	static final float W = 920, H = 500;
	static final float SIDE = 156, TOP = 100;
	static final float CARD_W = 240, GAP = 8, HEAD = 46, INNER = CARD_W - 20;
	static final int COLUMNS = 3, LIST_ROWS = 6;

	static final Map<Integer, Shader> SHADERS = new HashMap<>();
	static final int VOID = 0xF8120508, BAR = 0xFF17070B, CARD = 0xFF1F0A10, CARD_HOVER = 0xFF2C0E17,
			LINE = 0xFF48131F, TRACK = 0xFF3A0D14, CRIMSON = 0xFFC1121F, PINK = 0xFFFF2D75, GOLD = 0xFFE6B422,
			BONE = 0xFFF4E9DC, FADED = 0xFF9A7B76;

	static final String TOOLS = "Tools", HUD = "HUD", SETTINGS = "Settings";

	/** Remembered between openings. */
	static String page;
	static final Set<String> expanded = new HashSet<>();
	static final Map<String, String> listSearch = new HashMap<>();

	record Hit(String id, float x, float y, float w, float h, Runnable action, Runnable right) {
	}

	/** One box in the grid. {@code on} is null when there is nothing to switch. */
	record Card(String key, String title, String status, Boolean on, Runnable flip, Consumer<Panel> body) {
	}

	static final int[] PALETTE = { CRIMSON, PINK, GOLD, BONE, 0xFF3CC878, 0xFF46A0FF, 0xFFA45CFF, VOID };
	final Map<String, Integer> swatchIndex = new HashMap<>();

	static class Ember {
		float x, y, speed, size, phase;
	}

	final List<Hit> hits = new ArrayList<>();
	final Map<String, Float> anim = new HashMap<>();
	final Ember[] embers = new Ember[46];
	final Random random = new Random();

	Renderer2D renderer;
	Font font;
	float k = 1, originX, originY, mouseX, mouseY, dt;
	float open, slide, scroll, shownScroll, contentHeight, viewHeight, cardsLeft, cardsWidth;
	float clipTop, clipBottom;
	long lastFrame = System.nanoTime();
	String search = "", hovered = "", profileName = "";
	/** While set, only measure: nothing is drawn or clickable. */
	boolean measuring;
	String binding, focus, focusText = "";
	Consumer<Keybind> bindSet;
	Consumer<String> focusSet;
	String dragging;
	/** Controls that react as soon as they are pressed (sliders). */
	final java.util.Set<String> instant = new java.util.HashSet<>();
	/** A left press on the cards: it becomes a click on release, or a scroll once the mouse moves. */
	boolean pressed, scrolling;
	Runnable pressedClick;
	float pressX, pressY, pressScroll, lastDragY, velocity;
	long lastDragTime;
	Consumer<Float> dragSet;
	float dragMin, dragMax, dragStep, dragX, dragW, zoom = 1;
	/** Scroll to this card once it has been laid out. */
	String reveal;

	public AobaClickScreen() {
		super(Component.nullToEmpty("Client Menu"));
		if (page == null || !pages().contains(page))
			page = categories().get(0);
	}

	/** The menu, showing this module's card opened. */
	public static AobaClickScreen openAt(Module module) {
		page = module.getCategory().getName();
		expanded.add(module.getName());
		AobaClickScreen screen = new AobaClickScreen();
		screen.reveal = module.getName();
		return screen;
	}

	/** Text only arrives while a text box has focus, so keep an unseen one focused. */
	@Override
	protected void init() {
		EditBox keyboard = new EditBox(minecraft.font, -200, -200, 100, 20, Component.literal("Search"));
		addWidget(keyboard);
		setFocused(keyboard);
	}

	/** No vanilla blur or darkening behind this screen. */
	@Override
	public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY,
			final float a) {
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ---- data

	static List<String> categories() {
		List<String> order = List.of("Combat", "Movement", "Render", "World", "Misc");
		List<String> names = new ArrayList<>(Category.getAllCategories().keySet());
		names.removeIf(name -> Aoba.getInstance().moduleManager.modules.stream()
				.noneMatch(m -> m.getCategory() != null && m.getCategory().getName().equals(name)));
		names.sort(Comparator.<String>comparingInt(n -> order.contains(n) ? order.indexOf(n) : order.size())
				.thenComparing(n -> n));
		return names;
	}

	static List<String> pages() {
		List<String> pages = categories();
		pages.addAll(List.of(TOOLS, HUD, SETTINGS));
		return pages;
	}

	List<Module> visibleModules() {
		String query = search.toLowerCase();
		return Aoba.getInstance().moduleManager.modules.stream()
				.filter(m -> query.isEmpty()
						? m.getCategory() != null && m.getCategory().getName().equals(page)
						: m.getName().toLowerCase().contains(query))
				.sorted(Comparator.comparing(Module::getName, String.CASE_INSENSITIVE_ORDER)).toList();
	}

	void show(String name) {
		if (name.equals(page) && search.isEmpty())
			return;
		page = name;
		search = "";
		scroll = shownScroll = velocity = 0;
		focus = null;
		slide = 0;
		GuiSfx.TAB.play();
	}

	// ---- drawing helpers

	/** Built-in accents follow the picked client gradient; the dark reds take its first hue. */
	static int themed(int argb, float position) {
		int rgb = argb & 0xFFFFFF, a = argb & 0xFF000000;
		if (rgb == (GOLD & 0xFFFFFF) || rgb == (PINK & 0xFFFFFF))
			return a | (Theme.client(rgb == (PINK & 0xFFFFFF) ? position + 90 : position) & 0xFFFFFF);
		if (rgb == (CRIMSON & 0xFFFFFF))
			return a | (Theme.clientFill(position) & 0xFFFFFF);
		for (int dark : new int[] { VOID, BAR, CARD, CARD_HOVER, LINE, TRACK, FADED })
			if (rgb == (dark & 0xFFFFFF))
				return Theme.shade(argb, true);
		return argb;
	}

	static Shader color(int argb) {
		return color(argb, 0);
	}

	static Shader color(int argb, float position) {
		return raw(themed(argb, position));
	}

	static Shader raw(int argb) {
		if (SHADERS.size() > 4000)
			SHADERS.clear();
		return SHADERS.computeIfAbsent(argb, c -> Shader
				.solid(new Color((c >> 16) & 255, (c >> 8) & 255, c & 255, (c >>> 24) & 255)));
	}

	static int alpha(int argb, float a) {
		return (argb & 0xFFFFFF) | (Math.max(0, Math.min(255, (int) (a * 255))) << 24);
	}

	static int mix(int a, int b, float t) {
		int out = 0;
		for (int shift = 0; shift < 32; shift += 8) {
			int from = (a >>> shift) & 255, to = (b >>> shift) & 255;
			out |= ((int) (from + (to - from) * t) & 255) << shift;
		}
		return out;
	}

	void box(float x, float y, float w, float h, float r, int argb) {
		if (measuring)
			return;
		int rgb = argb & 0xFFFFFF;
		boolean accent = rgb == (GOLD & 0xFFFFFF) || rgb == (PINK & 0xFFFFFF) || rgb == (CRIMSON & 0xFFFFFF);
		if (accent && (argb >>> 24) > 150)
			Theme.glow(renderer, x, y, w, h, r, themed(argb, x + y));
		renderer.drawRoundedBox(x, y, w, h, r, accent && w > 60
				? Shader.gradient(Theme.color(themed(argb, x + y)), Theme.color(themed(argb, x + y + Math.min(w, 260))), 0)
				: color(argb, x + y));
	}

	void dot(float x, float y, float r, int argb) {
		if (!measuring)
			renderer.drawEllipse(x, y, r, color(argb, x + y));
	}

	void text(String s, float x, float y, int argb, float scale) {
		if (measuring)
			return;
		int rgb = argb & 0xFFFFFF;
		if (scale < 2 || rgb != (GOLD & 0xFFFFFF) && rgb != (PINK & 0xFFFFFF)) {
			renderer.drawStringWithScale(s, x, y, color(argb, x + y), scale, font);
			return;
		}
		// The large accent title runs through the gradient letter by letter.
		float at = x;
		for (int i = 0; i < s.length(); i++) {
			String letter = s.substring(i, i + 1);
			renderer.drawStringWithScale(letter, at, y, color(argb, at + y), scale, font);
			at += font.width(letter) * scale;
		}
	}

	String fit(String s, float width, float scale) {
		return font.width(s) * scale <= width ? s : font.plainSubstrByWidth(s, (int) (width / scale) - 6) + "..";
	}

	static int rgb(Color c) {
		return Math.round(c.getRed() * 255) << 16 | Math.round(c.getGreen() * 255) << 8
				| Math.round(c.getBlue() * 255);
	}

	/** A value that eases towards its target every frame. */
	float ease(String id, float target) {
		float value = anim.getOrDefault(id, target);
		value = GuiManager.guiAnimations.getValue() ? value + (target - value) * (1 - (float) Math.exp(-16 * dt))
				: target;
		anim.put(id, value);
		return value;
	}

	boolean over(float x, float y, float w, float h) {
		return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h && mouseY >= clipTop
				&& mouseY < clipBottom;
	}

	void hit(String id, float x, float y, float w, float h, Runnable action) {
		hit(id, x, y, w, h, action, null);
	}

	void hit(String id, float x, float y, float w, float h, Runnable action, Runnable right) {
		float top = Math.max(y, clipTop), bottom = Math.min(y + h, clipBottom);
		if (!measuring && bottom > top)
			hits.add(new Hit(id, x, top, w, bottom - top, action, right));
	}

	void clip(float x, float y, float w, float h) {
		clipTop = y;
		clipBottom = y + h;
		renderer.beginClip(new Rectangle(x, y, w, h));
	}

	void unclip() {
		renderer.endClip();
		clipTop = -10000;
		clipBottom = 10000;
	}

	void toggle(String id, float x, float y, boolean on) {
		float t = ease(id, on ? 1 : 0);
		if (t > 0.05f)
			box(x - 2, y - 2, 34, 20, 10, alpha(GOLD, 0.22f * t));
		box(x, y, 30, 16, 8, mix(TRACK, GOLD, t));
		dot(x + 8 + 14 * t, y + 8, 6, mix(FADED, BONE, t));
	}

	void button(String id, String label, float x, float y, float w, Runnable action) {
		boolean hover = over(x, y, w, 20);
		float t = ease("button." + id, hover ? 1 : 0);
		box(x - t, y - t, w + t * 2, 20 + t * 2, 6, mix(TRACK, CRIMSON, t));
		text(fit(label, w - 8, 1f), x + (w - Math.min(w - 8, font.width(label))) / 2f, y + 6, BONE, 1f);
		hit(id, x, y, w, 20, action);
	}

	// ---- frame

	@Override
	public void extractRenderState(final GuiGraphicsExtractor graphics, final int mx, final int my, final float a) {
		long now = System.nanoTime();
		dt = Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
		lastFrame = now;
		renderer = Aoba.getInstance().render2D;
		renderer.beginFrame(graphics, minecraft.getDeltaTracker());
		font = GuiManager.fontSetting.getValue().getRenderer();
		hits.clear();
		clipTop = -10000;
		clipBottom = 10000;
		boolean effects = GuiManager.guiAnimations.getValue();

		open = effects ? open + (1 - open) * (1 - (float) Math.exp(-14 * dt)) : 1;
		slide = effects ? slide + (1 - slide) * (1 - (float) Math.exp(-11 * dt)) : 1;

		k = Math.min(1.15f, Math.min((width - 16) / W, (height - 16) / H));
		zoom = k * (0.94f + 0.06f * open);
		originX = (width - W * zoom) / 2f;
		originY = (height - H * zoom) / 2f + (1 - open) * 14;
		mouseX = (mx - originX) / zoom;
		mouseY = (my - originY) / zoom;

		renderer.drawBox(0, 0, width, height, color(alpha(0x0A0204, 0.55f * open)));
		if (effects)
			drawEmbers();

		graphics.pose().pushMatrix();
		graphics.pose().translate(originX, originY);
		graphics.pose().scale(zoom, zoom);

		// Soft glow around the window.
		for (int i = 6; i >= 1; i--)
			box(-i * 3, -i * 3, W + i * 6, H + i * 6, 14 + i * 3, alpha(CRIMSON, 0.035f));
		box(-1, -1, W + 2, H + 2, 13, alpha(GOLD, 0.75f));
		box(0, 0, W, H, 12, VOID);

		drawBody();
		Theme.glare(Theme.on(renderer), 0, 0, W, H, 6, zoom * minecraft.getWindow().getGuiScale(), true);

		graphics.pose().popMatrix();

		String now_ = hits.stream().filter(h -> over(h.x, h.y, h.w, h.h)).reduce((first, second) -> second)
				.map(Hit::id).orElse("");
		if (!now_.equals(hovered)) {
			hovered = now_;
			if (hovered.startsWith("card.") || hovered.startsWith("tab.") || hovered.startsWith("side."))
				GuiSfx.HOVER.play();
		}
	}

	/** Everything inside the window. */
	void drawBody() {
		drawHeader();
		drawSidebar();
		drawContent();
	}

	/** Whether a press here may drag the cards to scroll them. */
	boolean onCards(float x, float y) {
		return x >= SIDE + 10 && y >= TOP + 20;
	}

	void drawEmbers() {
		for (int i = 0; i < embers.length; i++) {
			Ember e = embers[i];
			if (e == null || e.y < -5) {
				boolean first = e == null;
				e = embers[i] = new Ember();
				e.x = random.nextFloat() * width;
				e.y = first ? random.nextFloat() * height : height + 5;
				e.speed = 8 + random.nextFloat() * 22;
				e.size = 0.6f + random.nextFloat() * 1.6f;
				e.phase = random.nextFloat() * 6.28f;
			}
			e.y -= e.speed * dt;
			e.phase += dt;
			float x = e.x + (float) Math.sin(e.phase) * 9;
			int tint = i % 3 == 0 ? PINK : GOLD;
			renderer.drawEllipse(x, e.y, e.size * 2.6f, color(alpha(tint, 0.1f)));
			renderer.drawEllipse(x, e.y, e.size, color(alpha(tint, 0.65f)));
		}
	}

	void drawHeader() {
		// Logo: a gold halo around a pink diamond.
		renderer.drawEllipse(30, 28, 13, color(GOLD));
		renderer.drawEllipse(30, 28, 9, color(BAR));
		renderer.drawPolygon(23, 21, 14, 14,
				new float[] { 0.5f, 0, 1, 0.5f, 0.5f, 1, 0.5f, 0, 0.5f, 1, 0, 0.5f }, color(PINK));
		text("Sajjad's Edition", 52, 19, GOLD, 2f);

		// Search box: just start typing.
		float sx = 640;
		box(sx, 17, 220, 22, 8, search.isEmpty() ? LINE : PINK);
		box(sx + 1, 18, 218, 20, 7, BAR);
		text(search.isEmpty() ? "Type to search modules" : search + "_", sx + 10, 24,
				search.isEmpty() ? FADED : BONE, 1f);

		boolean hover = over(W - 40, 16, 24, 24);
		box(W - 40, 16, 24, 24, 7, hover ? CRIMSON : BAR);
		text("x", W - 28 - font.width("x") * 0.75f, 21, BONE, 1.5f);
		hit("close", W - 40, 16, 24, 24, this::onClose);

		// Top tabs.
		renderer.drawBox(1, 54, W - 2, 1, color(LINE));
		renderer.drawBox(1, 90, W - 2, 1, color(LINE));
		List<String> tabs = pages();
		float x = 14;
		float markX = x, markW = 60;
		for (String name : tabs) {
			float w = font.width(name) * 1.15f + 26;
			boolean active = name.equals(page) && search.isEmpty();
			float t = ease("tab." + name, active || over(x, 58, w, 30) ? 1 : 0);
			if (t > 0.02f)
				box(x, 59, w, 28, 7, alpha(TRACK, 0.75f * t));
			text(name, x + 13, 68, active ? GOLD : mix(FADED, BONE, t), 1.15f);
			if (name.equals(page)) {
				markX = x;
				markW = w;
			}
			hit("tab." + name, x, 58, w, 32, () -> show(name));
			x += w + 4;
		}
		box(ease("mark.x", markX) + 6, 87, ease("mark.w", markW) - 12, 3, 1.5f, GOLD);
	}

	void drawSidebar() {
		renderer.drawBox(SIDE, 91, 1, H - 103, color(LINE));
		List<String> items = pages();
		float step = Math.min(34, (H - 150) / items.size());
		float target = TOP + Math.max(0, items.indexOf(page)) * step;
		float markY = ease("side.mark", target);
		box(10, markY, SIDE - 20, step - 4, 8, GOLD);
		box(11, markY + 1, SIDE - 22, step - 6, 7, CARD_HOVER);

		for (int i = 0; i < items.size(); i++) {
			String name = items.get(i);
			float y = TOP + i * step;
			boolean active = name.equals(page) && search.isEmpty();
			float t = ease("side." + name, over(10, y, SIDE - 20, step - 4) ? 1 : 0);
			renderer.drawEllipse(26 + t * 3, y + (step - 4) / 2, active ? 4 : 2.5f, color(active ? PINK : FADED));
			text(name, 40 + t * 4, y + (step - 4) / 2 - 5, active ? GOLD : mix(FADED, BONE, t), 1.15f);
			long on = Aoba.getInstance().moduleManager.modules.stream().filter(m -> m.getCategory() != null
					&& m.getCategory().getName().equals(name) && m.state.getValue()).count();
			if (on > 0)
				text("" + on, SIDE - 24 - font.width("" + on), y + (step - 4) / 2 - 4, GOLD, 1f);
			hit("side." + name, 10, y, SIDE - 20, step - 4, () -> show(name));
		}
	}

	// ---- cards

	List<Card> cards() {
		List<Card> cards = new ArrayList<>();
		String query = search.toLowerCase();
		boolean searching = !query.isEmpty();
		AntiCheat antiCheat = Aoba.getInstance().moduleManager.antiCheat.getValue();
		if (searching || categories().contains(page))
			for (Module module : visibleModules()) {
				boolean on = module.state.getValue();
				cards.add(new Card(module.getName(), module.getName(),
						module.isDetectable(antiCheat) ? "Blocked" : on ? "Enabled" : "Disabled", on, () -> {
							module.toggle();
							(module.state.getValue() ? GuiSfx.ON : GuiSfx.OFF).play();
						}, panel -> moduleBody(panel, module)));
			}
		if (searching || page.equals(TOOLS)) {
			tool(cards, "PathFinding", "Go to coordinates",
					Aoba.getInstance().guiManager.pathfinding::buildPanel);
			tool(cards, "Macros", "Record and replay your inputs", ToolPanels::macros);
		}
		if (page.equals(HUD) && !searching)
			for (HudWindow hud : Aoba.getInstance().guiManager.huds) {
				if (hud == Aoba.getInstance().guiManager.minimapHud)
					continue;
				boolean on = hud.activated.getValue();
				cards.add(new Card("hud." + hud.getID(), hud.getID().replace("Hud", ""), on ? "Shown" : "Hidden", on,
						() -> {
							hud.activated.setValue(!hud.activated.getValue());
							(hud.activated.getValue() ? GuiSfx.ON : GuiSfx.OFF).play();
						}, hud == Aoba.getInstance().guiManager.inputHud
								? panel -> panel.setting(net.aoba.gui.navigation.huds.InputHud.dock)
								: null));
			}
		if (page.equals(SETTINGS) && !searching)
			settingsCards(cards);
		return cards;
	}

	void tool(List<Card> cards, String name, String status, Consumer<Ui> body) {
		if (name.toLowerCase().contains(search.toLowerCase()))
			cards.add(new Card("tool." + name, name, status, null, null, body::accept));
	}

	void settingsCards(List<Card> cards) {
		GuiManager gui = Aoba.getInstance().guiManager;
		cards.add(new Card("menu", "Menu", "Key, sounds and font", null, null, panel -> {
			for (Setting<?> setting : List.<Setting<?>>of(gui.clickGuiButton, GuiManager.guiSounds,
					GuiManager.guiAnimations, GuiManager.enableCustomTitle, GuiManager.fontSetting))
				panel.setting(setting);
		}));
		cards.add(new Card("theme", "Gradient colors", "The colors of the whole client", null, null, panel -> {
			panel.note("Hue: 20 red, 85 gold, 145 green, 250 blue, 320 purple. All keep the same brightness.");
			for (Setting<?> setting : Theme.SETTINGS)
				if (!Theme.linked.getValue() || !Theme.isClientOnly(setting))
					panel.setting(setting);
			panel.button("defaults", "Back to default colors", () -> {
				Theme.SETTINGS.forEach(Setting::resetToDefault);
				Theme.EFFECTS.forEach(Setting::resetToDefault);
				for (Setting<?> setting : List.<Setting<?>>of(GuiManager.foregroundColor, GuiManager.windowBorderColor,
						GuiManager.windowBackgroundColor))
					setting.resetToDefault();
				GuiSfx.OFF.play();
			});
		}));
		cards.add(new Card("effects", "Neon and glare", "Glow and a moving shine", null, null, panel -> {
			for (Setting<?> setting : Theme.EFFECTS)
				panel.setting(setting);
		}));
		cards.add(new Card("look", "Old panel style", "Module selector and tooltips", null, null, panel -> {
			for (Setting<?> setting : List.<Setting<?>>of(GuiManager.foregroundColor,
					GuiManager.windowBorderColor, GuiManager.windowBackgroundColor,
					GuiManager.roundingRadius, GuiManager.lineThickness))
				panel.setting(setting);
		}));
		cards.add(new Card("esp", "ESP style", "Glint or neon for every ESP", null, null, panel -> {
			panel.setting(GuiManager.espStyle);
			panel.setting(GuiManager.espStrength);
		}));
		cards.add(new Card("anticheat", "AntiCheat", "Block detectable modules", null, null, panel -> {
			panel.setting(Aoba.getInstance().moduleManager.antiCheat);
			panel.note("Modules known to be detected by the chosen anti-cheat are disabled.");
		}));
		cards.add(new Card("profiles", "Config profiles", "Load or save settings", null, null, panel -> {
			for (String name : List.copyOf(SettingManager.configNames))
				panel.choice("load." + name, "Load " + name, false, () -> SettingManager.setCurrentConfig(name));
			panel.field("copy", "New profile name", profileName, value -> profileName = value);
			panel.button("save", "Save a copy", () -> {
				if (profileName.isBlank())
					return;
				try {
					SettingManager.saveCopy(profileName.trim().replaceAll("[^A-Za-z0-9 _-]", ""));
					SettingManager.refreshSettingFiles();
					profileName = "";
				} catch (java.io.IOException e) {
					com.mojang.logging.LogUtils.getLogger().error("Could not save the profile", e);
				}
			});
		}));
	}

	void moduleBody(Panel panel, Module module) {
		for (String line : wrap(module.getDescription(), INNER))
			panel.line(line);
		panel.gap(4);
		for (Setting<?> setting : module.getSettings())
			if (setting != module.state)
				panel.setting(setting);
		resetColors(panel, module);
		if (module instanceof ModulePanel own)
			own.buildPanel(panel);
	}

	/** A button for modules with colors of their own. */
	static void resetColors(Panel panel, Module module) {
		List<Setting<?>> tints = module.getSettings().stream()
				.filter(s -> s instanceof ColorSetting || s instanceof ShaderSetting).toList();
		if (!tints.isEmpty())
			panel.button("defaults", "Back to default colors", () -> tints.forEach(Setting::resetToDefault));
	}

	void drawContent() {
		float x = SIDE + 14, y = TOP + 22, w = W - x - 14, h = H - y - 10;
		text(search.isEmpty() ? page.toUpperCase() : "SEARCH", x, TOP + 3, GOLD, 1.3f);

		drawCards(cards(), x, y, w, h, COLUMNS, page.equals(HUD) && search.isEmpty());
	}

	/** A scrolling block of cards, filling x y w h. */
	void drawCards(List<Card> cards, float x, float y, float w, float h, int count, boolean editHud) {
		viewHeight = h;
		cardsLeft = x;
		cardsWidth = w;
		float max = Math.max(0, contentHeight - h);
		if (scrolling) {
			shownScroll = scroll;
		} else {
			// Keep gliding after a fling, then spring back if it ran past an end.
			scroll += velocity * dt;
			velocity *= (float) Math.exp(-4 * dt);
			if (scroll < 0 || scroll > max) {
				velocity *= (float) Math.exp(-14 * dt);
				scroll += (Math.max(0, Math.min(scroll, max)) - scroll) * (1 - (float) Math.exp(-12 * dt));
			}
			if (Math.abs(velocity) < 8)
				velocity = 0;
			shownScroll += (scroll - shownScroll) * (1 - (float) Math.exp(-18 * dt));
		}
		float top = y - shownScroll + (1 - slide) * 24;
		clip(x - 4, y - 2, w + 8, h + 2);
		float[] columns = new float[count];
		if (editHud) {
			button("move", "Edit HUD", x, top, CARD_W, () -> {
				GuiSfx.CLICK.play();
				minecraft.gui.setScreen(new HudMoveScreen(this));
			});
			Arrays.fill(columns, 28);
		}
		// A card keeps its column when another one opens, so nothing jumps sideways.
		for (int i = 0; i < cards.size(); i++) {
			Card card = cards.get(i);
			int column = i % count;
			if (card.key.equals(reveal)) {
				scroll = columns[column];
				reveal = null;
			}
			columns[column] += drawCard(card, x + column * (CARD_W + GAP), top + columns[column]) + GAP;
		}
		contentHeight = 6;
		for (float column : columns)
			contentHeight = Math.max(contentHeight, column + 6);
		if (cards.isEmpty())
			text("Nothing matches \"" + search + "\".", x, top + 6, FADED, 1f);
		unclip();

		if (contentHeight > h) {
			float bar = Math.max(24, h * h / contentHeight);
			box(x + w + 5, y + (h - bar) * Math.max(0, Math.min(1, shownScroll / (contentHeight - h))), 3, bar, 1.5f, CRIMSON);
		}
	}

	float drawCard(Card card, float x, float y) {
		boolean open = card.body != null && expanded.contains(card.key);
		float body = 0;
		if (open) {
			measuring = true;
			Panel panel = new Panel(card.key, x + 10, y + HEAD);
			card.body.accept(panel);
			body = panel.y - y - HEAD + 8;
			measuring = false;
		}
		float height = HEAD + ease("height." + card.key, body);
		if (y + height < clipTop || y > clipBottom)
			return height;

		boolean on = card.on != null && card.on;
		float hover = ease("hover." + card.key, over(x, y, CARD_W, height) ? 1 : 0);
		if (hover > 0.02f)
			box(x - 3, y - 1, CARD_W + 6, height + 5, 12, alpha(CRIMSON, 0.14f * hover));
		box(x, y, CARD_W, height, 10, open ? GOLD : mix(LINE, CRIMSON, Math.max(hover, on ? 0.7f : 0)));
		box(x + 1, y + 1, CARD_W - 2, height - 2, 9, mix(CARD, CARD_HOVER, open ? 0 : hover));

		text(fit(card.title, INNER - 50, 1.15f), x + 10, y + 10,
				card.on == null || on ? BONE : mix(FADED, BONE, hover), 1.15f);
		String status = card.body == null ? card.status : card.status + (open ? "  -" : "  +");
		text(fit(status, INNER - 40, 1f), x + 10, y + 27, on ? GOLD : FADED, 1f);

		Runnable expand = card.body == null ? card.flip : () -> {
			if (!expanded.remove(card.key))
				expanded.add(card.key);
			focus = null;
			GuiSfx.CLICK.play();
		};
		hit("card." + card.key, x, y, CARD_W, HEAD, expand, card.flip);
		if (card.on != null) {
			toggle("toggle." + card.key, x + CARD_W - 40, y + 11, on);
			hit("switch." + card.key, x + CARD_W - 46, y + 6, 42, 28, card.flip, card.flip);
		}

		if (open) {
			float top = clipTop, bottom = clipBottom;
			// The body unfolds: cut it off at the card's current height.
			clip(x, Math.max(top, y + HEAD - 6), CARD_W, Math.max(0, Math.min(bottom, y + height - 2)
					- Math.max(top, y + HEAD - 6)));
			box(x + 10, y + HEAD - 4, INNER, 1, 0, LINE);
			card.body.accept(new Panel(card.key, x + 10, y + HEAD + 2));
			renderer.endClip();
			clipTop = top;
			clipBottom = bottom;
			renderer.beginClip(new Rectangle(cardsLeft - 4, top, cardsWidth + 8, bottom - top));
		}
		return height;
	}

	// ---- controls

	/** Draws controls one under another inside a card. */
	final class Panel implements Ui {
		final String card;
		final float x;
		float y;

		Panel(String card, float x, float y) {
			this.card = card;
			this.x = x;
			this.y = y;
		}

		String id(String id) {
			return card + "/" + id;
		}

		void gap(float height) {
			y += height;
		}

		void line(String text) {
			text(text, x, y, FADED, 1f);
			y += 11;
		}

		@Override
		public void note(String note) {
			for (String text : wrap(note, INNER))
				line(text);
			y += 5;
		}

		@Override
		public void toggle(String id, String name, boolean value, Runnable flip) {
			text(fit(name, INNER - 36, 1f), x, y + 6, BONE, 1f);
			if (!measuring)
				AobaClickScreen.this.toggle(id(id), x + INNER - 30, y + 2, value);
			hit(id(id), x, y, INNER, 20, () -> {
				flip.run();
				(value ? GuiSfx.OFF : GuiSfx.ON).play();
			});
			y += 24;
		}

		@Override
		public void slider(String id, String name, float min, float max, float step, float value, Consumer<Float> set) {
			String key = id(id);
			if (!measuring) {
				String shown = step >= 1 ? "" + Math.round(value) : String.format("%.2f", value);
				text(fit(name, INNER - font.width(shown) - 8, 1f), x, y, FADED, 1f);
				text(shown, x + INNER - font.width(shown), y, GOLD, 1f);
				float t = max > min ? Math.max(0, Math.min(1, (value - min) / (max - min))) : 0;
				t = ease("slider." + key, t);
				boolean hot = key.equals(dragging) || over(x, y + 9, INNER, 14);
				box(x, y + 14, INNER, 4, 2, TRACK);
				box(x, y + 14, Math.max(4, INNER * t), 4, 2, GOLD);
				if (hot)
					dot(x + INNER * t, y + 16, 9, alpha(GOLD, 0.25f));
				dot(x + INNER * t, y + 16, hot ? 6 : 5, GOLD);
				float left = x;
				instant.add(key);
				hit(key, x - 4, y + 8, INNER + 8, 16, () -> {
					dragging = key;
					dragSet = set;
					dragMin = min;
					dragMax = max;
					dragStep = step;
					dragX = left;
					dragW = INNER;
					drag();
				});
			}
			y += 30;
		}

		/** A titled box that shows a value and reacts to clicks. */
		void valueBox(String key, String name, String value, boolean active, Runnable action) {
			text(fit(name, INNER, 1f), x, y, FADED, 1f);
			box(x, y + 11, INNER, 19, 6, active ? PINK : over(x, y + 11, INNER, 19) ? CRIMSON : LINE);
			box(x + 1, y + 12, INNER - 2, 17, 5, BAR);
			// Keep the end of long input visible.
			while (value.length() > 1 && font.width(value) > INNER - 14)
				value = value.substring(1);
			text(value, x + 7, y + 17, BONE, 1f);
			hit(key, x, y + 11, INNER, 19, () -> {
				GuiSfx.CLICK.play();
				action.run();
			});
			y += 35;
		}

		/** A text box showing something other than what is in it until it is clicked. */
		void masked(String id, String name, String value, String shown, Consumer<String> set) {
			String key = id(id);
			boolean active = key.equals(focus);
			if (active)
				focusSet = set;
			valueBox(key, name, active ? focusText + "_" : shown, active, () -> {
				focus = key;
				focusText = value;
				focusSet = set;
			});
		}

		@Override
		public void field(String id, String name, String value, Consumer<String> set) {
			String key = id(id);
			// A text setting nobody has typed in yet has no value at all.
			String now = value == null ? "" : value;
			boolean active = key.equals(focus);
			if (active)
				focusSet = set;
			valueBox(key, name, active ? focusText + "_" : now, active, () -> {
				focus = key;
				focusText = now;
				focusSet = set;
			});
		}

		@Override
		public void keybind(String id, String name, Keybind value, Consumer<Keybind> set) {
			String key = id(id);
			boolean active = key.equals(binding);
			valueBox(key, name, active ? "Press a key..." : value.getKey().getDisplayName().getString(), active, () -> {
				binding = key;
				bindSet = set;
			});
		}

		@Override
		public void button(String id, String label, Runnable action) {
			AobaClickScreen.this.button(id(id), label, x, y, INNER, () -> {
				GuiSfx.CLICK.play();
				focus = null;
				action.run();
			});
			y += 25;
		}

		@Override
		public void choice(String id, String label, boolean selected, Runnable pick) {
			boolean hover = over(x, y, INNER, 17);
			box(x, y, INNER, 16, 5, selected ? CRIMSON : hover ? TRACK : BAR);
			text(fit(label, INNER - 12, 1f), x + 6, y + 4, selected || hover ? BONE : FADED, 1f);
			hit(id(id), x, y, INNER, 16, () -> {
				GuiSfx.CLICK.play();
				pick.run();
			});
			y += 18;
		}

		@Override
		public void closeMenu() {
			onClose();
		}

		/** Draws the right control for a setting. */
		@SuppressWarnings({ "unchecked", "rawtypes" })
		void setting(Setting<?> setting) {
			String id = setting.ID, name = setting.displayName;
			if (setting instanceof BooleanSetting flag) {
				toggle(id, name, flag.getValue(), () -> flag.setValue(!flag.getValue()));
			} else if (setting instanceof FloatSetting f) {
				slider(id, name, f.min_value, f.max_value, f.step, f.getValue(), f::setValue);
			} else if (setting instanceof IntegerSetting i) {
				slider(id, name, i.min_value, i.max_value, 1, i.getValue(), v -> i.setValue(Math.round(v)));
			} else if (setting instanceof RangeSetting range) {
				Range now = range.getValue();
				slider(id + ".min", name + " (min)", range.min_value, range.max_value, range.step, now.min(),
						v -> range.setValue(new Range(v, Math.max(v, range.getValue().max()))));
				slider(id + ".max", name + " (max)", range.min_value, range.max_value, range.step, now.max(),
						v -> range.setValue(new Range(Math.min(v, range.getValue().min()), v)));
			} else if (setting instanceof EnumSetting choice) {
				button(id, name + ": " + choice.getValue(), () -> {
					Enum current = (Enum) choice.getValue();
					Object[] all = current.getDeclaringClass().getEnumConstants();
					choice.setValue(all[(current.ordinal() + 1) % all.length]);
				});
			} else if (setting instanceof KeybindSetting key) {
				keybind(id, name, key.getValue(), key::setValue);
			} else if (setting instanceof StringSetting string) {
				field(id, name, string.getValue(), string::setValue);
			} else if (setting instanceof ColorSetting tint) {
				swatch(id, name, raw(0xFF000000 | rgb(tint.getValue())), () -> {
					int next = nextColor(rgb(tint.getValue()));
					tint.setValue(new Color((next >> 16) & 255, (next >> 8) & 255, next & 255,
							Math.round(tint.getValue().getAlpha() * 255)));
				});
			} else if (setting instanceof ShaderSetting shader) {
				swatch(id, name, shader.getValue(), () -> {
					int next = PALETTE[swatchIndex.merge(id, 1, Integer::sum) % PALETTE.length];
					shader.setValue(Shader.solid(new Color((next >> 16) & 255, (next >> 8) & 255, next & 255)));
				});
			} else if (setting instanceof FontSetting fontChoice) {
				List<String> names = List.copyOf(Aoba.getInstance().fontManager.fonts.keySet());
				button(id, name + ": " + fontChoice.getFontName(), () -> fontChoice
						.setFontName(names.get((names.indexOf(fontChoice.getFontName()) + 1) % names.size())));
			} else if (setting instanceof HotbarSetting hotbar) {
				text(name, x, y, FADED, 1f);
				y += 11;
				float slot = INNER / 9f;
				for (int i = 0; i < 9; i++) {
					int index = i;
					boolean used = hotbar.getValueAt(i);
					box(x + i * slot, y, slot - 2, 18, 4, used ? CRIMSON : TRACK);
					text("" + (i + 1), x + i * slot + 8, y + 5, used ? BONE : FADED, 1f);
					hit(id(id + i), x + i * slot, y, slot - 2, 18, () -> hotbar.setValueAt(index, !used));
				}
				y += 24;
			} else if (setting instanceof BlocksSetting blocks) {
				picker(id, name, BuiltInRegistries.BLOCK, blocks.getValue(), block -> block.getName().getString(),
						picked -> blocks.setValue(new HashSet<>(picked)));
			} else if (setting instanceof EntitiesSetting entities) {
				picker(id, name, BuiltInRegistries.ENTITY_TYPE, entities.getValue(),
						type -> type.getDescription().getString(), picked -> entities.setValue(new HashSet<>(picked)));
			}
		}

		void swatch(String id, String name, Shader shader, Runnable next) {
			text(fit(name, INNER - 40, 1f), x, y + 4, BONE, 1f);
			box(x + INNER - 31, y, 31, 16, 5, LINE);
			if (!measuring)
				renderer.drawRoundedBox(x + INNER - 29, y + 2, 27, 12, 3, shader);
			hit(id(id), x, y, INNER, 16, () -> {
				GuiSfx.CLICK.play();
				next.run();
			});
			y += 22;
		}

		/** A searchable list for settings that hold a set of blocks or mobs. */
		<T> void picker(String id, String name, Registry<T> registry, Set<T> chosen,
				Function<T, String> label, Consumer<Set<T>> save) {
			String key = id(id);
			field(id, name + " (" + chosen.size() + " picked)", listSearch.getOrDefault(key, ""),
					value -> listSearch.put(key, value));
			String query = listSearch.getOrDefault(key, "").toLowerCase();
			// With nothing typed, list what is already picked.
			List<T> found = registry.stream()
					.filter(item -> query.isEmpty() ? chosen.contains(item)
							: label.apply(item).toLowerCase().contains(query))
					.limit(LIST_ROWS).toList();
			for (T item : found)
				choice(id + "." + registry.getKey(item), label.apply(item), chosen.contains(item), () -> {
					Set<T> next = new HashSet<>(chosen);
					if (!next.remove(item))
						next.add(item);
					save.accept(next);
				});
			if (found.isEmpty())
				line(query.isEmpty() ? "Type a name to add one." : "No match.");
			y += 6;
		}
	}

	static int nextColor(int current) {
		for (int i = 0; i < PALETTE.length; i++)
			if ((PALETTE[i] & 0xFFFFFF) == current)
				return PALETTE[(i + 1) % PALETTE.length];
		return PALETTE[0];
	}

	List<String> wrap(String text, float width) {
		List<String> lines = new ArrayList<>();
		String line = "";
		for (String word : (text == null ? "" : text).split(" ")) {
			String next = line.isEmpty() ? word : line + " " + word;
			if (font.width(next) > width && !line.isEmpty()) {
				lines.add(line);
				line = word;
			} else {
				line = next;
			}
		}
		if (!line.isEmpty())
			lines.add(line);
		return lines;
	}

	void drag() {
		float t = Math.max(0, Math.min(1, (mouseX - dragX) / dragW));
		float value = dragMin + t * (dragMax - dragMin);
		if (dragStep > 0)
			value = Math.min(dragMax, dragMin + Math.round((value - dragMin) / dragStep) * dragStep);
		dragSet.accept(value);
	}

	// ---- input

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (binding != null) {
			binding = null;
			return true;
		}
		focus = null;
		float x = mouseX, y = mouseY;
		boolean left = event.button() == MouseButton.LEFT;
		boolean onCards = onCards(x, y);
		// A press that stops a glide doesn't also click what is under it.
		boolean gliding = Math.abs(velocity) > 60;
		velocity = 0;
		Hit target = null;
		// Topmost first: things drawn later sit on top.
		for (int i = hits.size() - 1; i >= 0 && target == null; i--) {
			Hit hit = hits.get(i);
			if (x >= hit.x && x < hit.x + hit.w && y >= hit.y && y < hit.y + hit.h)
				target = hit;
		}
		if (left && onCards && (target == null || !instant.contains(target.id))) {
			pressed = true;
			scrolling = false;
			pressX = x;
			pressY = lastDragY = y;
			pressScroll = scroll = shownScroll;
			lastDragTime = System.nanoTime();
			pressedClick = target == null || gliding ? null : target.action;
		} else if (target != null) {
			// Right-click a card to switch it without aiming at the toggle.
			if (event.button() == MouseButton.RIGHT && target.right != null)
				target.right.run();
			else if (left)
				target.action.run();
		}
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		mouseX = (float) ((event.x() - originX) / zoom);
		if (dragging != null) {
			drag();
			return true;
		}
		if (!pressed)
			return false;
		float y = (float) ((event.y() - originY) / zoom);
		if (!scrolling && Math.hypot(mouseX - pressX, y - pressY) < 5)
			return true;
		scrolling = true;
		long now = System.nanoTime();
		float seconds = Math.max(0.001f, (now - lastDragTime) / 1e9f);
		velocity = velocity * 0.4f + (lastDragY - y) / seconds * 0.6f;
		lastDragTime = now;
		lastDragY = y;
		float max = Math.max(0, contentHeight - viewHeight);
		float wanted = pressScroll + pressY - y;
		// Past either end the cards follow at a third of the speed, like a rubber band.
		scroll = wanted < 0 ? wanted / 3 : wanted > max ? max + (wanted - max) / 3 : wanted;
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		dragging = null;
		if (pressed && !scrolling && pressedClick != null)
			pressedClick.run();
		// Holding still before letting go is not a fling.
		if (!scrolling || System.nanoTime() - lastDragTime > 90_000_000L)
			velocity = 0;
		velocity = Math.max(-2600, Math.min(2600, velocity));
		pressed = scrolling = false;
		pressedClick = null;
		return true;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
		velocity = 0;
		scroll -= (float) scrollY * 46;
		return true;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		// Nothing drawn yet: the key that opened the menu arriving as text.
		if (hits.isEmpty() || binding != null)
			return false;
		String typed = event.codepointAsString();
		if (focus != null) {
			if (focusText.length() < 96) {
				focusText += typed;
				focusSet.accept(focusText);
			}
		} else if (search.length() < 24 && typed.matches("[A-Za-z0-9 _-]")) {
			search += typed;
			scroll = shownScroll = velocity = 0;
		}
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (binding != null) {
			bindSet.accept(key == InputConstants.KEY_ESCAPE ? Keybind.from(InputConstants.UNKNOWN)
					: Keybind.from(key));
			binding = null;
			GuiSfx.ON.play();
			return true;
		}
		if (key == InputConstants.KEY_BACKSPACE) {
			if (focus != null) {
				if (!focusText.isEmpty()) {
					focusText = focusText.substring(0, focusText.length() - 1);
					focusSet.accept(focusText);
				}
			} else if (!search.isEmpty()) {
				search = search.substring(0, search.length() - 1);
			}
			return true;
		}
		if (focus != null && key != InputConstants.KEY_ESCAPE) {
			if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)
				focus = null;
			return true;
		}
		// Until the first frame this is still the key press that opened the menu.
		if (!hits.isEmpty() && key == Aoba.getInstance().guiManager.clickGuiButton.getValue().getKeyCode()) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void removed() {
		GuiSfx.CLOSE.play();
		try {
			net.aoba.managers.SettingManager.saveSettings();
		} catch (java.io.IOException e) {
			com.mojang.logging.LogUtils.getLogger().error("Could not save settings", e);
		}
	}
}
