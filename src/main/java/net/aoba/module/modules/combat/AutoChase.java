package net.aoba.module.modules.combat;

import java.util.HashSet;
import java.util.Set;

import net.aoba.module.TickModule;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.player.CombatHand;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Pearls after a player who pearls away from you. */
public class AutoChase extends TickModule {
	private final FloatSetting range = number("range", "Watch Range", 24f, 8f, 64f, 4f);
	private final FloatSetting minimum = number("min", "Min Escape Distance", 10f, 4f, 40f, 2f);
	private final Set<Integer> seen = new HashSet<>();
	private float[] angles;

	public AutoChase() {
		super("AutoChase", "Combat", "When an enemy pearls away, pearls to where they will land.");
	}

	@Override
	protected void start() {
		seen.clear();
		angles = null;
	}

	@Override
	protected void tick() {
		CombatHand.tick();
		if (angles != null) {
			int pearl = hotbar(s -> s.is(Items.ENDER_PEARL));
			if (pearl >= 0 && !MC.player.getCooldowns().isOnCooldown(MC.player.getInventory().getItem(pearl))) {
				Aiming.look(angles[0], angles[1]);
				CombatHand.claim(this);
				CombatHand.borrow(pearl);
				useHeld();
				CombatHand.release(this);
			}
			angles = null;
			return;
		}
		for (Entity entity : MC.level.entitiesForRendering()) {
			if (entity.getType() != EntityTypes.ENDER_PEARL || !seen.add(entity.getId()) || entity.tickCount > 5)
				continue;
			// Whose it is: the closest player to where it appeared.
			AbstractClientPlayer thrower = null;
			for (AbstractClientPlayer player : MC.level.players())
				if (thrower == null || player.distanceToSqr(entity) < thrower.distanceToSqr(entity))
					thrower = player;
			if (thrower == null || thrower == MC.player || Friends.is(thrower)
					|| thrower.distanceTo(MC.player) > range.getValue() || CombatHand.busy()
					|| !CombatHand.free(this))
				continue;
			Vec3 landing = PearlMath.landing(entity.position(), entity.getDeltaMovement());
			if (landing == null || landing.distanceTo(MC.player.position()) < minimum.getValue())
				continue;
			angles = PearlMath.aimAt(MC.player.getEyePosition(), Aiming.ownMotion(), landing, Vec3.ZERO);
			if (angles != null)
				sendChatMessage("AutoChase: following " + thrower.getName().getString() + ".");
		}
	}
}
