package net.aoba.module.modules.render;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import net.aoba.Aoba;
import net.aoba.event.events.PlaySoundEvent;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.listeners.PlaySoundListener;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.module.TickModule;
import net.aoba.utils.entity.FakePlayerEntity;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Warns about players you are not meant to see: invisible ones, ones missing from the player
 * list, spectators, and chests or doors that move with nobody there. It cannot see a player
 * the server sends nothing about.
 */
public class AntiVanish extends TickModule implements Render3DListener, PlaySoundListener {
	private final Set<UUID> told = new HashSet<>();
	private final Set<Player> shown = new HashSet<>();
	private final net.aoba.rendering.MarkerStyle style = new net.aoba.rendering.MarkerStyle(this);
	private int soundWait;

	public AntiVanish() {
		super("AntiVanish", "Render", "Warns about hidden, invisible and spectating players.");
	}

	@Override
	protected void start() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(PlaySoundListener.class, this);
		told.clear();
	}

	@Override
	protected void stop() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(PlaySoundListener.class, this);
		shown.clear();
	}

	@Override
	protected void tick() {
		if (soundWait > 0)
			soundWait--;
		shown.clear();
		for (Player player : MC.level.players()) {
			if (player == MC.player || player instanceof FakePlayerEntity)
				continue;
			boolean unlisted = MC.player.connection.getPlayerInfo(player.getUUID()) == null;
			if (!unlisted && !player.isInvisible() && !player.isSpectator())
				continue;
			shown.add(player);
			if (told.add(player.getUUID()))
				sendChatMessage("AntiVanish: " + player.getName().getString()
						+ (unlisted ? " is here but not in the player list." : " is here and hidden."));
		}
		if (MC.player.tickCount % 20 == 0)
			for (PlayerInfo info : MC.player.connection.getOnlinePlayers())
				if (info.getGameMode() == GameType.SPECTATOR && !info.getProfile().id().equals(MC.player.getUUID())
						&& told.add(info.getProfile().id()))
					sendChatMessage("AntiVanish: " + info.getProfile().name() + " is in spectator mode.");
	}

	@Override
	public void onPlaySound(PlaySoundEvent event) {
		if (MC.player == null || MC.level == null || soundWait > 0)
			return;
		var sound = event.getSoundInstance();
		String name = sound.getIdentifier().getPath();
		if (!name.contains("chest.open") && !name.contains("barrel.open") && !name.contains("shulker_box.open"))
			return;
		Vec3 at = new Vec3(sound.getX(), sound.getY(), sound.getZ());
		for (Player player : MC.level.players())
			if (player.position().distanceTo(at) < 8 && (player == MC.player || !player.isSpectator()))
				return;
		soundWait = 100;
		sendChatMessage("AntiVanish: a container opened at " + Privacy.coords(net.minecraft.core.BlockPos.containing(at))
				+ " with nobody visible.");
	}

	@Override
	public void onRender(Render3DEvent event) {
		for (Player player : shown)
			style.draw(event.getRenderer(), player.getBoundingBox());
	}
}
