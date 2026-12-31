package net.aoba.module.modules.combat;

import java.util.List;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** Puts cobwebs on the closest player so they cannot run. */
public class AutoWeb extends PlacingModule {
	public AutoWeb() {
		super("AutoWeb", "Places cobwebs on the closest player.", Items.COBWEB, Blocks.COBWEB.defaultBlockState());
	}

	@Override
	protected List<BlockPos> spots() {
		AbstractClientPlayer target = CombatTargets.nearest(range.getValue());
		return target == null ? List.of() : List.of(target.blockPosition());
	}
}
