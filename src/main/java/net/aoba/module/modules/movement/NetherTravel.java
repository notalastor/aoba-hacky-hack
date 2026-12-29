package net.aoba.module.modules.movement;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.screens.ModulePanel;
import net.aoba.map.Pathing;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.module.modules.world.oresim.OreSeeds;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.StringSetting;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * Flies to typed coordinates with Baritone's elytra pathfinder, which predicts Nether terrain from the world seed.
 * This module sets Baritone up, converts coordinates, takes off and watches for the landing.
 */
public class NetherTravel extends Module implements TickListener, ModulePanel {

	private static final int MIN_FIREWORKS = 6, ARRIVED = 128;

	private final StringSetting targetX = StringSetting.builder().id("nethertravel_x").displayName("X")
			.defaultValue("").build();
	private final StringSetting targetZ = StringSetting.builder().id("nethertravel_z").displayName("Z")
			.defaultValue("").build();
	private final BooleanSetting overworldCoords = BooleanSetting.builder().id("nethertravel_overworld")
			.displayName("Overworld Coords")
			.description("X and Z are Overworld coordinates. In the Nether they are divided by 8.")
			.defaultValue(false).build();
	private final BooleanSetting takeOff = BooleanSetting.builder().id("nethertravel_takeoff").displayName("Take Off")
			.description("Jumps and opens the elytra for you. Needs a few blocks of room overhead.")
			.defaultValue(true).build();

	private int x, z, ticks, grounded, tries;
	private boolean started, flown, finished;
	private String status = "Type where to go, then turn on.";

	public NetherTravel() {
		super("NetherTravel");
		setCategory(Category.of("Movement"));
		setDescription("Flies to coordinates by elytra, using Baritone and the world seed.");
		addSettings(targetX, targetZ, overworldCoords, takeOff);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		started = flown = finished = false;
		ticks = grounded = tries = 0;
		// Saved as on from the last session: never start flying by itself.
		if (MC.player == null)
			state.setValue(false);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		if (!started || MC.player == null)
			return;
		MC.options.keyJump.setDown(false);
		if (MC.player.isFallFlying() && !finished) {
			// Just stopping would leave the player gliding with nobody steering.
			Pathing.command("goal " + MC.player.getBlockX() + " " + MC.player.getBlockZ());
			Pathing.command("elytra");
			status = "Stopping: landing here.";
			sendChatMessage("NetherTravel: landing here. Type #stop to take over instead.");
		} else {
			Pathing.command("stop");
		}
	}

	@Override
	public void onToggle() {
	}

	/** The typed number in this dimension's coordinates. */
	private int convert(String text) {
		double value = Double.parseDouble(text.trim().replace(",", ""));
		if (MC.level.dimension() == Level.NETHER && overworldCoords.getValue())
			value /= 8;
		else if (MC.level.dimension() == Level.OVERWORLD && !overworldCoords.getValue())
			value *= 8;
		return Mth.floor(value);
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
		sendChatMessage("NetherTravel: " + why);
		state.setValue(false);
	}

	private void start() {
		if (!Pathing.isAvailable()) {
			stop("needs Baritone (standalone), which isn't installed. Nothing was sent.");
			return;
		}
		try {
			x = convert(targetX.getValue());
			z = convert(targetZ.getValue());
		} catch (NumberFormatException e) {
			stop("type a number for X and Z first.");
			return;
		}
		if (fireworks() < MIN_FIREWORKS) {
			stop("needs at least " + MIN_FIREWORKS + " firework rockets.");
			return;
		}
		if (!wearElytra()) {
			stop("needs an elytra that isn't about to break.");
			return;
		}
		var aoba = Aoba.getInstance().moduleManager;
		for (Module other : new Module[] { aoba.elytraFly, aoba.fly, aoba.autowalk })
			other.state.setValue(false);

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
		status = "Going to " + x + ", " + z + (predict ? " using the seed." : ".");
		sendChatMessage("NetherTravel: " + status
				+ (nether && seed == null ? " No seed for this server, so expect backtracking." : ""));
	}

	private boolean roomToTakeOff() {
		var pos = MC.player.blockPosition();
		for (int up = 2; up <= 4; up++)
			if (!MC.level.getBlockState(pos.above(up)).canBeReplaced())
				return false;
		return true;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.level == null)
			return;
		if (!started) {
			start();
			return;
		}
		ticks++;
		if (MC.player.isDeadOrDying()) {
			finished = true;
			stop("you died.");
			return;
		}
		double far = Math.hypot(x - MC.player.getX(), z - MC.player.getZ());
		if (MC.player.isFallFlying()) {
			flown = true;
			grounded = 0;
			MC.options.keyJump.setDown(false);
			status = (int) far + " blocks to go, " + fireworks() + " fireworks.";
			return;
		}

		if (flown) {
			if (!MC.player.onGround()) {
				grounded = 0;
			} else if (++grounded > 60) {
				finished = true;
				stop(far <= ARRIVED ? "arrived, " + (int) far + " blocks from the target."
						: "landed " + (int) far + " blocks short. Check fireworks and elytra.");
			}
			return;
		}

		if (!takeOff.getValue()) {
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

	@Override
	public void onTick(TickEvent.Post event) {
	}

	@Override
	public void buildPanel(Ui ui) {
		ui.note(status);
		ui.field("x", "Destination X", targetX.getValue(), targetX::setValue);
		ui.field("z", "Destination Z", targetZ.getValue(), targetZ::setValue);
		if (MC.getSingleplayerServer() != null)
			ui.note("World seed: automatic in singleplayer.");
		else
			ui.field("seed", "World seed of this server", OreSeeds.shared().typed(), OreSeeds.shared()::type);
		ui.button("fly", state.getValue() ? "Stop and land" : "Fly there", () -> {
			if (!state.getValue())
				ui.closeMenu();
			state.setValue(!state.getValue());
		});
	}
}
