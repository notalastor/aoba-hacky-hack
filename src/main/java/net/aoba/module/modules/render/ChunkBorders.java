/*
 * Port of ChunkBorders from Numby-hack (cqb13). GPL-3.0.
 */
package net.aoba.module.modules.render;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.gui.colors.Color;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.minecraft.world.phys.Vec3;

public class ChunkBorders extends Module implements Render3DListener {

	public ChunkBorders() {
		super("ChunkBorders");
		setCategory(Category.of("Render"));
		setDescription("Draws the edges of your chunk.");
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	private final Shader color = Shader.solid(new Color(127, 119, 221));

	@Override
	public void onRender(Render3DEvent event) {
		if (MC.player == null)
			return;
		int x = MC.player.getBlockX() >> 4 << 4;
		int z = MC.player.getBlockZ() >> 4 << 4;
		int y = MC.player.getBlockY();
		for (int dx = 0; dx <= 16; dx += 16)
			for (int dz = 0; dz <= 16; dz += 16)
				event.getRenderer().drawLine(new Vec3(x + dx, y - 32, z + dz), new Vec3(x + dx, y + 32, z + dz), color);
		for (int h = y - 16; h <= y + 16; h += 8) {
			event.getRenderer().drawLine(new Vec3(x, h, z), new Vec3(x + 16, h, z), color);
			event.getRenderer().drawLine(new Vec3(x, h, z + 16), new Vec3(x + 16, h, z + 16), color);
			event.getRenderer().drawLine(new Vec3(x, h, z), new Vec3(x, h, z + 16), color);
			event.getRenderer().drawLine(new Vec3(x + 16, h, z), new Vec3(x + 16, h, z + 16), color);
		}
	}
}
