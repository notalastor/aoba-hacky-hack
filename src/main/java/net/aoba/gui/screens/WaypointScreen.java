package net.aoba.gui.screens;

import java.util.ArrayList;
import java.util.List;

import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.colors.Color;
import net.aoba.map.MapData;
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
	private static final int ENTER = 257, TAB = 258, BACKSPACE = 259, NUMPAD_ENTER = 335;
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
		focus = 0;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY,
			final float a) {
		super.extractRenderState(graphics, mouseX, mouseY, a);
		MapData data = module.getData();
		if (data == null)
			return;
		Renderer2D renderer = Aoba.getInstance().render2D;
		renderer.beginFrame(graphics, minecraft.getDeltaTracker());
		Font font = GuiManager.fontSetting.getValue().getRenderer();
		hits.clear();

		float h = 40 + ROWS * ROW + 34;
		float x = (width - PANEL) / 2f, y = (height - h) / 2f;
		renderer.drawBox(0, 0, width, height, DIM);
		renderer.drawRoundedBox(x - 2, y - 2, PANEL + 4, h + 4, 8, GOLD);
		renderer.drawRoundedBox(x, y, PANEL, h, 7, BACK);
		String title = editing == null ? "Waypoints" : creating ? "New waypoint" : "Edit waypoint";
		renderer.drawStringWithScale(title, x + 12, y + 10, PINK, 1.5f, font);
		renderer.drawBox(x + 10, y + 27, PANEL - 20, 1, CRIMSON);

		if (editing == null)
			drawList(renderer, font, data, x, y + 34, h);
		else
			drawEditor(renderer, font, data, x, y + 34, h);
	}

	private void drawList(Renderer2D renderer, Font font, MapData data, float x, float y, float h) {
		scroll = Math.max(0, Math.min(scroll, data.waypoints.size() - ROWS));
		if (data.waypoints.isEmpty())
			renderer.drawStringWithScale("No waypoints in this dimension yet.", x + 12, y + 8, FADED, 1f, font);
		for (int i = scroll; i < Math.min(data.waypoints.size(), scroll + ROWS); i++) {
			MapData.Waypoint point = data.waypoints.get(i);
			float ry = y + (i - scroll) * ROW;
			renderer.drawRoundedBox(x + 8, ry, PANEL - 16, ROW - 2, 4, ROW_BACK);
			WaypointRenderer.icon(renderer, point, x + 19, ry + 9, 11);
			int distance = (int) Math.hypot(point.x - minecraft.player.getX(), point.z - minecraft.player.getZ());
			String name = font.plainSubstrByWidth(point.name, 110);
			renderer.drawStringWithScale(name, x + 30, ry + 5, point.visible ? BONE : FADED, 1f, font);
			renderer.drawStringWithScale(distance + "m", x + 146, ry + 5, FADED, 1f, font);
			button(renderer, font, point.visible ? "Hide" : "Show", x + 184, ry + 2, 34, () -> {
				point.visible = !point.visible;
				data.save();
			});
			button(renderer, font, "Edit", x + 221, ry + 2, 30, () -> open(point));
			button(renderer, font, "Delete", x + 254, ry + 2, 36, () -> {
				data.waypoints.remove(point);
				data.save();
			});
		}
		button(renderer, font, "New", x + 8, y - 34 + h - 24, 60, () -> {
			open(module.newWaypoint("Point " + (data.waypoints.size() + 1), minecraft.player.getBlockX(),
					minecraft.player.getBlockY(), minecraft.player.getBlockZ()));
			creating = true;
		});
		button(renderer, font, "Close", x + PANEL - 68, y - 34 + h - 24, 60, this::onClose);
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

		button(renderer, font, "Save", x + 8, y - 34 + h - 24, 60, () -> save(data));
		button(renderer, font, "Cancel", x + PANEL - 68, y - 34 + h - 24, 60, this::onClose);
	}

	private void button(Renderer2D renderer, Font font, String label, float x, float y, float w, Runnable action) {
		renderer.drawRoundedBox(x, y, w, 14, 4, CRIMSON);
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
			if (creating)
				data.waypoints.add(editing);
			data.save();
			onClose();
		} catch (NumberFormatException e) {
			focus = 1;
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == 0) {
			for (Hit hit : hits) {
				if (event.x() >= hit.x && event.x() <= hit.x + hit.w && event.y() >= hit.y
						&& event.y() <= hit.y + hit.h) {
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
		if (hits.isEmpty() || editing == null || input[focus].length() >= 32)
			return false;
		String typed = event.codepointAsString();
		if (focus == 0 || typed.matches("[0-9-]"))
			input[focus] += typed;
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (editing != null) {
			if (event.key() == BACKSPACE) {
				if (!input[focus].isEmpty())
					input[focus] = input[focus].substring(0, input[focus].length() - 1);
				return true;
			}
			if (event.key() == TAB) {
				focus = (focus + 1) % 4;
				return true;
			}
			if (event.key() == ENTER || event.key() == NUMPAD_ENTER) {
				MapData data = module.getData();
				if (data != null)
					save(data);
				return true;
			}
		}
		return super.keyPressed(event);
	}
}
