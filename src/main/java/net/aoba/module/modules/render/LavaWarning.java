/*
 * Port of LavaWarning from Numby-hack (cqb13). GPL-3.0.
 */
package net.aoba.module.modules.render;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.Fluids;

public class LavaWarning extends Module implements TickListener {
	private final FloatSetting distance = FloatSetting.builder().id("lavawarning_distance").displayName("Distance")
			.description("Distance").defaultValue(5f).minValue(3f).maxValue(10f).step(1f).build();

	public LavaWarning() {
		super("LavaWarning");
		setCategory(Category.of("Render"));
		setDescription("Warns when there is lava below you.");
		addSetting(distance);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	private boolean warned = false;

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (MC.player == null || MC.level == null)
			return;
		BlockPos feet = MC.player.blockPosition();
		for (int i = 1; i <= distance.getValue().intValue(); i++) {
			if (MC.level.getFluidState(feet.below(i)).getType().isSame(Fluids.LAVA)) {
				if (!warned)
					sendChatMessage("Lava " + i + " blocks below you");
				warned = true;
				return;
			}
		}
		warned = false;
	}
}
