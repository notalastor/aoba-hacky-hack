package net.aoba.module.modules.movement;

import net.aoba.utils.path.LandingSpots;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Flies an elytra to coordinates without Baritone: holds a height, saves rockets by gliding, climbs over what is in
 * the way, and lands on safe ground. Driven by AutoPilot.
 */
final class CruiseFlight {
	private static final Minecraft MC = Minecraft.getInstance();

	private final AutoPilot pilot;
	private int goalX, goalZ;
	private BlockPos spot;
	private int takeoff;
	private boolean flown;

	CruiseFlight(AutoPilot pilot) {
		this.pilot = pilot;
	}

	void begin(int x, int z) {
		goalX = x;
		goalZ = z;
		spot = null;
		takeoff = 0;
		flown = false;
	}

	/** Where to fly next, without starting over. */
	void goal(int x, int z) {
		goalX = x;
		goalZ = z;
		spot = null;
	}

	void end() {
		if (MC.player != null)
			MC.options.keyJump.setDown(false);
	}

	void tick() {
		double dx = goalX + 0.5 - MC.player.getX(), dz = goalZ + 0.5 - MC.player.getZ();
		double far = Math.hypot(dx, dz);

		if (flown && MC.player.isInWater()) {
			// No safe ground was in reach: get back to the surface before handing over.
			MC.options.keyJump.setDown(true);
			if (!MC.player.isUnderWater())
				pilot.done("no safe ground, came down in water.");
			return;
		}

		if (!MC.player.isFallFlying()) {
			if (flown && MC.player.onGround()) {
				pilot.done(far < 64 ? "arrived." : "on the ground, " + (int) far + " blocks short.");
				return;
			}
			if (!MC.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
				pilot.done("put your elytra on first.");
				return;
			}
			if (MC.player.onGround()) {
				if (far < 16) {
					pilot.done("already there.");
					return;
				}
				if (takeoff++ > 100) {
					pilot.done("could not take off.");
					return;
				}
				if (takeoff % 10 == 1)
					MC.player.jumpFromGround();
			} else if (MC.player.getDeltaMovement().y < -0.1 && MC.player.tickCount % 3 == 0) {
				MC.player.connection.send(new ServerboundPlayerCommandPacket(MC.player,
						ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
				MC.player.startFallFlying();
			}
			return;
		}
		flown = true;
		takeoff = 0;
		Vec3 velocity = MC.player.getDeltaMovement();
		double speed = velocity.length();
		float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float pitch;

		if (far > 80) {
			double below = pilot.cruiseHeight() - MC.player.getY();
			if (below > 10) {
				pitch = -30;
				if (speed < 1.1)
					pilot.rocket();
			} else {
				pitch = below < -10 ? 12 : 2;
				if (speed < 0.7)
					pilot.rocket();
			}
		} else {
			// Approach: circle down onto a safe spot.
			if (spot == null || MC.player.tickCount % 40 == 0) {
				int top = Math.max(MC.player.getBlockY(), 100);
				BlockPos found = LandingSpots.find(goalX, goalZ, top, 40);
				if (found == null && spot == null)
					found = LandingSpots.find(goalX, goalZ, top, 96);
				if (found != null)
					spot = found;
			}
			double sx = (spot == null ? goalX : spot.getX()) + 0.5 - MC.player.getX();
			double sz = (spot == null ? goalZ : spot.getZ()) + 0.5 - MC.player.getZ();
			double off = Math.hypot(sx, sz);
			double drop = MC.player.getY() - (spot == null ? MC.level.getMinY() : spot.getY());
			yaw = (float) Math.toDegrees(Math.atan2(-sx, sz));
			if (spot != null && drop < 5) {
				pitch = -12; // Flare.
			} else if (off < 16) {
				yaw += 70; // Spiral above it.
				pitch = 25;
			} else {
				pitch = (float) Math.clamp(Math.toDegrees(Math.atan2(drop, off)), -5, 30);
				if (speed < 0.5 && drop < off / 4)
					pilot.rocket();
			}
		}
		Vec3 eye = MC.player.getEyePosition();
		Vec3 ahead = eye.add(velocity.normalize().scale(Math.max(8, speed * 25)));
		if (far > 80 && MC.level.clip(new ClipContext(eye, ahead, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY,
				MC.player)).getType() != HitResult.Type.MISS) {
			pitch = -55;
			pilot.rocket();
		}
		MC.player.setYRot(yaw);
		MC.player.setXRot(MC.player.getXRot() + Math.clamp(pitch - MC.player.getXRot(), -8, 8));
	}
}
