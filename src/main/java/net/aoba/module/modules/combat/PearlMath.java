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
	private static Vec3[] path(Vec3 from, Vec3 velocity) {
		Vec3[] path = new Vec3[FLIGHT + 1];
		path[0] = from;
		for (int tick = 1; tick <= FLIGHT; tick++) {
			velocity = velocity.subtract(0, GRAVITY, 0).scale(DRAG);
			path[tick] = path[tick - 1].add(velocity);
		}
		return path;
	}

	private static boolean blocked(Vec3 from, Vec3 to) {
		return MC.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, MC.player))
				.getType() != HitResult.Type.MISS;
	}

	/**
	 * The {yaw, pitch} that lands a pearl beside a point moving at {@code step} a tick,
	 * or null when it cannot be reached. The flattest throw that gets there wins.
	 */
	static float[] aimAt(Vec3 eye, Vec3 own, Vec3 target, Vec3 step) {
		for (float pitch = 0, turn = 0; turn < 180; turn++) {
			// Level throws first, then further up and further down in turn.
			pitch = (turn % 2 == 0 ? 1 : -1) * (float) Math.ceil(turn / 2) * 0.75f;
			Vec3 ahead = target;
			float yaw = 0;
			for (int round = 0; round < 3; round++) {
				yaw = yaw(ahead.subtract(eye));
				Vec3[] path = path(eye, direction(yaw, pitch).scale(SPEED).add(own));
				for (int tick = 1; tick <= FLIGHT; tick++) {
					ahead = target.add(step.x * tick, 0, step.z * tick);
					if (path[tick].distanceToSqr(ahead) < 2.5)
						return new float[] { yaw(ahead.subtract(eye)), pitch };
					if (blocked(path[tick - 1], path[tick]))
						break;
				}
			}
		}
		return null;
	}

	/**
	 * The {yaw, pitch} for a wind charge, thrown a tick after the pearl, to run into it.
	 * Wind charges fly straight and keep their speed, so they catch a slowing pearl up.
	 */
	static float[] catchAim(Vec3 pearlFrom, Vec3 pearlVelocity, Vec3 eye, Vec3 own) {
		Vec3[] path = path(pearlFrom, pearlVelocity);
		for (int tick = 1; tick < FLIGHT; tick++) {
			if (blocked(path[tick - 1], path[tick]))
				break;
			// The charge has been flying one tick less than the pearl.
			Vec3 needed = path[tick + 1].subtract(eye).scale(1.0 / tick).subtract(own);
			if (needed.length() <= SPEED) {
				Vec3 to = needed.normalize();
				return new float[] { yaw(to), pitch(to) };
			}
		}
		return null;
	}
}
