package net.aoba.module.modules.combat;

import net.aoba.module.TickModule;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Throws a pearl where you look, then a wind charge that meets it in the air. */
public class PearlCatch extends TickModule {
	private final FloatSetting delay = number("delay", "Charge Delay", 3f, 1f, 10f, 1f);
	private int ticks, previous;
	private float yaw, pitch;
	private Vec3[] path;

	public PearlCatch() {
		super("PearlCatch", "Combat", "Bind a key: throws a pearl and catches it with a wind charge.");
	}

	@Override
	protected void start() {
		ticks = 0;
		previous = -1;
		path = null;
	}

	@Override
	protected void stop() {
		if (MC.player != null && previous >= 0) {
			swap(previous, false);
			Aiming.look(yaw, pitch);
		}
	}

	@Override
	protected void tick() {
		if (ticks == 0) {
			int pearl = hotbar(s -> s.is(Items.ENDER_PEARL));
			if (pearl < 0 || hotbar(s -> s.is(Items.WIND_CHARGE)) < 0) {
				finish("needs an ender pearl and a wind charge in the hotbar.");
				return;
			}
			previous = MC.player.getInventory().getSelectedSlot();
			yaw = MC.player.getYRot();
			pitch = MC.player.getXRot();
			path = PearlMath.path(MC.player.getEyePosition().subtract(0, 0.1, 0),
					PearlMath.direction(yaw, pitch).scale(PearlMath.SPEED).add(Aiming.ownMotion()));
			swap(pearl, false);
			useHeld();
		} else if (ticks == delay.getValue().intValue()) {
			int charge = hotbar(s -> s.is(Items.WIND_CHARGE));
			Vec3 eye = MC.player.getEyePosition(), own = Aiming.ownMotion();
			// The first tick at which a straight, fast charge can be where the pearl will be.
			for (int flight = 1; flight <= 30 && charge >= 0; flight++) {
				Vec3 need = path[Math.min(path.length - 1, ticks + flight)].subtract(eye)
						.scale(1.0 / flight).subtract(own);
				if (need.length() <= PearlMath.SPEED) {
					Aiming.look(PearlMath.yaw(need), PearlMath.pitch(need));
					swap(charge, false);
					break;
				}
			}
		} else if (ticks == delay.getValue().intValue() + 1) {
			if (MC.player.getMainHandItem().is(Items.WIND_CHARGE))
				useHeld();
		} else if (ticks > delay.getValue().intValue() + 2) {
			finish(null);
			return;
		}
		ticks++;
	}
}
