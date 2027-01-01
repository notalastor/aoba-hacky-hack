package net.aoba.module.modules.movement;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.gui.theme.Theme;
import net.aoba.module.TickModule;
import net.aoba.utils.path.LandingSpots;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** While you glide, marks safe ground ahead of you. */
public class LandingSpot extends TickModule implements Render3DListener {
	private final net.aoba.rendering.MarkerStyle style = new net.aoba.rendering.MarkerStyle(this);
	private BlockPos spot;

	public LandingSpot() {
		super("LandingSpot", "Movement", "Marks a safe place to land while you glide.");
	}

	@Override
	protected void start() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		spot = null;
	}

	@Override
	protected void stop() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
	}

	@Override
	protected void tick() {
		if (!MC.player.isFallFlying()) {
			spot = null;
			return;
		}
		if (MC.player.tickCount % 10 != 0)
			return;
		Vec3 ahead = MC.player.position().add(MC.player.getDeltaMovement().multiply(30, 0, 30));
		spot = LandingSpots.find((int) ahead.x, (int) ahead.z, MC.player.getBlockY(), 24);
	}

	@Override
	public void onRender(Render3DEvent event) {
		if (spot != null) {
			style.draw(event.getRenderer(), new AABB(spot).inflate(1, 0, 1).setMaxY(spot.getY() + 0.1));
			Vec3 top = Vec3.atBottomCenterOf(spot);
			event.getRenderer().drawLine(top, top.add(0, 20, 0), Theme.solid(Theme.hud(0.5f)), 2f);
		}
	}
}
