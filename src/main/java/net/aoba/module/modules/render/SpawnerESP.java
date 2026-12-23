/*
 * Port of SpawnerEsp from Numby-hack (cqb13). GPL-3.0.
 */
package net.aoba.module.modules.render;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.gui.colors.Color;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.utils.ModuleUtils;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.phys.AABB;

public class SpawnerESP extends Module implements Render3DListener {

	public SpawnerESP() {
		super("SpawnerESP");
		setCategory(Category.of("Render"));
		setDescription("Highlights mob spawners.");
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
		ModuleUtils.getTileEntities().forEach(blockEntity -> {
			if (blockEntity instanceof SpawnerBlockEntity)
				event.getRenderer().drawBox(new AABB(blockEntity.getBlockPos()), color, 2f);
		});
	}
}
