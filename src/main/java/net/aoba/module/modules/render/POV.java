/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.render;

import java.util.UUID;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent.Post;
import net.aoba.event.events.TickEvent.Pre;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.utils.entity.FakePlayerEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

public class POV extends Module implements TickListener {
	private FakePlayerEntity fakePlayer;
	private String povString = null;
	private Entity povEntity = null;

	private static final int STAND_IN_ID = -3;
	private final UUID standInUuid = UUID.randomUUID();

	public POV() {
		super("POV");
		setCategory(Category.of("Render"));
		setDescription("Allows the player to see someone else's point-of-view.");
	}

	@Override
	public void onDisable() {
		Minecraft.getInstance().setCameraEntity(MC.player);
		removeStandIn();
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {

	}

	public void setEntityPOV(String entity) {
		povString = entity;
	}

	public Entity getEntity() {
		return povEntity;
	}

	public Player getEntityAsPlayer() {
		if (povEntity instanceof Player) {
			return (Player) povEntity;
		} else {
			return null;
		}
	}

	@Override
	public void onTick(Pre event) {
		LocalPlayer player = MC.player;
		povEntity = null;
		for (Entity entity : MC.level.players()) {
			if (entity.getName().getString().equals(povString)) {
				povEntity = entity;
			}
		}
		if (povEntity == null) {
			// Nobody to watch (or they left): look through our own eyes again.
			Minecraft.getInstance().setCameraEntity(player);
			removeStandIn();
			return;
		}
		Minecraft.getInstance().setCameraEntity(povEntity);
		// One stand-in so you can still see where your own body is.
		if (fakePlayer == null || fakePlayer.isRemoved()) {
			fakePlayer = new FakePlayerEntity();
			copyOntoStandIn(player);
			MC.level.addEntity(fakePlayer);
		}
		copyOntoStandIn(player);
		fakePlayer.yHeadRot = player.yHeadRot;
	}

	private void copyOntoStandIn(LocalPlayer player) {
		fakePlayer.restoreFrom(player);
		// Its own ids: with ours the world refuses to add it.
		fakePlayer.setId(STAND_IN_ID);
		fakePlayer.setUUID(standInUuid);
	}

	private void removeStandIn() {
		if (fakePlayer == null)
			return;
		if (MC.level != null)
			MC.level.removeEntity(STAND_IN_ID, Entity.RemovalReason.DISCARDED);
		fakePlayer = null;
	}

	@Override
	public void onTick(Post event) {

	}
}