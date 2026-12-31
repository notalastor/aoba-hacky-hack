package net.aoba.module.modules.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.aoba.settings.types.FloatSetting;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Fills the blast-proof holes near an enemy before they can hide in one. */
public class HoleFill extends PlacingModule {
	private final FloatSetting near = FloatSetting.builder().id("holefill_near").displayName("Enemy Distance")
			.description("Only holes this close to the enemy are filled.").defaultValue(3f).minValue(1f).maxValue(6f)
			.step(0.5f).build();

	public HoleFill() {
		super("HoleFill", "Fills obsidian and bedrock holes near the closest player.", Items.OBSIDIAN,
				Blocks.OBSIDIAN.defaultBlockState());
		range.setValue(8f);
		addSetting(near);
	}

	@Override
	protected List<BlockPos> spots() {
		AbstractClientPlayer target = CombatTargets.nearest(range.getValue());
		if (target == null)
			return List.of();
		int reach = (int) Math.ceil(near.getValue());
		BlockPos centre = target.blockPosition(), own = MC.player.blockPosition();
		List<BlockPos> holes = new ArrayList<>();
		for (BlockPos at : BlockPos.betweenClosed(centre.offset(-reach, -2, -reach), centre.offset(reach, 0, reach))) {
			if (at.equals(own) || at.distToCenterSqr(target.position()) > near.getValue() * near.getValue())
				continue;
			if (hole(at))
				holes.add(at.immutable());
		}
		holes.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(target.position())));
		return holes;
	}

	private boolean hole(BlockPos at) {
		if (!MC.level.getBlockState(at).canBeReplaced() || !MC.level.getBlockState(at.above()).canBeReplaced()
				|| !blastProof(at.below()))
			return false;
		for (Direction side : Direction.Plane.HORIZONTAL)
			if (!blastProof(at.relative(side)))
				return false;
		return true;
	}

	private boolean blastProof(BlockPos pos) {
		BlockState state = MC.level.getBlockState(pos);
		return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
	}
}
