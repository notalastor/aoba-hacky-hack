package net.aoba.module.modules.movement;

import net.aoba.module.TickModule;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.path.LandingSpots;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Flies an elytra to coordinates in any dimension without Baritone: holds a height, saves
 * rockets by gliding, climbs over what is in the way, and lands on safe ground.
 */
public class ElytraPilot extends TickModule {
	private final StringSetting x = text("x", "X", "");
	private final StringSetting z = text("z", "Z", "");
	private final FloatSetting height = number("height", "Cruise Height", 200f, 70f, 320f, 10f);
	private Integer goalX, goalZ;
	private BlockPos spot;
	private int rocketWait, takeoff;
	private boolean flown;

	public ElytraPilot() {
		super("ElytraPilot", "Movement", "Flies your elytra to X Z and lands. Needs an elytra and rockets.");
	}

	/** Where to fly next, set by another module. */
	public void flyTo(int toX, int toZ) {
		goalX = toX;
		goalZ = toZ;
		spot = null;
	}

	@Override
	protected void start() {
		spot = null;
		rocketWait = takeoff = 0;
		flown = false;
		if (goalX == null) {
			try {
				goalX = Integer.parseInt(x.getValue().trim());
				goalZ = Integer.parseInt(z.getValue().trim());
			} catch (NumberFormatException e) {
				goalX = goalZ = null;
			}
		}
	}

	@Override
	protected void stop() {
		goalX = goalZ = null;
		if (MC.player != null)
			MC.options.keyJump.setDown(false);
	}

	private void rocket() {
		if (rocketWait > 0)
			return;
		int slot = hotbar(s -> s.is(Items.FIREWORK_ROCKET));
		if (slot < 0) {
			slot = find(s -> s.is(Items.FIREWORK_ROCKET)).found() ? -2 : -1;
			if (slot == -1)
				return;
			// Bring a stack down from the inventory.
			MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId,
					find(s -> s.is(Items.FIREWORK_ROCKET)).slot(), 8,
					net.minecraft.world.inventory.ContainerInput.SWAP, MC.player);
			rocketWait = 5;
			return;
		}
		int before = MC.player.getInventory().getSelectedSlot();
		swap(slot, false);
		useHeld();
		swap(before, false);
		rocketWait = 30;
	}

	@Override
	protected void tick() {
		if (goalX == null) {
			finish("type X and Z in its settings first.");
			return;
		}
		if (rocketWait > 0)
			rocketWait--;
		double dx = goalX + 0.5 - MC.player.getX(), dz = goalZ + 0.5 - MC.player.getZ();
		double far = Math.hypot(dx, dz);

		if (!MC.player.isFallFlying()) {
			if (flown && MC.player.onGround()) {
				finish(far < 64 ? "arrived." : "on the ground, " + (int) far + " blocks short.");
				return;
			}
			if (!MC.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
				finish("put your elytra on first.");
				return;
			}
			if (MC.player.onGround()) {
				if (far < 16) {
					finish("already there.");
					return;
				}
				if (takeoff++ > 100) {
					finish("could not take off.");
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
			double below = height.getValue() - MC.player.getY();
			if (below > 10) {
				pitch = -30;
				if (speed < 1.1)
					rocket();
			} else {
				pitch = below < -10 ? 12 : 2;
				if (speed < 0.7)
					rocket();
			}
		} else {
			// Approach: circle down onto a safe spot.
			if (spot == null || MC.player.tickCount % 40 == 0) {
				BlockPos found = LandingSpots.find(goalX, goalZ, Math.max(MC.player.getBlockY(), 100), 40);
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
					rocket();
			}
		}
		Vec3 eye = MC.player.getEyePosition();
		Vec3 ahead = eye.add(velocity.normalize().scale(Math.max(8, speed * 25)));
		if (far > 80 && MC.level.clip(new ClipContext(eye, ahead, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY,
				MC.player)).getType() != HitResult.Type.MISS) {
			pitch = -55;
			rocket();
		}
		MC.player.setYRot(yaw);
		MC.player.setXRot(MC.player.getXRot() + Math.clamp(pitch - MC.player.getXRot(), -8, 8));
	}
}
