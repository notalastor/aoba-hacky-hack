package net.aoba.module.modules.render;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.aoba.Aoba;
import net.aoba.event.events.Render2DEvent;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.Render2DListener;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.colors.Color;
import net.aoba.map.WaypointRenderer;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.BooleanSetting;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Marks where a player you could see left the server. A player who only walks out of sight stays in the player list,
 * so they are not marked.
 */
public class LogoutSpots extends Module implements TickListener, Render3DListener, Render2DListener {

	/** How long after last being seen a disappearance from the list still counts. */
	private static final int RECENT = 40;

	private record Seen(String name, AABB box, float health, long tick) {
	}

	private record Spot(String where, String name, AABB box, float health, long time) {
	}

	private final BooleanSetting message = BooleanSetting.builder().id("logoutspots_message").displayName("Chat Message")
			.description("Says who logged out and where.").defaultValue(true).build();

	private final Map<UUID, Seen> seen = new HashMap<>();
	private final Map<UUID, Spot> spots = new HashMap<>();
	private final Shader color = Shader.solid(new Color(255, 45, 117));
	private Object level;
	private long tick;

	public LogoutSpots() {
		super("LogoutSpots");
		setCategory(Category.of("Render"));
		setDescription("Highlights where players logged out near you.");
		addSettings(message);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(Render2DListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(Render2DListener.class, this);
		seen.clear();
		spots.clear();
	}

	@Override
	public void onToggle() {
	}

	/** Server and dimension, so a spot is only drawn where it happened. */
	private static String where() {
		String server = MC.getCurrentServer() != null ? MC.getCurrentServer().ip : "";
		return server + "/" + MC.level.dimension().identifier();
	}

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (MC.player == null || MC.level == null)
			return;
		tick++;
		if (MC.level != level) {
			level = MC.level;
			seen.clear();
		}
		var connection = MC.player.connection;
		for (Player player : MC.level.players()) {
			// Client-side fakes and NPCs are not in the player list.
			if (player != MC.player && connection.getPlayerInfo(player.getUUID()) != null)
				seen.put(player.getUUID(), new Seen(player.getName().getString(), player.getBoundingBox(),
						player.getHealth() + player.getAbsorptionAmount(), tick));
		}
		// Back online.
		spots.keySet().removeIf(id -> connection.getPlayerInfo(id) != null);
		var entries = seen.entrySet().iterator();
		while (entries.hasNext()) {
			var entry = entries.next();
			Seen last = entry.getValue();
			if (tick - last.tick() > RECENT) {
				entries.remove();
			} else if (connection.getPlayerInfo(entry.getKey()) == null) {
				spots.put(entry.getKey(), new Spot(where(), last.name(), last.box(), last.health(),
						System.currentTimeMillis()));
				if (message.getValue()) {
					Vec3 at = last.box().getCenter();
					sendChatMessage(last.name() + " logged out at " + (int) Math.floor(at.x) + ", "
							+ (int) Math.floor(last.box().minY) + ", " + (int) Math.floor(at.z) + ".");
				}
				entries.remove();
			}
		}
	}

	@Override
	public void onRender(Render3DEvent event) {
		if (MC.level == null || spots.isEmpty())
			return;
		String here = where();
		for (Spot spot : spots.values())
			if (spot.where().equals(here))
				event.getRenderer().drawBox(spot.box(), color, 2.0f);
	}

	@Override
	public void onRender(Render2DEvent event) {
		if (MC.level == null || spots.isEmpty() || MC.gui.screen() != null)
			return;
		String here = where();
		for (Spot spot : spots.values()) {
			if (!spot.where().equals(here))
				continue;
			Vec3 top = new Vec3(spot.box().getCenter().x, spot.box().maxY + 0.4, spot.box().getCenter().z);
			long seconds = (System.currentTimeMillis() - spot.time()) / 1000;
			String ago = seconds < 60 ? seconds + "s" : seconds / 60 + "m";
			WaypointRenderer.label(event.getRenderer(), top,
					spot.name() + "  " + (int) Math.ceil(spot.health()) + " HP  " + ago + " ago");
		}
	}

	/** Spots currently marked. */
	public int count() {
		return spots.size();
	}
}
