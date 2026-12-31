package net.aoba.module.modules.combat;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** Boxes the closest player in with obsidian: around the legs, around the head, then a roof. */
public class AutoTrap extends PlacingModule {
	public AutoTrap() {
		super("AutoTrap", "Traps the closest player in obsidian.", Items.OBSIDIAN,
				Blocks.OBSIDIAN.defaultBlockState());
	}

	@Override
	protected List<BlockPos> spots() {
		AbstractClientPlayer target = CombatTargets.nearest(range.getValue());
		if (target == null)
			return List.of();
		BlockPos feet = target.blockPosition(), head = feet.above(), top = head.above();
		List<BlockPos> spots = new ArrayList<>();
		for (Direction side : Direction.Plane.HORIZONTAL)
			spots.add(feet.relative(side));
		for (Direction side : Direction.Plane.HORIZONTAL)
			spots.add(head.relative(side));
		// The roof needs a neighbour to be placed against: one block on top of the wall.
		if (MC.level.getBlockState(top).canBeReplaced()) {
			for (Direction side : Direction.Plane.HORIZONTAL)
				if (!MC.level.getBlockState(head.relative(side)).canBeReplaced()
						&& CombatTargets.open(top.relative(side), Blocks.OBSIDIAN.defaultBlockState())) {
					if (Direction.Plane.HORIZONTAL.stream()
							.allMatch(d -> MC.level.getBlockState(top.relative(d)).canBeReplaced()))
						spots.add(top.relative(side));
					break;
				}
			spots.add(top);
		}
		return spots;
	}
}
