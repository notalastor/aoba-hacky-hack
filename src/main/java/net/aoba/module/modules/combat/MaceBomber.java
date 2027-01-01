package net.aoba.module.modules.combat;

import net.aoba.module.TickModule;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Launches off a wind charge, steers over the closest player and comes down with the mace. */
public class MaceBomber extends TickModule {
	private final FloatSetting range = number("range", "Target Range", 10f, 3f, 20f, 1f);
	private int ticks, previous;
	private AbstractClientPlayer target;

	public MaceBomber() {
		super("MaceBomber", "Combat", "Bind a key: wind charge jump, then mace the closest player on the way down.");
	}

	@Override
	protected void start() {
		ticks = 0;
		previous = -1;
		target = null;
	}

	@Override
	protected void stop() {
		if (MC.player != null && previous >= 0) {
			MC.options.keyUp.setDown(false);
			swap(previous, false);
		}
	}

	@Override
	protected void tick() {
		int charge = hotbar(s -> s.is(Items.WIND_CHARGE));
		int mace = hotbar(s -> s.is(Items.MACE));
		if (ticks == 0) {
			target = CombatTargets.nearest(range.getValue());
			if (target == null || charge < 0 || mace < 0 || !MC.player.onGround()) {
				finish(target == null ? "no player in range." : "needs the ground, a wind charge and a mace.");
				return;
			}
			previous = MC.player.getInventory().getSelectedSlot();
			swap(charge, false);
			MC.player.setXRot(90);
			MC.player.jumpFromGround();
		} else if (ticks == 1) {
			MC.player.setXRot(90);
			useHeld();
		} else {
			if (!target.isAlive() || ticks > 100 || ticks > 10 && MC.player.onGround()) {
				finish(null);
				return;
			}
			if (ticks > 5) {
				swap(mace, false);
				Vec3 flat = target.position().subtract(MC.player.position()).multiply(1, 0, 1);
				Aiming.at(target.getBoundingBox().getCenter());
				MC.options.keyUp.setDown(flat.length() > 0.8);
				boolean falling = MC.player.getDeltaMovement().y < -0.2;
				if (falling && MC.player.getEyePosition().distanceTo(target.getBoundingBox()
						.getCenter()) <= MC.player.entityInteractionRange() + 0.3) {
					InteractionUtils.attack(target);
					finish(null);
					return;
				}
			}
		}
		ticks++;
	}
}
