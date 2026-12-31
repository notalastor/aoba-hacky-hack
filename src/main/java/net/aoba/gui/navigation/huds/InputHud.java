/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.gui.navigation.huds;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.UIElement;
import net.aoba.gui.navigation.HudWindow;
import net.aoba.gui.theme.Theme;
import net.aoba.gui.types.Rectangle;
import net.aoba.gui.types.ResizeMode;
import net.aoba.managers.SettingManager;
import net.aoba.rendering.Renderer2D;
import net.aoba.settings.types.BooleanSetting;
import net.minecraft.client.gui.Font;

/** The held movement keys and mouse buttons, kept under the minimap unless dragged away. */
public class InputHud extends HudWindow {

	public static final BooleanSetting dock = BooleanSetting.builder().id("InputHud_under_map")
			.displayName("Keep Under Minimap").defaultValue(true).build();

	private static final float KEY = 40, ROW = 28, SMALL = 24, GAP = 4;
	private static final float WIDTH = KEY * 3 + GAP * 2, HEIGHT = ROW * 2 + SMALL * 2 + GAP * 3;

	public InputHud(int x, int y) {
		super("InputHud", x, y, WIDTH, HEIGHT);
		SettingManager.registerGlobalSetting(dock);
		setProperty(UIElement.MinWidthProperty, WIDTH);
		setProperty(UIElement.MaxWidthProperty, WIDTH);
		setProperty(UIElement.MinHeightProperty, HEIGHT);
		setProperty(UIElement.MaxHeightProperty, HEIGHT);
		resizeMode = ResizeMode.None;
	}

	@Override
	public void draw(Renderer2D renderer, float partialTicks) {
		boolean isVisible = getProperty(UIElement.IsVisibleProperty);
		if (isVisible && MC.player != null) {
			if (dock.getValue())
				dockUnderMap();
			Rectangle pos = position.getValue();
			float x = pos.x(), y = pos.y();
			var keys = MC.player.input.keyPresses;
			key(renderer, "W", x + KEY + GAP, y, KEY, ROW, keys.forward());
			y += ROW + GAP;
			key(renderer, "A", x, y, KEY, ROW, keys.left());
			key(renderer, "S", x + KEY + GAP, y, KEY, ROW, keys.backward());
			key(renderer, "D", x + (KEY + GAP) * 2, y, KEY, ROW, keys.right());
			y += ROW + GAP;
			key(renderer, "Space", x, y, WIDTH, SMALL, keys.jump());
			y += SMALL + GAP;
			float half = (WIDTH - GAP) / 2;
			key(renderer, "LMB", x, y, half, SMALL, MC.mouseHandler.isLeftPressed());
			key(renderer, "RMB", x + half + GAP, y, half, SMALL, MC.mouseHandler.isRightPressed());
		}

		super.draw(renderer, partialTicks);
	}

	private void key(Renderer2D renderer, String label, float x, float y, float w, float h, boolean down) {
		int color = Theme.hud(x + y);
		Theme.glow(renderer, x, y, w, h, 5, color);
		renderer.drawRoundedBox(x, y, w, h, 5,
				Theme.solid(down ? color : Theme.shade(0xC8120508, false)));
		renderer.drawRoundedBoxOutline(x, y, w, h, 5, 1.5f, Theme.solid(color));
		Font font = GuiManager.fontSetting.getValue().getRenderer();
		renderer.drawShadowString(label, x + (w - Theme.width(label, font)) / 2, y + (h - 16) / 2,
				Theme.solid(0xFFF4E9DC), Theme.solid(Theme.SHADOW), 2, font);
		Theme.glare(Theme.on(renderer), x + 1, y + 1, w - 2, h - 2, 4, 1, false);
	}

	private void dockUnderMap() {
		MinimapHud map = Aoba.getInstance().guiManager.minimapHud;
		Rectangle spot = map.underMap();
		if (spot == null)
			return;
		position.setX(Math.max(0, spot.x() - WIDTH * scale() / 2));
		position.setY(spot.y());
		makeRoom();
	}

	/** Moves other HUD texts that would sit on the keys to below them. */
	private void makeRoom() {
		Rectangle keys = position.getValue();
		float left = keys.x(), right = left + WIDTH * scale(), top = keys.y(), free = top + HEIGHT * scale() + 4;
		var gui = Aoba.getInstance().guiManager;
		List<HudWindow> others = new ArrayList<>(gui.huds);
		others.sort(Comparator.comparing(hud -> hud.position.getY()));
		for (HudWindow hud : others) {
			if (hud == this || hud == gui.minimapHud || hud == gui.armorHud || !hud.activated.getValue())
				continue;
			Rectangle r = hud.screenBounds();
			// Text HUDs report a box narrower than their text.
			float tall = Math.min(r.height(), 20);
			if (r.x() >= right || r.x() + Math.max(r.width(), 180) <= left || r.y() + tall <= top)
				continue;
			if (r.y() < free)
				hud.position.setY(free);
			free = Math.max(free, hud.position.getY() + tall + 2);
		}
	}
}
