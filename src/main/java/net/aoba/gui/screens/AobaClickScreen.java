package net.aoba.gui.screens;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.utils.types.MouseButton;
import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.GuiSfx;
import net.aoba.gui.colors.Color;
import net.aoba.gui.navigation.HudWindow;
import net.aoba.gui.types.Rectangle;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.Setting;
import net.aoba.settings.friends.Friend;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.ColorSetting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.IntegerSetting;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.input.Keybind;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

/**
 * The client menu: tabs and a sidebar, module cards in three columns and the
 * selected module's settings on the right. Laid out in its own units and scaled
 * to fit the window.
 */
public class AobaClickScreen extends Screen {
	private static final float W = 920, H = 500;
	private static final float SIDE = 156, PANEL_X = 700, TOP = 100;
	private static final float CARD_W = 168, GAP = 8;

	private static final Map<Integer, Shader> SHADERS = new HashMap<>();
	private static final int VOID = 0xF8120508, BAR = 0xFF17070B, CARD = 0xFF1F0A10, CARD_HOVER = 0xFF2C0E17,
			LINE = 0xFF48131F, TRACK = 0xFF3A0D14, CRIMSON = 0xFFC1121F, PINK = 0xFFFF2D75, GOLD = 0xFFE6B422,
			BONE = 0xFFF4E9DC, FADED = 0xFF9A7B76;

	private static final String HUD = "HUD", FRIENDS = "Friends", SETTINGS = "Settings";

	/** Remembered between openings. */
	private static String page;
	private static Module selected;

	private record Hit(String id, float x, float y, float w, float h, Runnable action, Setting<?> slider) {
	}

	private static class Ember {
		float x, y, speed, size, phase;
	}

	private final List<Hit> hits = new ArrayList<>();
	private final Map<String, Float> anim = new HashMap<>();
	private final Ember[] embers = new Ember[46];
	private final Random random = new Random();

	private Renderer2D renderer;
	private Font font;
	private float k = 1, originX, originY, mouseX, mouseY, dt;
	private float open, slide, scroll, shownScroll, panelScroll, contentHeight, panelHeight;
	private float clipTop, clipBottom;
	private long lastFrame = System.nanoTime();
	private String search = "", hovered = "";
	private KeybindSetting binding;
	private StringSetting typing;
	private Setting<?> dragging;
	private float dragX, dragW, zoom = 1;
	private Module panelShown;

	public AobaClickScreen() {
		super(Component.nullToEmpty("Client Menu"));
		if (page == null || !pages().contains(page))
			page = categories().get(0);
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

	private static List<String> categories() {
		List<String> order = List.of("Combat", "Movement", "Render", "World", "Misc");
		List<String> names = new ArrayList<>(Category.getAllCategories().keySet());
		names.removeIf(name -> Aoba.getInstance().moduleManager.modules.stream()
				.noneMatch(m -> m.getCategory() != null && m.getCategory().getName().equals(name)));
		names.sort(Comparator.<String>comparingInt(n -> order.contains(n) ? order.indexOf(n) : order.size())
				.thenComparing(n -> n));
		return names;
	}

	private static List<String> pages() {
		List<String> pages = categories();
		pages.addAll(List.of(HUD, FRIENDS, SETTINGS));
		return pages;
	}

	private List<Module> visibleModules() {
		String query = search.toLowerCase();
		return Aoba.getInstance().moduleManager.modules.stream()
				.filter(m -> query.isEmpty()
						? m.getCategory() != null && m.getCategory().getName().equals(page)
						: m.getName().toLowerCase().contains(query))
				.sorted(Comparator.comparing(Module::getName, String.CASE_INSENSITIVE_ORDER)).toList();
	}

	private void show(String name) {
		if (name.equals(page) && search.isEmpty())
			return;
		page = name;
		search = "";
		scroll = shownScroll = 0;
		slide = 0;
		GuiSfx.TAB.play();
	}

	// ---- drawing helpers

	private static Shader color(int argb) {
		return SHADERS.computeIfAbsent(argb, c -> Shader
				.solid(new Color((c >> 16) & 255, (c >> 8) & 255, c & 255, (c >>> 24) & 255)));
	}

	private static int alpha(int argb, float a) {
		return (argb & 0xFFFFFF) | (Math.max(0, Math.min(255, (int) (a * 255))) << 24);
	}

	private static int mix(int a, int b, float t) {
		int out = 0;
		for (int shift = 0; shift < 32; shift += 8) {
			int from = (a >>> shift) & 255, to = (b >>> shift) & 255;
			out |= ((int) (from + (to - from) * t) & 255) << shift;
		}
		return out;
	}

	private void box(float x, float y, float w, float h, float r, int argb) {
		renderer.drawRoundedBox(x, y, w, h, r, color(argb));
	}

	private void text(String s, float x, float y, int argb, float scale) {
		renderer.drawStringWithScale(s, x, y, color(argb), scale, font);
	}

	private String fit(String s, float width, float scale) {
		return font.width(s) * scale <= width ? s : font.plainSubstrByWidth(s, (int) (width / scale) - 6) + "..";
	}

	private static int rgb(Color c) {
		return Math.round(c.getRed() * 255) << 16 | Math.round(c.getGreen() * 255) << 8
				| Math.round(c.getBlue() * 255);
	}

	/** A value that eases towards its target every frame. */
	private float ease(String id, float target) {
		float value = anim.getOrDefault(id, target);
		value = GuiManager.guiAnimations.getValue() ? value + (target - value) * (1 - (float) Math.exp(-16 * dt))
				: target;
		anim.put(id, value);
		return value;
	}

	private boolean over(float x, float y, float w, float h) {
		return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h && mouseY >= clipTop
				&& mouseY < clipBottom;
	}

	private void hit(String id, float x, float y, float w, float h, Runnable action, Setting<?> slider) {
		float top = Math.max(y, clipTop), bottom = Math.min(y + h, clipBottom);
		if (bottom > top)
			hits.add(new Hit(id, x, top, w, bottom - top, action, slider));
	}

	private void clip(float x, float y, float w, float h) {
		clipTop = y;
		clipBottom = y + h;
		renderer.beginClip(new Rectangle(x, y, w, h));
	}

	private void unclip() {
		renderer.endClip();
		clipTop = -10000;
		clipBottom = 10000;
	}

	private void toggle(String id, float x, float y, boolean on) {
		float t = ease(id, on ? 1 : 0);
		if (t > 0.05f)
			box(x - 2, y - 2, 34, 20, 10, alpha(GOLD, 0.22f * t));
		box(x, y, 30, 16, 8, mix(TRACK, GOLD, t));
		renderer.drawEllipse(x + 8 + 14 * t, y + 8, 6, color(mix(FADED, BONE, t)));
	}

	private void button(String id, String label, float x, float y, float w, Runnable action) {
		boolean hover = over(x, y, w, 20);
		float t = ease("button." + id, hover ? 1 : 0);
		box(x - t, y - t, w + t * 2, 20 + t * 2, 6, mix(TRACK, CRIMSON, t));
		text(label, x + (w - font.width(label)) / 2f, y + 6, BONE, 1f);
		hit(id, x, y, w, 20, action, null);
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

		drawHeader();
		drawSidebar();
		drawContent();
		drawPanel();

		graphics.pose().popMatrix();

		String now_ = hits.stream().filter(h -> over(h.x, h.y, h.w, h.h)).reduce((first, second) -> second)
				.map(Hit::id).orElse("");
		if (!now_.equals(hovered)) {
			hovered = now_;
			if (hovered.startsWith("card.") || hovered.startsWith("tab.") || hovered.startsWith("side."))
				GuiSfx.HOVER.play();
		}
	}

	private void drawEmbers() {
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

	private void drawHeader() {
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
		hit("close", W - 40, 16, 24, 24, this::onClose, null);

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
			hit("tab." + name, x, 58, w, 32, () -> show(name), null);
			x += w + 4;
		}
		box(ease("mark.x", markX) + 6, 87, ease("mark.w", markW) - 12, 3, 1.5f, GOLD);
	}

	private void drawSidebar() {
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
			hit("side." + name, 10, y, SIDE - 20, step - 4, () -> show(name), null);
		}
		button("classic", "Tools and macros", 10, H - 34, SIDE - 20, () -> {
			GuiSfx.CLICK.play();
			Aoba.getInstance().guiManager.openClassicGui(1);
		});
	}

	// ---- middle column

	private void drawContent() {
		float x = SIDE + 14, y = TOP + 22, w = PANEL_X - x - 10, h = H - y - 10;
		text(search.isEmpty() ? page.toUpperCase() : "SEARCH", x, TOP + 3, GOLD, 1.3f);

		scroll = Math.max(0, Math.min(scroll, contentHeight - h));
		shownScroll += (scroll - shownScroll) * (1 - (float) Math.exp(-18 * dt));
		float offset = y - shownScroll + (1 - slide) * 24;

		clip(x - 4, y - 2, w + 8, h + 2);
		if (!search.isEmpty() || categories().contains(page))
			drawModules(x, offset);
		else if (page.equals(HUD))
			drawHud(x, offset);
		else if (page.equals(FRIENDS))
			drawFriends(x, offset);
		else
			drawClientSettings(x, offset, w);
		unclip();

		if (contentHeight > h) {
			float bar = Math.max(24, h * h / contentHeight);
			box(PANEL_X - 9, y + (h - bar) * shownScroll / (contentHeight - h), 3, bar, 1.5f, CRIMSON);
		}
	}

	/** The first few numbers of an enabled module get sliders on its card. */
	private static List<Setting<?>> quickSettings(Module module) {
		return module.getSettings().stream()
				.filter(s -> s instanceof FloatSetting || s instanceof IntegerSetting).limit(3)
				.<Setting<?>>map(s -> s).toList();
	}

	private void drawModules(float x, float top) {
		float[] columns = new float[3];
		List<Module> modules = visibleModules();
		for (Module module : modules) {
			int column = columns[1] < columns[0] ? 1 : 0;
			if (columns[2] < columns[column])
				column = 2;
			float cx = x + column * (CARD_W + GAP), cy = top + columns[column];
			String key = module.getName();
			boolean on = module.state.getValue();
			List<Setting<?>> quick = quickSettings(module);
			float height = ease("height." + key, on && !quick.isEmpty() ? 46 + quick.size() * 28 : 46);
			columns[column] += height + GAP;
			if (cy + height < clipTop || cy > clipBottom)
				continue;

			float hover = ease("hover." + key, over(cx, cy, CARD_W, height) ? 1 : 0);
			float lift = hover * 2;
			cy -= lift;
			int border = module == selected ? GOLD : mix(LINE, CRIMSON, Math.max(hover, on ? 0.7f : 0));
			if (hover > 0.02f)
				box(cx - 3, cy - 1, CARD_W + 6, height + 7, 12, alpha(CRIMSON, 0.16f * hover));
			box(cx, cy, CARD_W, height, 10, border);
			box(cx + 1, cy + 1, CARD_W - 2, height - 2, 9, mix(CARD, CARD_HOVER, hover));

			boolean blocked = module.isDetectable(Aoba.getInstance().moduleManager.antiCheat.getValue());
			text(fit(key, CARD_W - 52, 1.15f), cx + 10, cy + 10, on ? BONE : mix(FADED, BONE, hover), 1.15f);
			text(blocked ? "Blocked" : on ? "Enabled" : "Disabled", cx + 10, cy + 27, on ? GOLD : FADED, 1f);
			toggle("toggle." + key, cx + CARD_W - 40, cy + 11, on);

			hit("card." + key, cx, cy, CARD_W, height, () -> {
				selected = module;
				panelScroll = 0;
				GuiSfx.CLICK.play();
			}, null);
			hit("switch." + key, cx + CARD_W - 46, cy + 6, 42, 28, () -> {
				module.toggle();
				selected = module;
				(module.state.getValue() ? GuiSfx.ON : GuiSfx.OFF).play();
			}, null);

			float sy = cy + 46;
			for (Setting<?> setting : quick) {
				if (sy + 24 > cy + height)
					break;
				slider(setting, cx + 10, sy, CARD_W - 20);
				sy += 28;
			}
		}
		contentHeight = Math.max(columns[0], Math.max(columns[1], columns[2])) + 6;
		if (modules.isEmpty())
			text("No module matches \"" + search + "\".", x, top + 6, FADED, 1f);
	}

	private void drawHud(float x, float top) {
		List<HudWindow> huds = Aoba.getInstance().guiManager.huds.stream()
				.filter(h -> h != Aoba.getInstance().guiManager.minimapHud).toList();
		button("move", "Move HUD elements", x, top, 160, () -> {
			GuiSfx.CLICK.play();
			Aoba.getInstance().guiManager.openClassicGui(2);
		});
		for (int i = 0; i < huds.size(); i++) {
			HudWindow hud = huds.get(i);
			float cx = x + (i % 3) * (CARD_W + GAP), cy = top + 28 + (i / 3) * 44;
			boolean on = hud.activated.getValue();
			box(cx, cy, CARD_W, 36, 9, on ? CRIMSON : LINE);
			box(cx + 1, cy + 1, CARD_W - 2, 34, 8, over(cx, cy, CARD_W, 36) ? CARD_HOVER : CARD);
			text(fit(hud.getID().replace("Hud", ""), CARD_W - 52, 1.15f), cx + 10, cy + 13, BONE, 1.15f);
			toggle("hud." + hud.getID(), cx + CARD_W - 40, cy + 10, on);
			hit("card.hud." + hud.getID(), cx, cy, CARD_W, 36, () -> {
				hud.activated.setValue(!hud.activated.getValue());
				(hud.activated.getValue() ? GuiSfx.ON : GuiSfx.OFF).play();
			}, null);
		}
		contentHeight = 28 + ((huds.size() + 2) / 3) * 44;
	}

	private void drawFriends(float x, float top) {
		var friends = Aoba.getInstance().friendsList;
		Map<java.util.UUID, String> names = new java.util.LinkedHashMap<>();
		for (Friend friend : friends.getFriends())
			names.put(friend.getUUID(), friend.getUsername());
		if (minecraft.getConnection() != null)
			for (PlayerInfo info : minecraft.getConnection().getOnlinePlayers())
				if (!info.getProfile().id().equals(minecraft.player.getUUID()))
					names.put(info.getProfile().id(), info.getProfile().name());

		float y = top;
		if (names.isEmpty())
			text("No other players online and no friends added yet.", x, y + 6, FADED, 1f);
		for (var entry : names.entrySet()) {
			boolean friend = friends.contains(entry.getKey());
			box(x, y, 3 * CARD_W + 2 * GAP, 28, 8, friend ? alpha(GOLD, 0.6f) : LINE);
			box(x + 1, y + 1, 3 * CARD_W + 2 * GAP - 2, 26, 7, CARD);
			text(entry.getValue(), x + 12, y + 9, friend ? GOLD : BONE, 1.15f);
			button("friend." + entry.getKey(), friend ? "Remove" : "Add friend", x + 3 * CARD_W + 2 * GAP - 92, y + 4,
					84, () -> {
						if (friend)
							friends.removeFriend(entry.getKey());
						else
							friends.addFriend(entry.getValue(), entry.getKey());
						friends.save();
						(friend ? GuiSfx.OFF : GuiSfx.ON).play();
					});
			y += 34;
		}
		contentHeight = y - top + 6;
	}

	private void drawClientSettings(float x, float top, float w) {
		float y = top;
		for (Setting<?> setting : List.<Setting<?>>of(Aoba.getInstance().guiManager.clickGuiButton,
				GuiManager.guiSounds, GuiManager.guiAnimations, GuiManager.enableTooltips))
			y += row(setting, x, y, w);
		button("options", "More client options", x, y + 6, 170, () -> {
			GuiSfx.CLICK.play();
			Aoba.getInstance().guiManager.openClassicGui(2);
		});
		contentHeight = y - top + 34;
	}

	// ---- settings

	private void drawPanel() {
		float x = PANEL_X, y = TOP, w = W - x - 12, h = H - y - 12;
		box(x, y, w, h, 10, LINE);
		box(x + 1, y + 1, w - 2, h - 2, 9, BAR);
		text("SETTINGS", x + 12, y + 10, GOLD, 1.3f);
		if (selected == null) {
			text("Click a module to see", x + 12, y + 34, FADED, 1f);
			text("all of its settings.", x + 12, y + 46, FADED, 1f);
			return;
		}
		float view = h - 34;
		panelScroll = Math.max(0, Math.min(panelScroll, panelHeight - view));
		// Settings slide in when another module is picked.
		if (panelShown != selected) {
			panelShown = selected;
			anim.put("panel", 0f);
		}
		float in = ease("panel", 1);

		clip(x + 2, y + 30, w - 4, view);
		float left = x + 12 + (1 - in) * 20, width = w - 24;
		float top = y + 32 - panelScroll;
		float at = top;
		text(fit(selected.getName(), width, 1.4f), left, at, BONE, 1.4f);
		at += 18;
		for (String line : wrap(selected.getDescription(), width)) {
			text(line, left, at, FADED, 1f);
			at += 11;
		}
		at += 8;
		if (selected instanceof ModuleScreen own) {
			button("own." + selected.getName(), own.screenButtonLabel(), left, at, width, () -> {
				GuiSfx.CLICK.play();
				minecraft.gui.setScreen(own.createScreen(this));
			});
			at += 28;
		}
		for (Setting<?> setting : selected.getSettings())
			if (setting != selected.state)
				at += row(setting, left, at, width);
		panelHeight = at - top + 6;
		unclip();
	}

	private List<String> wrap(String text, float width) {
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

	/** Draws one setting and returns the height it took. */
	@SuppressWarnings({ "unchecked", "rawtypes" })
	private float row(Setting<?> setting, float x, float y, float w) {
		String id = "set." + setting.ID;
		if (setting instanceof FloatSetting || setting instanceof IntegerSetting) {
			slider(setting, x, y, w);
			return 30;
		}
		String name = setting.displayName;
		if (setting instanceof BooleanSetting flag) {
			text(fit(name, w - 36, 1f), x, y + 6, BONE, 1f);
			toggle(id, x + w - 30, y + 2, flag.getValue());
			hit(id, x, y, w, 20, () -> {
				flag.setValue(!flag.getValue());
				(flag.getValue() ? GuiSfx.ON : GuiSfx.OFF).play();
			}, null);
			return 24;
		}
		text(name, x, y, FADED, 1f);
		String value;
		Runnable action;
		if (setting instanceof EnumSetting choice) {
			value = choice.getValue().toString();
			action = () -> {
				Enum current = (Enum) choice.getValue();
				Object[] all = current.getDeclaringClass().getEnumConstants();
				choice.setValue(all[(current.ordinal() + 1) % all.length]);
			};
		} else if (setting instanceof KeybindSetting key) {
			value = binding == key ? "Press a key..." : key.getValue().getKey().getDisplayName().getString();
			action = () -> binding = key;
		} else if (setting instanceof StringSetting string) {
			value = string.getValue() + (typing == string ? "_" : "");
			action = () -> typing = string;
		} else if (setting instanceof ColorSetting tint) {
			value = "Next color";
			action = () -> {
				int[] palette = { CRIMSON, PINK, GOLD, BONE, 0xFF3CC878, 0xFF46A0FF, 0xFFA45CFF };
				int current = 0;
				for (int i = 0; i < palette.length; i++)
					if ((palette[i] & 0xFFFFFF) == rgb(tint.getValue()))
						current = i + 1;
				int next = palette[current % palette.length];
				tint.setValue(new Color((next >> 16) & 255, (next >> 8) & 255, next & 255,
						Math.round(tint.getValue().getAlpha() * 255)));
			};
		} else {
			value = "Edit in classic menu";
			action = () -> Aoba.getInstance().guiManager.openClassicGui(0);
		}
		boolean active = binding == setting || typing == setting;
		box(x, y + 11, w, 19, 6, active ? PINK : over(x, y + 11, w, 19) ? CRIMSON : LINE);
		box(x + 1, y + 12, w - 2, 17, 5, CARD);
		float room = w - 14;
		if (setting instanceof ColorSetting tint) {
			box(x + w - 24, y + 14, 20, 13, 3, 0xFF000000 | rgb(tint.getValue()));
			room -= 26;
		}
		text(fit(value, room, 1f), x + 7, y + 17, BONE, 1f);
		hit(id, x, y + 11, w, 19, () -> {
			GuiSfx.CLICK.play();
			action.run();
		}, null);
		return 35;
	}

	private void slider(Setting<?> setting, float x, float y, float w) {
		float min, max, value;
		String shown;
		if (setting instanceof FloatSetting f) {
			min = f.min_value;
			max = f.max_value;
			value = f.getValue();
			shown = f.step >= 1 ? "" + Math.round(value) : String.format("%.2f", value);
		} else {
			IntegerSetting i = (IntegerSetting) setting;
			min = i.min_value;
			max = i.max_value;
			value = i.getValue();
			shown = "" + i.getValue();
		}
		text(fit(setting.displayName, w - font.width(shown) - 8, 1f), x, y, FADED, 1f);
		text(shown, x + w - font.width(shown), y, GOLD, 1f);
		float t = max > min ? Math.max(0, Math.min(1, (value - min) / (max - min))) : 0;
		t = ease("slider." + setting.ID, t);
		boolean hot = dragging == setting || over(x, y + 9, w, 14);
		box(x, y + 14, w, 4, 2, TRACK);
		box(x, y + 14, Math.max(4, w * t), 4, 2, GOLD);
		if (hot)
			renderer.drawEllipse(x + w * t, y + 16, 9, color(alpha(GOLD, 0.25f)));
		renderer.drawEllipse(x + w * t, y + 16, hot ? 6 : 5, color(GOLD));
		hit("slider." + setting.ID, x - 4, y + 8, w + 8, 16, () -> {
			dragging = setting;
			dragX = x;
			dragW = w;
			drag();
		}, setting);
	}

	private void drag() {
		float t = Math.max(0, Math.min(1, (mouseX - dragX) / dragW));
		if (dragging instanceof FloatSetting f) {
			float before = f.getValue();
			f.setValue(f.min_value + t * (f.max_value - f.min_value));
			if (before != f.getValue())
				GuiSfx.SLIDE.play();
		} else if (dragging instanceof IntegerSetting i) {
			int before = i.getValue();
			i.setValue(Math.round(i.min_value + t * (i.max_value - i.min_value)));
			if (before != i.getValue())
				GuiSfx.SLIDE.play();
		}
	}

	// ---- input

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (binding != null) {
			binding = null;
			return true;
		}
		typing = null;
		// Topmost first: things drawn later sit on top.
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit hit = hits.get(i);
			float x = mouseX, y = mouseY;
			if (x >= hit.x && x < hit.x + hit.w && y >= hit.y && y < hit.y + hit.h) {
				// Right-click a card to switch it without aiming at the toggle.
				if (event.button() == MouseButton.RIGHT && hit.id.startsWith("card.") && !hit.id.startsWith("card.hud.")) {
					String name = hit.id.substring(5);
					Module module = Aoba.getInstance().moduleManager.getModuleByName(name);
					if (module != null) {
						module.toggle();
						(module.state.getValue() ? GuiSfx.ON : GuiSfx.OFF).play();
					}
				} else if (event.button() == MouseButton.LEFT) {
					hit.action.run();
				}
				return true;
			}
		}
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (dragging == null)
			return false;
		mouseX = (float) ((event.x() - originX) / zoom);
		drag();
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		dragging = null;
		return true;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
		if (mouseX >= PANEL_X)
			panelScroll -= (float) scrollY * 30;
		else
			scroll -= (float) scrollY * 46;
		return true;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		// Nothing drawn yet: the key that opened the menu arriving as text.
		if (hits.isEmpty() || binding != null)
			return false;
		String typed = event.codepointAsString();
		if (typing != null) {
			typing.setValue(typing.getValue() + typed);
		} else if (search.length() < 24 && typed.matches("[A-Za-z0-9 _-]")) {
			search += typed;
			scroll = shownScroll = 0;
		}
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (binding != null) {
			binding.setValue(key == InputConstants.KEY_ESCAPE ? Keybind.from(InputConstants.UNKNOWN)
					: Keybind.from(key));
			binding = null;
			GuiSfx.ON.play();
			return true;
		}
		if (key == InputConstants.KEY_BACKSPACE) {
			if (typing != null) {
				String value = typing.getValue();
				if (!value.isEmpty())
					typing.setValue(value.substring(0, value.length() - 1));
			} else if (!search.isEmpty()) {
				search = search.substring(0, search.length() - 1);
			}
			return true;
		}
		if (key == InputConstants.KEY_RETURN && typing != null) {
			typing = null;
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
