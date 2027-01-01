package net.aoba.module.modules.combat;

import net.aoba.AobaClient;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Shared by the trapping modules. */
final class CombatTargets {
	private CombatTargets() {
	}

	/** The closest other player who can be fought, or null. */
	static AbstractClientPlayer nearest(double range) {
		AbstractClientPlayer best = null;
		double bestSqr = range * range;
		for (AbstractClientPlayer other : AobaClient.MC.level.players()) {
			if (other == AobaClient.MC.player || Friends.is(other) || !other.isAlive() || other.isSpectator() || other.isCreative())
				continue;
			double sqr = other.distanceToSqr(AobaClient.MC.player);
			if (sqr <= bestSqr) {
				best = other;
				bestSqr = sqr;
			}
		}
		return best;
	}

	/** Whether a block could go here: the spot is replaceable and nobody is standing in it. */
	static boolean open(BlockPos pos, BlockState block) {
		return AobaClient.MC.level.getBlockState(pos).canBeReplaced()
				&& AobaClient.MC.level.isUnobstructed(block, pos, CollisionContext.empty());
	}
}
