package net.aoba.module.modules.movement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;

import net.aoba.managers.CommandManager;
import net.aoba.map.Pathing;
import net.aoba.module.modules.world.oresim.OreSeeds;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.Level;

/**
 * Nether flight with Baritone's elytra pathfinder, which predicts the terrain from the world seed. Sets Baritone up,
 * takes off and watches for the landing. Driven by AutoPilot.
 */
final class NetherRoute {
	private static final Minecraft MC = Minecraft.getInstance();
	private static final int MIN_FIREWORKS = 6, ARRIVED = 128;

	private final AutoPilot pilot;

	/** How hard to save rockets: the speed (blocks per tick) Baritone lets the glide drop to before firing one. */
	public enum Saving {
		OFF("Off (fastest)", 1.2, false), BALANCED("Balanced", 0.9, true), MAXIMUM("Maximum (slowest)", 0.6, true);

		final String label;
		final double speed;
		final boolean conserve;

		Saving(String label, double speed, boolean conserve) {
			this.label = label;
			this.speed = speed;
			this.conserve = conserve;
		}
	}

	/** An unfinished flight, kept on disk so a kick or restart doesn't lose it. */
	private record Trip(String server, String dimension, int x, int z) {
	}

	private final Path tripFile = FabricLoader.getInstance().getConfigDir().resolve("aoba-nether-travel.json");

	private ClientLevel level;
	private boolean resuming;
	private int rocketsAtStart, waited, circling, spots;
	private int x, z, ticks, grounded, tries;
	private boolean started, flown, finished;
	String status = "";

	NetherRoute(AutoPilot pilot) {
		this.pilot = pilot;
	}

	/** Toward x z; with resume, the saved trip is picked up once back in its world. */
	void begin(int toX, int toZ, boolean resume) {
		x = toX;
		z = toZ;
		started = flown = finished = false;
		ticks = grounded = tries = waited = circling = spots = 0;
		resuming = resume;
		status = "";
	}

	void end() {
		if (!started || MC.player == null)
			return;
		started = false;
		MC.options.keyJump.setDown(false);
		if (MC.player.isFallFlying() && !finished) {
			// Just stopping would leave the player gliding with nobody steering.
			Pathing.command("goal " + MC.player.getBlockX() + " " + MC.player.getBlockZ());
			Pathing.command("elytra");
			say("landing here. Type #stop to take over instead.");
		} else {
			Pathing.command("stop");
		}
	}

	private static void say(String message) {
		CommandManager.sendChatMessage("AutoPilot: " + message);
	}

	/** The unfinished trip kept on disk, as "x z", or null. */
	String unfinished() {
		Trip trip = trip();
		return trip == null ? null : trip.x() + " " + trip.z();
	}

	int[] unfinishedTarget() {
		Trip trip = trip();
		return trip == null ? null : new int[] { trip.x(), trip.z() };
	}

	private Trip trip() {
		try {
			return Files.exists(tripFile) ? new Gson().fromJson(Files.readString(tripFile), Trip.class) : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private void save(Trip trip) {
		try {
			if (trip == null)
				Files.deleteIfExists(tripFile);
			else
				Files.writeString(tripFile, new Gson().toJson(trip));
		} catch (IOException e) {
			e.printStackTrace();
		}
	}

	private static String server() {
		if (MC.getCurrentServer() != null)
			return MC.getCurrentServer().ip;
		return MC.getSingleplayerServer() != null ? MC.getSingleplayerServer().getWorldData().getLevelName() : "";
	}

	private static String dimension() {
		return MC.level.dimension().identifier().toString();
	}

	/** The level went away (kick, disconnect, portal): pick the trip up again when it can be. */
	private void lost() {
		if (!started)
			return;
		started = flown = false;
		resuming = true;
		ticks = grounded = tries = waited = circling = spots = 0;
		MC.options.keyJump.setDown(false);
	}

	/** True once the saved trip can carry on here. */
	private boolean readyToResume() {
		Trip trip = trip();
		if (trip == null) {
			stop("there is no unfinished trip.");
			return false;
		}
		if (!trip.server().equals(server()) || !trip.dimension().equals(dimension())) {
			status = "Waiting to be back on " + trip.server() + " in " + trip.dimension() + ".";
			waited = 0;
			return false;
		}
		if (!MC.level.hasChunk(MC.player.getBlockX() >> 4, MC.player.getBlockZ() >> 4))
			return false;
		// In mid-air there is no time to lose; on the ground let the world load.
		if (++waited < (MC.player.onGround() ? 60 : 2))
			return false;
		x = trip.x();
		z = trip.z();
		return true;
	}

	private static boolean isRocket(ItemStack stack) {
		Fireworks data = stack.get(DataComponents.FIREWORKS);
		return stack.is(Items.FIREWORK_ROCKET) && (data == null || data.explosions().isEmpty());
	}

	private static int duration(ItemStack stack) {
		Fireworks data = stack.get(DataComponents.FIREWORKS);
		return data == null ? 0 : data.flightDuration();
	}

	/**
	 * Baritone only fires rockets from the hotbar. Keeps it stocked from the inventory, with the longest burning ones,
	 * which go furthest each.
	 */
	private void stockHotbar() {
		if (MC.player.containerMenu != MC.player.inventoryMenu)
			return;
		var inventory = MC.player.getInventory();
		int best = -1, first = -1, empty = -1, ready = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack stack = inventory.getItem(i);
			if (i < 9 && stack.isEmpty() && empty < 0)
				empty = i;
			if (!isRocket(stack))
				continue;
			if (i < 9) {
				ready += stack.getCount();
				if (first < 0)
					first = i;
			}
			if (best < 0 || duration(stack) > duration(inventory.getItem(best))
					|| duration(stack) == duration(inventory.getItem(best)) && i >= 9 && best < 9)
				best = i;
		}
		if (best < 0)
			return;
		int target;
		if (first < 0)
			target = empty >= 0 ? empty : 8;
		else if (duration(inventory.getItem(best)) > duration(inventory.getItem(first)))
			target = first;
		else if (ready < 8 && best >= 9)
			target = empty >= 0 ? empty : first;
		else
			return;
		if (best != target)
			MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, best < 9 ? 36 + best : best, target,
					ContainerInput.SWAP, MC.player);
	}

	private int fireworks() {
		int count = 0;
		for (int i = 0; i < 36; i++)
			if (MC.player.getInventory().getItem(i).is(Items.FIREWORK_ROCKET))
				count += MC.player.getInventory().getItem(i).getCount();
		return count;
	}

	private boolean wearElytra() {
		if (MC.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA))
			return true;
		for (int i = 0; i < 36; i++) {
			var stack = MC.player.getInventory().getItem(i);
			if (stack.is(Items.ELYTRA) && stack.getMaxDamage() - stack.getDamageValue() > 5) {
				int slot = i < 9 ? 36 + i : i, menu = MC.player.inventoryMenu.containerId;
				// Pick it up, put it on the chest, put the chestplate where the elytra was.
				MC.gameMode.handleContainerInput(menu, slot, 0, ContainerInput.PICKUP, MC.player);
				MC.gameMode.handleContainerInput(menu, 6, 0, ContainerInput.PICKUP, MC.player);
				MC.gameMode.handleContainerInput(menu, slot, 0, ContainerInput.PICKUP, MC.player);
				return true;
			}
		}
		return false;
	}

	private void stop(String why) {
		status = why;
		pilot.done(why);
	}

	private void start() {
		if (!Pathing.isAvailable()) {
			stop("needs Baritone (standalone), which isn't installed. Nothing was sent.");
			return;
		}
		// Already in the air, Baritone has to be given the path whatever is left.
		if (fireworks() < MIN_FIREWORKS && (MC.player.onGround() || !resuming)) {
			stop("needs at least " + MIN_FIREWORKS + " firework rockets.");
			return;
		}
		if (!wearElytra()) {
			stop("needs an elytra that isn't about to break.");
			return;
		}
		stockHotbar();
		save(new Trip(server(), dimension(), x, z));
		level = MC.level;
		rocketsAtStart = fireworks();
		Pathing.command("set elytraFireworkSpeed " + pilot.rocketSaving().speed);
		Pathing.command("set elytraConserveFireworks " + pilot.rocketSaving().conserve);

		boolean nether = MC.level.dimension() == Level.NETHER;
		Long seed = OreSeeds.shared().current();
		boolean predict = nether && seed != null;
		Pathing.command("set elytraTermsAccepted true");
		Pathing.command("set elytraAutoJump false");
		Pathing.command("set elytraAllowAboveRoof " + (nether && MC.player.getY() >= 127));
		if (predict)
			Pathing.command("set elytraNetherSeed " + seed);
		Pathing.command("set elytraPredictTerrain " + predict);
		Pathing.command("goal " + x + " " + z);
		Pathing.command("elytra");
		started = true;
		status = (resuming ? "Carrying on to " : "Going to ") + net.aoba.module.modules.render.Privacy.blockX(x) + ", "
				+ net.aoba.module.modules.render.Privacy.blockZ(z) + (predict ? " using the seed." : ".");
		say(status
				+ (nether && seed == null ? " No seed for this server, so expect backtracking." : ""));
	}

	private boolean roomToTakeOff() {
		var pos = MC.player.blockPosition();
		for (int up = 2; up <= 4; up++)
			if (!MC.level.getBlockState(pos.above(up)).canBeReplaced())
				return false;
		return true;
	}

	/** Baritone can circle over a target with no safe ground until the rockets run out, so ask for one nearby. */
	private void findSpot() {
		if (++circling < 300)
			return;
		circling = 0;
		if (spots >= 4) {
			if (spots++ == 4)
				say("no safe landing spot here. Type #stop and land yourself.");
			return;
		}
		int[][] around = { { 72, 0 }, { 0, 72 }, { -72, 0 }, { 0, -72 } };
		int[] step = around[spots++];
		Pathing.command("goal " + (x + step[0]) + " " + (z + step[1]));
		Pathing.command("elytra");
		say("nowhere to land, trying a spot nearby.");
	}

	void tick() {
		if (MC.player == null || MC.level == null) {
			lost();
			return;
		}
		if (started && MC.level != level)
			lost();
		if (!started) {
			if (!resuming || readyToResume())
				start();
			return;
		}
		ticks++;
		if (MC.player.isDeadOrDying()) {
			finished = true;
			save(null);
			stop("you died.");
			return;
		}
		double far = Math.hypot(x - MC.player.getX(), z - MC.player.getZ());
		if (ticks % 10 == 0)
			stockHotbar();
		if (MC.player.isFallFlying()) {
			flown = true;
			grounded = 0;
			MC.options.keyJump.setDown(false);
			status = (int) far + " blocks to go, " + fireworks() + " fireworks (" + Math.max(0, rocketsAtStart - fireworks())
					+ " used).";
			if (far <= 48)
				findSpot();
			return;
		}

		if (flown) {
			if (!MC.player.onGround()) {
				grounded = 0;
			} else if (++grounded > 60) {
				finished = true;
				if (far <= ARRIVED)
					save(null);
				stop(far <= ARRIVED ? "arrived, " + (int) far + " blocks from the target."
						: "landed " + (int) far + " blocks short. Check fireworks and elytra.");
			}
			return;
		}

		// A kick in mid-air must reopen the elytra whatever the Take Off setting says.
		if (!pilot.takesOff() && !(resuming && !MC.player.onGround())) {
			status = "Jump and open your elytra to start.";
			return;
		}
		if (MC.player.onGround()) {
			MC.options.keyJump.setDown(false);
			// Give the path a moment to be worked out first.
			if (ticks % 30 == 0) {
				if (tries++ >= 5 || !roomToTakeOff()) {
					stop("couldn't take off. Stand in the open or on a ledge and try again.");
					return;
				}
				MC.options.keyJump.setDown(true);
			}
		} else {
			// A second press on the way down opens the elytra.
			MC.options.keyJump.setDown(MC.player.getDeltaMovement().y < 0 && !MC.options.keyJump.isDown());
		}
	}

}
