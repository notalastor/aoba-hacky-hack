package net.aoba.module.modules.render;

import java.util.ArrayList;
import java.util.List;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.StartAttackEvent;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.StartAttackListener;
import net.aoba.gui.theme.Theme;
import net.aoba.module.TickModule;
import net.aoba.settings.types.BooleanSetting;
import net.minecraft.world.phys.Vec3;

/** Rings in your client colors: one spreading from your feet when you jump, sparks where you hit. */
public class HitEffects extends TickModule implements Render3DListener, StartAttackListener {
	private static final int LIFE = 600;

	private record Burst(Vec3 at, long born, boolean jump) {
	}

	private final BooleanSetting jumps = flag("jumps", "Jump Circles", true);
	private final BooleanSetting hits = flag("hits", "Hit Sparks", true);
	private final List<Burst> bursts = new ArrayList<>();
	private boolean grounded;

	public HitEffects() {
		super("HitEffects", "Render", "Jump circles and hit sparks in your client colors.");
	}

	@Override
	protected void start() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(StartAttackListener.class, this);
	}

	@Override
	protected void stop() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(StartAttackListener.class, this);
		bursts.clear();
	}

	@Override
	protected void tick() {
		boolean ground = MC.player.onGround();
		if (jumps.getValue() && grounded && !ground && MC.player.getDeltaMovement().y > 0)
			bursts.add(new Burst(new Vec3(MC.player.getX(), Math.floor(MC.player.getY() * 16) / 16 + 0.03,
					MC.player.getZ()), System.currentTimeMillis(), true));
		grounded = ground;
		bursts.removeIf(b -> System.currentTimeMillis() - b.born() > LIFE);
	}

	@Override
	public void onStartAttack(StartAttackEvent event) {
		if (hits.getValue() && MC.hitResult != null)
			bursts.add(new Burst(MC.hitResult.getLocation(), System.currentTimeMillis(), false));
	}

	@Override
	public void onRender(Render3DEvent event) {
		long now = System.currentTimeMillis();
		for (Burst burst : bursts) {
			float age = (now - burst.born()) / (float) LIFE;
			if (age >= 1)
				continue;
			int parts = burst.jump() ? 32 : 10;
			double radius = burst.jump() ? 0.3 + age * 1.4 : 0.15 + age * 0.7;
			Vec3 last = null;
			for (int i = 0; i <= parts; i++) {
				double angle = i * Math.PI * 2 / parts;
				int color = Theme.hud(i / (float) parts);
				color = color & 0xFFFFFF | (int) (255 * (1 - age)) << 24;
				Vec3 point = burst.at().add(Math.cos(angle) * radius, burst.jump() ? 0 : Math.sin(angle * 3) * radius,
						Math.sin(angle) * radius);
				if (burst.jump() && last != null)
					event.getRenderer().drawLine(last, point, Theme.solid(color), 3f);
				else if (!burst.jump())
					event.getRenderer().drawLine(burst.at().lerp(point, 0.55), point, Theme.solid(color), 2.5f);
				last = point;
			}
		}
	}
}
