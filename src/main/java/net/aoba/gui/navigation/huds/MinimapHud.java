package net.aoba.gui.navigation.huds;

import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.gui.UIElement;
import net.aoba.gui.navigation.HudWindow;
import net.aoba.gui.types.Rectangle;
import net.aoba.gui.types.ResizeMode;
import net.aoba.map.MapData;
import net.aoba.map.MapRenderer;
import net.aoba.module.modules.render.WorldMap;
import net.aoba.rendering.Renderer2D;
import net.minecraft.client.gui.Font;

/** North-up minimap. Needs the WorldMap module enabled to record terrain. */
public class MinimapHud extends HudWindow {
	public MinimapHud(float x, float y) {
		super("MinimapHud", x, y, 180f, 200f);
		setProperty(UIElement.MinHeightProperty, 200.0f);
		setProperty(UIElement.MinWidthProperty, 180.0f);
		resizeMode = ResizeMode.WidthAndHeight;
	}

	@Override
	public void draw(Renderer2D renderer, float partialTicks) {
		if (getProperty(UIElement.IsVisibleProperty) && MC.player != null) {
			Rectangle pos = getActualSize();
			float x = pos.x(), y = pos.y(), w = pos.width(), h = pos.height();
			renderer.drawOutlinedRoundedBox(x, y, w, h, GuiManager.roundingRadius.getValue(),
					GuiManager.windowBorderColor.getValue(), GuiManager.windowBackgroundColor.getValue());

			float mx = x + 6, my = y + 6, mw = w - 12, mh = h - 28;
			WorldMap module = Aoba.getInstance().moduleManager.worldmap;
			MapData data = module.state.getValue() ? module.getData() : null;
			Font font = GuiManager.fontSetting.getValue().getRenderer();
			String label = "Enable WorldMap";
			if (data != null) {
				MapRenderer.draw(renderer, data, mx, my, mw, mh, MC.player.getX(), MC.player.getZ(), 1.5f,
						module.trails.getValue());
				// Player marker plus a line showing the facing direction.
				float cx = mx + mw / 2, cy = my + mh / 2;
				double yaw = Math.toRadians(MC.player.getYRot());
				renderer.drawLine(cx, cy, cx - (float) Math.sin(yaw) * 10, cy + (float) Math.cos(yaw) * 10, 2,
						GuiManager.foregroundColor.getValue());
				renderer.drawEllipse(cx, cy, 3, GuiManager.foregroundColor.getValue());
				label = MC.player.getBlockX() + ", " + MC.player.getBlockY() + ", " + MC.player.getBlockZ();
			}
			renderer.drawString(label, mx, y + h - 17, GuiManager.foregroundColor.getValue(), font);
		}
		super.draw(renderer, partialTicks);
	}
}
