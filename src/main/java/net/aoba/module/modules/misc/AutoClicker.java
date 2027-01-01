package net.aoba.module.modules.misc;

import net.aoba.mixin.interfaces.IMinecraft;
import net.aoba.module.TickModule;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/** Clicks for you while you hold the button. */
public class AutoClicker extends TickModule {
	private final BooleanSetting left = flag("left", "Left Click", true);
	private final BooleanSetting right = flag("right", "Right Click", false);
	private final FloatSetting cps = number("cps", "Clicks Per Second", 8f, 1f, 20f, 1f);
	private double leftDue, rightDue;

	public AutoClicker() {
		super("AutoClicker", "Misc", "Repeats clicks while you hold the mouse button.");
	}

	@Override
	protected void tick() {
		if (MC.gui.screen() != null)
			return;
		double step = cps.getValue() / 20.0;
		if (left.getValue() && MC.options.keyAttack.isDown()) {
			// Holding on a block is mining already.
			if (MC.hitResult == null || MC.hitResult.getType() != HitResult.Type.BLOCK) {
				leftDue += step;
				if (leftDue >= 1) {
					leftDue -= 1;
					if (MC.hitResult instanceof EntityHitResult hit)
						InteractionUtils.attack(hit.getEntity());
					else
						MC.player.swing(InteractionHand.MAIN_HAND, MC.player.getMainHandItem().getAttackAnimation(),
								false);
				}
			}
		} else
			leftDue = 0;
		if (right.getValue() && MC.options.keyUse.isDown() && !MC.player.isUsingItem()) {
			rightDue += step;
			if (rightDue >= 1) {
				rightDue -= 1;
				((IMinecraft) MC).useItem();
			}
		} else
			rightDue = 0;
	}
}
