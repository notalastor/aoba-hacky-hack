package net.aoba.gui.screens;

import net.aoba.Aoba;
import net.aoba.gui.GuiManager;
import net.aoba.map.MapData;
import net.aoba.map.MapRenderer;
import net.aoba.module.modules.render.WorldMap;
import net.aoba.rendering.Renderer2D;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Drag to pan, scroll to zoom, right-click to add or remove a waypoint. */
public class WorldMapScreen extends Screen {
	private final WorldMap module;
	private double centerX, centerZ;
	private float scale = 1f, targetScale = 1.5f;
	private float open = 0f;
	private long lastFrame = System.nanoTime();

	public WorldMapScreen(WorldMap module) {
		super(Component.nullToEmpty("World Map"));
		this.module = module;
		centerX = net.aoba.AobaClient.MC.player.getX();
		centerZ = net.aoba.AobaClient.MC.player.getZ();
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

		// Frame-rate independent easing.
		long now = System.nanoTime();
		float dt = (now - lastFrame) / 1_000_000_000f;
		lastFrame = now;
		float ease = 1f - (float) Math.exp(-14f * dt);
		scale += (targetScale - scale) * ease;
		open += (1f - open) * ease;

		Renderer2D renderer = Aoba.getInstance().render2D;
		renderer.beginFrame(graphics, minecraft.getDeltaTracker());

		float x = 20, y = 20 + (1f - open) * 30, w = width - 40, h = height - 40;
		renderer.drawOutlinedRoundedBox(x, y, w, h, GuiManager.roundingRadius.getValue(),
				GuiManager.windowBorderColor.getValue(), GuiManager.windowBackgroundColor.getValue());
		float mx = x + 6, my = y + 22, mw = w - 12, mh = h - 28;
		MapRenderer.draw(renderer, data, mx, my, mw, mh, centerX, centerZ, scale, module.trails.getValue());

		float px = (float) (mx + mw / 2 + (minecraft.player.getX() - centerX) * scale);
		float py = (float) (my + mh / 2 + (minecraft.player.getZ() - centerZ) * scale);
		if (px >= mx && px <= mx + mw && py >= my && py <= my + mh)
			renderer.drawEllipse(px, py, 4, GuiManager.foregroundColor.getValue());

		int bx = (int) Math.floor(centerX + (mouseX - mx - mw / 2) / scale);
		int bz = (int) Math.floor(centerZ + (mouseY - my - mh / 2) / scale);
		String info = bx + ", " + bz;
		for (MapData.Waypoint point : data.waypoints)
			if (Math.hypot(point.x() - bx, point.z() - bz) * scale < 6)
				info = point.name() + "  " + point.x() + ", " + point.z();
		Font font = GuiManager.fontSetting.getValue().getRenderer();
		renderer.drawString(info, x + 8, y + 7, GuiManager.foregroundColor.getValue(), font);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (event.button() != 0)
			return false;
		centerX -= dx / scale;
		centerZ -= dy / scale;
		return true;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		targetScale = (float) Math.max(0.25, Math.min(6, targetScale * Math.pow(1.2, scrollY)));
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		MapData data = module.getData();
		if (event.button() != 1 || data == null)
			return super.mouseClicked(event, doubleClick);
		int bx = (int) Math.floor(centerX + (event.x() - width / 2.0) / scale);
		int bz = (int) Math.floor(centerZ + (event.y() - (height / 2.0 + 8)) / scale);
		if (data.waypoints.removeIf(p -> Math.hypot(p.x() - bx, p.z() - bz) * scale < 6))
			data.save();
		else
			module.addWaypoint(bx, bz);
		return true;
	}
}
