package net.aoba.module.modules.combat;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.player.CombatHand;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * With a spear in your hand: lowers it into a charge when you are moving at a player in front
 * of you, and turns your view to keep them on the point.
 */
public class SpearAssist extends Module implements TickListener {
	private final FloatSetting range = FloatSetting.builder().id("spearassist_range").displayName("Charge Range")
			.description("Start charging when a player ahead is this close.").defaultValue(12f).minValue(5f)
			.maxValue(30f).step(1f).build();
	private final FloatSetting cone = FloatSetting.builder().id("spearassist_cone").displayName("Look Cone")
			.description("How close to your crosshair a player must be, in degrees.").defaultValue(35f).minValue(10f)
			.maxValue(90f).step(5f).build();
	private final FloatSetting turn = FloatSetting.builder().id("spearassist_turn").displayName("Turn Speed")
			.description("Degrees a tick your view turns to follow them. 0 leaves your aim alone.").defaultValue(12f)
			.minValue(0f).maxValue(45f).step(1f).build();
	private boolean holding;

	public SpearAssist() {
		super("SpearAssist");
		setCategory(Category.of("Combat"));
		setDescription("Charges your spear at the player you are running or flying at.");
		addSetting(range);
		addSetting(cone);
		addSetting(turn);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		letGo();
	}

	@Override
	public void onToggle() {
	}

	private void letGo() {
		if (holding)
			MC.options.keyUse.setDown(false);
		holding = false;
	}

	/** The nearest player ahead that you are closing in on. */
	private AbstractClientPlayer pick() {
		Vec3 eye = MC.player.getEyePosition(), look = MC.player.getLookAngle();
		Entity mount = MC.player.getRootVehicle();
		Vec3 moving = mount.position().subtract(mount.xo, mount.yo, mount.zo);
		AbstractClientPlayer best = null;
		double bestSqr = range.getValue() * range.getValue();
		for (AbstractClientPlayer other : MC.level.players()) {
			if (other == MC.player || Friends.is(other) || !other.isAlive() || other.isSpectator()
					|| other.isCreative())
				continue;
			Vec3 to = other.getBoundingBox().getCenter().subtract(eye);
			// A charge needs speed toward them; standing still does no harm with it.
			if (to.lengthSqr() > bestSqr || moving.dot(to.normalize()) < 0.12)
				continue;
			double angle = Math.toDegrees(Math.acos(Mth.clamp(look.dot(to.normalize()), -1.0, 1.0)));
			if (angle <= cone.getValue()) {
				best = other;
				bestSqr = to.lengthSqr();
			}
		}
		return best;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.level == null)
			return;
		if (MC.gui.screen() != null || !MC.player.getMainHandItem().has(DataComponents.KINETIC_WEAPON)
				|| CombatHand.busy() && !MC.player.isUsingItem()) {
			letGo();
			return;
		}
		AbstractClientPlayer target = pick();
		if (target == null) {
			letGo();
			return;
		}
		MC.options.keyUse.setDown(true);
		holding = true;
		float step = turn.getValue();
		if (step > 0) {
			Vec3 to = target.getBoundingBox().getCenter().subtract(MC.player.getEyePosition()).normalize();
			float yaw = PearlMath.yaw(to), pitch = PearlMath.pitch(to);
			MC.player.setYRot(MC.player.getYRot() + Mth.clamp(Mth.wrapDegrees(yaw - MC.player.getYRot()), -step, step));
			MC.player.setXRot(MC.player.getXRot() + Mth.clamp(pitch - MC.player.getXRot(), -step, step));
		}
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
