/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.movement;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent.Post;
import net.aoba.event.events.TickEvent.Pre;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.AntiCheat;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

public class Noclip extends Module implements TickListener {
	private final FloatSetting flySpeed = FloatSetting.builder().id("noclip_fly_speed").displayName("Speed")
			.description("Fly speed.").defaultValue(2f).minValue(0.1f).maxValue(15f).step(0.5f).build();

	private final FloatSetting speedMultiplier = FloatSetting.builder().id("noclip_speedmultiplier")
			.displayName("Speed Multiplier").description("Noclip speed multiplier.").defaultValue(1.5f).minValue(0.1f)
			.maxValue(15f).step(0.1f).build();

	public Noclip() {
		super("Noclip");
		setCategory(Category.of("Movement"));
		setDescription("Fly through blocks. Works in singleplayer; multiplayer servers push you back.");

		addSetting(flySpeed);
		addSetting(speedMultiplier);

		setDetectable(
		    AntiCheat.NoCheatPlus,
		    AntiCheat.Vulcan,
		    AntiCheat.AdvancedAntiCheat,
		    AntiCheat.Verus,
		    AntiCheat.Grim,
		    AntiCheat.Matrix,
		    AntiCheat.Negativity,
		    AntiCheat.Karhu
		);
	}

	/**
	 * True for our own player, including its copy on the singleplayer server. Other servers check
	 * collisions themselves, so they push the player back.
	 */
	public boolean appliesTo(net.minecraft.world.entity.Entity entity) {
		if (!state.getValue() || MC.player == null)
			return false;
		return entity == MC.player || entity instanceof net.minecraft.server.level.ServerPlayer
				&& MC.hasSingleplayerServer() && entity.getUUID().equals(MC.player.getUUID());
	}

	public void setSpeed(float speed) {
		flySpeed.setValue(speed);
	}

	public float getSpeed() {
		return flySpeed.getValue();
	}

	@Override
	public void onDisable() {
		if (MC.player != null) {
			MC.player.noPhysics = false;
		}
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {

	}

	@Override
	public void onTick(Pre event) {
		LocalPlayer player = MC.player;
		double speed = flySpeed.getValue() * 0.2;
		if (MC.options.keySprint.isDown()) {
			speed *= speedMultiplier.getValue();
		}
		Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
		Vec3 right = Vec3.directionFromRotation(0, player.getYRot() + 90);
		Vec3 dir = Vec3.ZERO;
		if (MC.options.keyUp.isDown())
			dir = dir.add(forward);
		if (MC.options.keyDown.isDown())
			dir = dir.subtract(forward);
		if (MC.options.keyRight.isDown())
			dir = dir.add(right);
		if (MC.options.keyLeft.isDown())
			dir = dir.subtract(right);
		dir = dir.lengthSqr() > 0 ? dir.normalize().scale(speed) : Vec3.ZERO;
		double y = 0;
		if (MC.options.keyJump.isDown())
			y = speed;
		else if (MC.options.keyShift.isDown())
			y = -speed;
		// Hover: the velocity is replaced every tick, so gravity never builds up.
		player.setDeltaMovement(dir.x, y, dir.z);
		player.fallDistance = 0;
	}

	@Override
	public void onTick(Post event) {

	}
}
