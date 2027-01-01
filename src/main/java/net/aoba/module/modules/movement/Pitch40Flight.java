/*
 * Port of pitch40 ElytraFly mode as popularised by Meteor Client. GPL-3.0.
 */
package net.aoba.module.modules.movement;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Takes off, climbs with rockets, then flies the pitch 40 pattern. Driven by AutoPilot. */
final class Pitch40Flight {
	private static final Minecraft MC = Minecraft.getInstance();

	private enum Phase {
		TAKEOFF, CLIMB, CYCLE
	}

	private final AutoPilot pilot;
	private Phase phase = Phase.TAKEOFF;
	private boolean diving = true;
	private int ticks;

	Pitch40Flight(AutoPilot pilot) {
		this.pilot = pilot;
	}

	void begin() {
		phase = Phase.TAKEOFF;
		diving = true;
		ticks = 0;
	}

	void tick() {
		ItemStack chest = MC.player.getItemBySlot(EquipmentSlot.CHEST);
		if (!chest.is(Items.ELYTRA)) {
			pilot.done("wear an elytra first.");
			return;
		}
		if (chest.getMaxDamage() - chest.getDamageValue() <= 15) {
			pilot.done("elytra almost broken. Land now.");
			return;
		}
		double low = pilot.pitchLow();
		double high = Math.max(pilot.pitchHigh(), low + 20);
		double y = MC.player.getY();
		ticks++;

		if (!MC.player.isFallFlying()) {
			if (MC.player.onGround()) {
				// A cycle that ends on the ground is a landing, not a new takeoff.
				if (phase == Phase.CYCLE) {
					pilot.done("landed.");
					return;
				}
				phase = Phase.TAKEOFF;
				MC.player.jumpFromGround();
			} else if (MC.player.getDeltaMovement().y < 0 && ticks % 4 == 0) {
				MC.player.connection.send(new ServerboundPlayerCommandPacket(MC.player,
						ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
			}
			return;
		}

		if (phase == Phase.TAKEOFF || (phase == Phase.CYCLE && y < low - 15))
			phase = Phase.CLIMB;

		if (phase == Phase.CLIMB) {
			turnTo(-60);
			if (y >= high) {
				phase = Phase.CYCLE;
				diving = true;
			} else {
				pilot.rocket();
			}
			return;
		}

		// Dive until the lower height, then pull up until the upper one or speed runs out.
		if (diving && y <= low)
			diving = false;
		else if (!diving && (y >= high || MC.player.getDeltaMovement().horizontalDistance() < 0.4))
			diving = true;
		turnTo(diving ? 40 : -40);
	}

	private void turnTo(float pitch) {
		float current = MC.player.getXRot();
		MC.player.setXRot(current + Math.max(-8f, Math.min(8f, pitch - current)));
	}
}
