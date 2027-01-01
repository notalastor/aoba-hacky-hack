package net.aoba.module.modules.combat;

import net.aoba.module.TickModule;
import net.minecraft.world.item.Items;

/** One key press: jump and burst a wind charge under your feet, for the highest launch. */
public class WindJump extends TickModule {
	private int step, previous;
	private float pitch;

	public WindJump() {
		super("WindJump", "Combat", "Bind a key: jumps on a wind charge, then switches back.");
	}

	@Override
	protected void start() {
		step = 0;
		previous = -1;
	}

	@Override
	protected void stop() {
		if (MC.player != null && previous >= 0) {
			swap(previous, false);
			MC.player.setXRot(pitch);
		}
	}

	@Override
	protected void tick() {
		int charge = hotbar(s -> s.is(Items.WIND_CHARGE));
		if (step == 0) {
			if (charge < 0) {
				finish("no wind charge in the hotbar.");
				return;
			}
			previous = MC.player.getInventory().getSelectedSlot();
			pitch = MC.player.getXRot();
			swap(charge, false);
			MC.player.setXRot(90);
			if (MC.player.onGround())
				MC.player.jumpFromGround();
			step = 1;
		} else if (step == 1) {
			MC.player.setXRot(90);
			useHeld();
			step = 2;
		} else {
			finish(null);
		}
	}
}
