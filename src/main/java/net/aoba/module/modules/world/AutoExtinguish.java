/*
 * Port of AutoExtinguish from Meteor Rejects (AntiCope). GPL-3.0.
 */
package net.aoba.module.modules.world;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public class AutoExtinguish extends Module implements TickListener {
	private final FloatSetting radius = FloatSetting.builder().id("autoextinguish_radius").displayName("Radius")
			.description("Radius").defaultValue(3f).minValue(1f).maxValue(4f).step(1f).build();

	public AutoExtinguish() {
		super("AutoExtinguish");
		setCategory(Category.of("World"));
		setDescription("Punches out fire around you.");
		addSetting(radius);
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

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (MC.player == null || MC.level == null)
			return;
		int r = radius.getValue().intValue();
		for (BlockPos pos : BlockPos.betweenClosed(MC.player.blockPosition().offset(-r, -1, -r),
				MC.player.blockPosition().offset(r, 2, r))) {
			BlockState state = MC.level.getBlockState(pos);
			if (state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)) {
				MC.gameMode.startDestroyBlock(pos.immutable(), Direction.UP);
				return; // one per tick
			}
		}
	}
}
