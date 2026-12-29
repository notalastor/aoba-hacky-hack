/*
 * Port of BonemealAura from Numby-hack (cqb13). GPL-3.0.
 */
package net.aoba.module.modules.world;

import net.aoba.utils.player.Priority;
import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.managers.InteractionManager;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

public class BonemealAura extends Module implements TickListener {
	private final FloatSetting range = FloatSetting.builder().id("bonemealaura_range").displayName("Range")
			.description("Range").defaultValue(3f).minValue(1f).maxValue(4f).step(1f).build();

	public BonemealAura() {
		super("BonemealAura");
		setCategory(Category.of("World"));
		setDescription("Uses held bone meal on nearby crops.");
		addSetting(range);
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

	private int wait = 0;

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (MC.player == null || MC.level == null)
			return;
		if (--wait > 0 || Priority.blocked(Priority.WORK) || Priority.containerOpen() || !MC.player.getMainHandItem().is(Items.BONE_MEAL))
			return;
		int r = range.getValue().intValue();
		for (BlockPos pos : BlockPos.betweenClosed(MC.player.blockPosition().offset(-r, -1, -r),
				MC.player.blockPosition().offset(r, 1, r))) {
			BlockState block = MC.level.getBlockState(pos);
			if (block.getBlock() instanceof CropBlock crop && !crop.isMaxAge(block)) {
				InteractionManager.useItemOnBlock(pos.immutable(), InteractionHand.MAIN_HAND);
				wait = 4;
				return;
			}
		}
	}
}
