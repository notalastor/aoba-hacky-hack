package net.aoba.gui.screens;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.utils.types.MouseButton;
import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.colors.Color;
import net.aoba.map.MapData;
import net.aoba.map.MapSfx;
import net.aoba.map.WaypointRenderer;
import net.aoba.module.modules.render.WorldMap;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** The waypoint list, and the editor for one waypoint. */
public class WaypointScreen extends Screen {
	private static final int ENTER = InputConstants.KEY_RETURN, NUMPAD_ENTER = InputConstants.KEY_NUMPADENTER,
			BACKSPACE = InputConstants.KEY_BACKSPACE, TAB = InputConstants.KEY_TAB;
	private static final int PANEL = 300, ROW = 20, ROWS = 8;
	private static final Shader DIM = Shader.solid(new Color(10, 2, 4, 170));
	private static final Shader BACK = Shader.solid(new Color(18, 5, 8, 245));
	private static final Shader ROW_BACK = Shader.solid(new Color(58, 13, 20, 200));
	private static final Shader GOLD = Shader.solid(new Color(230, 180, 34));
	private static final Shader CRIMSON = Shader.solid(new Color(193, 18, 31));
	private static final Shader PINK = Shader.solid(new Color(255, 45, 117));
	private static final Shader BONE = Shader.solid(new Color(244, 233, 220));
	private static final Shader FADED = Shader.solid(new Color(150, 120, 115));

	private record Hit(float x, float y, float w, float h, Runnable action) {
	}

	private final WorldMap module;
	private final List<Hit> hits = new ArrayList<>();
	/** Null while the list is showing. */
	private MapData.Waypoint editing;
	private boolean creating;
	/** Name, X, Y, Z. */
	private final String[] input = new String[4];
	private int focus, color, scroll;
	/** True while typing the name of a new set. */
	private boolean namingSet;
	private String set;
	private float intro;
	private long lastFrame = System.nanoTime();
	private int mouseX, mouseY;
	/** Shrinks the window on screens too small for it. */
	private float fit = 1;

	private WaypointScreen(WorldMap module) {
		super(Component.nullToEmpty("Waypoints"));
		this.module = module;
	}

	public static WaypointScreen list(WorldMap module) {
		return new WaypointScreen(module);
	}

	public static WaypointScreen create(WorldMap module, int x, int y, int z) {
		WaypointScreen screen = new WaypointScreen(module);
		MapData data = module.getData();
		screen.open(module.newWaypoint("Point " + (data.waypoints.size() + 1), x, y, z));
		screen.creating = true;
		return screen;
	}

	public static WaypointScreen edit(WorldMap module, MapData.Waypoint point) {
		WaypointScreen screen = new WaypointScreen(module);
		screen.open(point);
		return screen;
	}

	private void open(MapData.Waypoint point) {
		editing = point;
		creating = false;
		input[0] = point.name;
		input[1] = "" + point.x;
		input[2] = "" + point.y;
		input[3] = "" + point.z;
		color = point.color;
		set = point.set;
		focus = 0;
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

	@Override
	public void extractRenderState(final GuiGraphicsExtractor graphics, final int rawX, final int rawY,
			final float a) {
		super.extractRenderState(graphics, rawX, rawY, a);
		MapData data = module.getData();
		if (data == null)
			return;
		Renderer2D renderer = Aoba.getInstance().render2D;
		renderer.beginFrame(graphics, minecraft.getDeltaTracker());
		Font font = GuiManager.fontSetting.getValue().getRenderer();
		hits.clear();
		float needed = 40 + ROWS * ROW + 58 + 12;
		fit = Math.min(1f, Math.min(height / needed, width / (PANEL + 12f)));
		int mouseX = (int) (rawX / fit), mouseY = (int) (rawY / fit);
		this.mouseX = mouseX;
		this.mouseY = mouseY;

		// Slide up when opening.
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
		lastFrame = now;
		intro = module.animations.getValue() ? intro + (1f - intro) * (1f - (float) Math.exp(-14f * dt)) : 1f;

		float h = 40 + ROWS * ROW + 58;
		float x = (width / fit - PANEL) / 2f, y = (height / fit - h) / 2f + (1 - intro) * 30;
		renderer.drawBox(0, 0, width, height, DIM);
		graphics.pose().pushMatrix();
		graphics.pose().scale(fit, fit);
		renderer.drawRoundedBox(x - 2, y - 2, PANEL + 4, h + 4, 8, GOLD);
		renderer.drawRoundedBox(x, y, PANEL, h, 7, BACK);
		String title = namingSet ? "New set" : editing == null ? "Waypoints" : creating ? "New waypoint" : "Edit waypoint";
		renderer.drawStringWithScale(title, x + 12, y + 10, PINK, 1.5f, font);
		renderer.drawBox(x + 10, y + 27, PANEL - 20, 1, CRIMSON);

		if (namingSet)
			drawSetName(renderer, font, data, x, y + 34, h);
		else if (editing == null)
			drawList(renderer, font, data, x, y + 34, h);
		else
			drawEditor(renderer, font, data, x, y + 34, h);
		graphics.pose().popMatrix();
	}

	private void drawList(Renderer2D renderer, Font font, MapData data, float x, float y, float h) {
		// Which set is shown, with controls to switch, add and remove sets.
		button(renderer, font, "<", x + 8, y, 16, () -> data.cycleSet(-1));
		String current = "Set: " + font.plainSubstrByWidth(data.currentSet, 90);
		renderer.drawStringWithScale(current, x + 30, y + 3, GOLD, 1f, font);
		button(renderer, font, ">", x + 150, y, 16, () -> data.cycleSet(1));
		button(renderer, font, "+ Set", x + 184, y, 46, () -> {
			namingSet = true;
			input[0] = "";
			focus = 0;
		});
		if (!data.currentSet.equals(MapData.DEFAULT_SET))
			button(renderer, font, "Remove set", x + 234, y, 58, data::removeSet);
		y += 22;

		List<MapData.Waypoint> points = data.waypoints.stream()
				.filter(point -> point.death || point.set.equals(data.currentSet)).toList();
		scroll = Math.max(0, Math.min(scroll, points.size() - ROWS));
		if (points.isEmpty())
			renderer.drawStringWithScale("No waypoints in this set yet.", x + 12, y + 8, FADED, 1f, font);
		for (int i = scroll; i < Math.min(points.size(), scroll + ROWS); i++) {
			MapData.Waypoint point = points.get(i);
			float ry = y + (i - scroll) * ROW;
			renderer.drawRoundedBox(x + 8, ry, PANEL - 16, ROW - 2, 4, ROW_BACK);
			WaypointRenderer.icon(renderer, point, x + 19, ry + 9, 11);
			int distance = (int) Math.hypot(point.x - minecraft.player.getX(), point.z - minecraft.player.getZ());
			String name = font.plainSubstrByWidth(point.name, 82);
			renderer.drawStringWithScale(name, x + 30, ry + 5, point.visible ? BONE : FADED, 1f, font);
			renderer.drawStringWithScale(distance + "m", x + 116, ry + 5, FADED, 1f, font);
			button(renderer, font, "Go", x + 156, ry + 2, 24, () -> {
				if (module.goTo(point.x, point.death ? Integer.valueOf(point.y) : null, point.z))
					onClose();
			});
			button(renderer, font, point.visible ? "Hide" : "Show", x + 184, ry + 2, 34, () -> {
				point.visible = !point.visible;
				data.save();
			});
			button(renderer, font, "Edit", x + 221, ry + 2, 30, () -> open(point));
			button(renderer, font, "Delete", x + 254, ry + 2, 36, () -> {
				data.waypoints.remove(point);
				data.save();
				MapSfx.DELETE.play();
			});
		}
		button(renderer, font, "New", x + 8, y - 56 + h - 24, 60, () -> {
			open(module.newWaypoint("Point " + (data.waypoints.size() + 1), minecraft.player.getBlockX(),
					minecraft.player.getBlockY(), minecraft.player.getBlockZ()));
			creating = true;
		});
		button(renderer, font, "Close", x + PANEL - 68, y - 56 + h - 24, 60, this::onClose);
	}

	private void drawSetName(Renderer2D renderer, Font font, MapData data, float x, float y, float h) {
		renderer.drawRoundedBox(x + 12, y, PANEL - 24, 20, 4, PINK);
		renderer.drawRoundedBox(x + 13, y + 1, PANEL - 26, 18, 3, ROW_BACK);
		renderer.drawStringWithScale(input[0] + "_", x + 19, y + 6, BONE, 1f, font);
		button(renderer, font, "Create", x + 8, y - 34 + h - 24, 60, () -> createSet(data));
		button(renderer, font, "Back", x + PANEL - 68, y - 34 + h - 24, 60, () -> namingSet = false);
	}

	private void createSet(MapData data) {
		if (input[0].isBlank())
			return;
		data.addSet(input[0].trim());
		namingSet = false;
		MapSfx.SAVE.play();
	}

	private void drawEditor(Renderer2D renderer, Font font, MapData data, float x, float y, float h) {
		String[] labels = { "Name", "X", "Y", "Z" };
		for (int i = 0; i < 4; i++) {
			int field = i;
			float ry = y + i * 24;
			renderer.drawStringWithScale(labels[i], x + 14, ry + 6, GOLD, 1f, font);
			renderer.drawRoundedBox(x + 59, ry, PANEL - 71, 20, 4, focus == i ? PINK : CRIMSON);
			renderer.drawRoundedBox(x + 60, ry + 1, PANEL - 73, 18, 3, ROW_BACK);
			renderer.drawStringWithScale(input[i] + (focus == i ? "_" : ""), x + 66, ry + 6, BONE, 1f, font);
			hits.add(new Hit(x + 59, ry, PANEL - 71, 20, () -> focus = field));
		}
		renderer.drawStringWithScale("Color", x + 14, y + 102, GOLD, 1f, font);
		renderer.drawRoundedBox(x + 60, y + 98, 40, 16, 4, WaypointRenderer.solid(color));
		hits.add(new Hit(x + 60, y + 98, 40, 16, () -> color = WorldMap.nextColor(color)));
		renderer.drawStringWithScale("Set", x + 14, y + 126, GOLD, 1f, font);
		button(renderer, font, font.plainSubstrByWidth(set, 100), x + 60, y + 123, 110,
				() -> set = data.sets.get(Math.floorMod(data.sets.indexOf(set) + 1, data.sets.size())));

		button(renderer, font, "Save", x + 8, y - 34 + h - 24, 60, () -> save(data));
		button(renderer, font, "Cancel", x + PANEL - 68, y - 34 + h - 24, 60, this::onClose);
	}

	private void button(Renderer2D renderer, Font font, String label, float x, float y, float w, Runnable action) {
		boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 14;
		float grow = hover && module.animations.getValue() ? 1 : 0;
		renderer.drawRoundedBox(x - grow, y - grow, w + grow * 2, 14 + grow * 2, 4, hover ? PINK : CRIMSON);
		renderer.drawStringWithScale(label, x + (w - font.width(label)) / 2, y + 3, BONE, 1f, font);
		hits.add(new Hit(x, y, w, 14, action));
	}

	private void save(MapData data) {
		try {
			int x = Integer.parseInt(input[1]), y = Integer.parseInt(input[2]), z = Integer.parseInt(input[3]);
			editing.name = input[0].isBlank() ? "Point" : input[0].trim();
			editing.x = x;
			editing.y = y;
			editing.z = z;
			editing.color = color;
			editing.set = set;
			if (creating) {
				data.waypoints.add(editing);
				module.ping(editing);
			}
			data.save();
			MapSfx.SAVE.play();
			onClose();
		} catch (NumberFormatException e) {
			MapSfx.ERROR.play();
			focus = 1;
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == MouseButton.LEFT) {
			for (Hit hit : hits) {
				double px = event.x() / fit, py = event.y() / fit;
				if (px >= hit.x && px <= hit.x + hit.w && py >= hit.y && py <= hit.y + hit.h) {
					MapSfx.CLICK.play();
					hit.action.run();
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		scroll -= (int) Math.signum(scrollY);
		return true;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		// Nothing drawn yet: this is the hotkey that opened the screen arriving as text.
		if (hits.isEmpty() || editing == null && !namingSet || input[focus].length() >= 32)
			return false;
		String typed = event.codepointAsString();
		if (namingSet || focus == 0 || typed.matches("[0-9-]"))
			input[focus] += typed;
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (editing != null || namingSet) {
			if (event.key() == BACKSPACE) {
				if (!input[focus].isEmpty())
					input[focus] = input[focus].substring(0, input[focus].length() - 1);
				return true;
			}
			if (event.key() == TAB && !namingSet) {
				focus = (focus + 1) % 4;
				return true;
			}
			if (event.key() == ENTER || event.key() == NUMPAD_ENTER) {
				MapData data = module.getData();
				if (data != null) {
					if (namingSet)
						createSet(data);
					else
						save(data);
				}
				return true;
			}
		}
		return super.keyPressed(event);
	}
}
