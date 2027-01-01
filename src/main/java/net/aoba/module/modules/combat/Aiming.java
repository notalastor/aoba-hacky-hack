package net.aoba.module.modules.combat;

import static net.aoba.AobaClient.MC;

import net.minecraft.world.phys.Vec3;

/** Turns the real view. */
final class Aiming {
	private Aiming() {
	}

	static void look(float yaw, float pitch) {
		MC.player.setYRot(yaw);
		MC.player.setXRot(pitch);
	}

	static void at(Vec3 point) {
		Vec3 to = point.subtract(MC.player.getEyePosition());
		look(PearlMath.yaw(to), PearlMath.pitch(to));
	}

	static Vec3 ownMotion() {
		Vec3 motion = MC.player.getDeltaMovement();
		return MC.player.onGround() ? new Vec3(motion.x, 0, motion.z) : motion;
	}
}
