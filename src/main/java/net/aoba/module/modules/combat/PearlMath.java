package net.aoba.module.modules.combat;

import static net.aoba.AobaClient.MC;

import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Where ender pearls fly, and where to throw things at them or with them. */
final class PearlMath {
	static final double SPEED = 1.5;
	private static final double GRAVITY = 0.03, DRAG = 0.99;
	private static final int FLIGHT = 80;

	private PearlMath() {
	}

	static Vec3 direction(float yaw, float pitch) {
		double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
		return new Vec3(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
	}

	static float yaw(Vec3 to) {
		return (float) Math.toDegrees(Math.atan2(-to.x, to.z));
	}

	static float pitch(Vec3 to) {
		return (float) Math.toDegrees(-Math.asin(to.normalize().y));
	}

	/** Positions of a pearl on each tick after it was thrown. */
	static Vec3[] path(Vec3 from, Vec3 velocity) {
		Vec3[] path = new Vec3[FLIGHT + 1];
		path[0] = from;
		for (int tick = 1; tick <= FLIGHT; tick++) {
			velocity = velocity.subtract(0, GRAVITY, 0).scale(DRAG);
			path[tick] = path[tick - 1].add(velocity);
		}
		return path;
	}

	/** Where a pearl flying like this comes down, or null if it flies on out of sight. */
	static Vec3 landing(Vec3 from, Vec3 velocity) {
		Vec3[] path = path(from, velocity);
		for (int hit = 1; hit <= FLIGHT; hit++)
			if (blocked(path[hit - 1], path[hit]))
				return path[hit - 1];
		return null;
	}

	private static boolean blocked(Vec3 from, Vec3 to) {
		return MC.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, MC.player))
				.getType() != HitResult.Type.MISS;
	}

	/**
	 * The {yaw, pitch} that brings a pearl down nearest a point moving at {@code step} a tick,
	 * or null when it cannot get close. A pearl takes you to where it was on the tick before it
	 * hit something, so that is the spot that is compared.
	 */
	static float[] aimAt(Vec3 eye, Vec3 own, Vec3 target, Vec3 step) {
		float[] best = null;
		double bestScore = Double.MAX_VALUE;
		for (float pitch = -45; pitch <= 60; pitch += 0.5f) {
			Vec3 ahead = target;
			// Three rounds: throw, see how long it flew, lead the target by that much.
			for (int round = 0; round < 3; round++) {
				float yaw = yaw(ahead.subtract(eye));
				Vec3[] path = path(eye.subtract(0, 0.1, 0), direction(yaw, pitch).scale(SPEED).add(own));
				int hit = 1;
				while (hit <= FLIGHT && !blocked(path[hit - 1], path[hit]))
					hit++;
				if (hit > FLIGHT)
					break;
				ahead = target.add(step.x * hit, 0, step.z * hit);
				double miss = path[hit - 1].distanceTo(ahead);
				// Among throws that land close, the quickest one.
				double score = Math.max(miss, 1.5) * 1000 + hit;
				if (round == 2 && miss < 4 && score < bestScore) {
					bestScore = score;
					best = new float[] { yaw, pitch };
				}
			}
		}
		return best;
	}
}
