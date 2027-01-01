package net.aoba.module.modules.movement;

import java.util.HashSet;
import java.util.Set;

import net.aoba.Aoba;
import net.aoba.gui.screens.ModulePanel;
import net.aoba.map.Pathing;
import net.aoba.module.Module;
import net.aoba.module.TickModule;
import net.aoba.module.modules.render.Privacy;
import net.aoba.module.modules.world.oresim.OreSeeds;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.path.BlockScan;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * Every automatic elytra flight in one module. Normal mode goes to X Z and lands (through Baritone and the world seed
 * below the Nether roof); Pitch40 mode flies the rocket saving pattern. Can also search for elytra.
 */
public class AutoPilot extends TickModule implements ModulePanel {
	public enum FlightMode {
		Normal, Pitch40
	}

	private final EnumSetting<FlightMode> mode = EnumSetting.<FlightMode>builder().id("autopilot_mode")
			.displayName("Mode").description("Normal flies to X Z. Pitch40 saves rockets over long distances.")
			.defaultValue(FlightMode.Normal).build();
	{
		addSetting(mode);
	}
	private final StringSetting targetX = text("x", "X", "");
	private final StringSetting targetZ = text("z", "Z", "");
	private final BooleanSetting overworldCoords = flag("overworld", "X Z Are Overworld", false);
	private final FloatSetting height = number("height", "Cruise Height", 200f, 70f, 320f, 10f);
	private final FloatSetting minHeight = number("pitch_min", "Pitch40 Low", 180f, -60f, 1000f, 10f);
	private final FloatSetting maxHeight = number("pitch_max", "Pitch40 High", 260f, -40f, 1100f, 10f);
	private final BooleanSetting takeOff = flag("takeoff", "Take Off", true);
	private final EnumSetting<NetherRoute.Saving> saving = EnumSetting.<NetherRoute.Saving>builder()
			.id("autopilot_saving").displayName("Nether Rocket Saving")
			.description("Glides longer between rockets. Slower the more it saves.")
			.defaultValue(NetherRoute.Saving.BALANCED).build();
	private final BooleanSetting report = flag("report", "Report Elytra", true);
	private final BooleanSetting search = flag("search", "Search For Elytra", false);

	private final NetherRoute route = new NetherRoute(this);
	private final CruiseFlight cruise = new CruiseFlight(this);
	private final Pitch40Flight pitch40 = new Pitch40Flight(this);
	private final BlockScan ships = new BlockScan(
			state -> state.is(Blocks.DRAGON_WALL_HEAD) || state.is(Blocks.DRAGON_HEAD), 10);
	private final Set<BlockPos> told = new HashSet<>();

	private enum Engine {
		WAITING, ROUTE, CRUISE, PITCH40, LANDING
	}

	private Engine engine = Engine.WAITING;
	private boolean resumeAsked, searching, hasGoal;
	private int goalX, goalZ, rocketWait, leg;
	private String status = "Type where to go, then turn on.";

	public AutoPilot() {
		super("AutoPilot", "Movement", "Flies your elytra for you: to coordinates, pitch 40, or searching for elytra.");
		addSetting(saving);
	}

	@Override
	protected void start() {
		engine = Engine.WAITING;
		rocketWait = leg = 0;
		told.clear();
		ships.reset();
		// Still on from the last session: carry on with an unfinished Nether trip once in its world.
		if (MC.player == null && route.unfinished() != null)
			resumeAsked = true;
		else if (MC.player == null)
			state.setValue(false);
	}

	@Override
	protected void stop() {
		route.end();
		cruise.end();
		engine = Engine.WAITING;
		resumeAsked = false;
	}

	/** Sets the destination, in this dimension's coordinates. */
	public void setTarget(int x, int z) {
		overworldCoords.setValue(false);
		targetX.setValue(Integer.toString(x));
		targetZ.setValue(Integer.toString(z));
	}

	/** Flies there now, restarting a flight already under way. */
	public void flyTo(int x, int z) {
		setTarget(x, z);
		search.setValue(false);
		if (state.getValue())
			state.setValue(false);
		state.setValue(true);
	}

	public String targetX() {
		return targetX.getValue();
	}

	public String targetZ() {
		return targetZ.getValue();
	}

	public void setTargetX(String x) {
		targetX.setValue(x);
	}

	public void setTargetZ(String z) {
		targetZ.setValue(z);
	}

	public FlightMode mode() {
		return mode.getValue();
	}

	public void setMode(FlightMode value) {
		mode.setValue(value);
	}

	public String status() {
		return engine == Engine.ROUTE && !route.status.isEmpty() ? route.status : status;
	}

	NetherRoute.Saving rocketSaving() {
		return saving.getValue();
	}

	boolean takesOff() {
		return takeOff.getValue();
	}

	float cruiseHeight() {
		return height.getValue();
	}

	float pitchLow() {
		return minHeight.getValue();
	}

	float pitchHigh() {
		return maxHeight.getValue();
	}

	/** Called by a flight when it is over. */
	void done(String why) {
		status = why;
		finish(why);
	}

	/** Fires a rocket from the hotbar, bringing a stack down first if needed. At most one every 30 ticks. */
	void rocket() {
		if (rocketWait > 0)
			return;
		int slot = hotbar(s -> s.is(Items.FIREWORK_ROCKET));
		if (slot < 0) {
			var found = find(s -> s.is(Items.FIREWORK_ROCKET));
			if (!found.found()) {
				if (engine == Engine.PITCH40)
					done("out of fireworks.");
				return;
			}
			MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, found.slot(), 8, ContainerInput.SWAP,
					MC.player);
			rocketWait = 5;
			return;
		}
		int before = MC.player.getInventory().getSelectedSlot();
		swap(slot, false);
		useHeld();
		swap(before, false);
		rocketWait = 30;
	}

	private Integer parse(String value) {
		try {
			double number = Double.parseDouble(value.trim().replace(",", ""));
			if (overworldCoords.getValue() && MC.level.dimension() == Level.NETHER)
				number /= 8;
			return Mth.floor(number);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/** Only the elytra and rockets may move the player: anything else gets people kicked. */
	private void keepVanilla() {
		var all = Aoba.getInstance().moduleManager;
		for (Module other : new Module[] { all.elytraFly, all.elytraTarget, all.fly, all.glide, all.jetpack, all.speed,
				all.strafe, all.spider, all.higherjump, all.timer, all.nofall, all.noslowdown, all.antihunger,
				all.clickTP, all.autowalk }) {
			if (other.state.getValue()) {
				other.state.setValue(false);
				sendChatMessage("AutoPilot: turned " + other.getName() + " off for the flight.");
			}
		}
	}

	private void choose() {
		boolean resume = resumeAsked;
		resumeAsked = false;
		if (resume) {
			int[] trip = route.unfinishedTarget();
			if (trip == null) {
				done("there is no unfinished trip.");
				return;
			}
			route.begin(trip[0], trip[1], true);
			engine = Engine.ROUTE;
			return;
		}
		searching = search.getValue();
		Integer x = parse(targetX.getValue()), z = parse(targetZ.getValue());
		hasGoal = x != null && z != null && !searching;
		if (hasGoal) {
			goalX = x;
			goalZ = z;
		}
		if (mode.getValue() == FlightMode.Pitch40 && !searching) {
			pitch40.begin();
			engine = Engine.PITCH40;
			status = hasGoal ? "Pitch40 toward the target." : "Pitch40 the way you face.";
			return;
		}
		if (searching) {
			goalX = MC.player.getBlockX();
			goalZ = MC.player.getBlockZ();
		} else if (!hasGoal) {
			done("type a number for X and Z first.");
			return;
		}
		if (MC.level.dimension() == Level.NETHER && MC.player.getY() < 127 && !searching) {
			if (!Pathing.isAvailable()) {
				done("flying below the Nether roof needs Baritone (standalone), which isn't installed.");
				return;
			}
			route.begin(goalX, goalZ, false);
			engine = Engine.ROUTE;
			return;
		}
		cruise.begin(goalX, goalZ);
		engine = Engine.CRUISE;
		status = searching ? "Searching for elytra." : "Flying to the target.";
	}

	private void found(BlockPos pos, String what) {
		for (BlockPos old : told)
			if (old.closerThan(pos, 48))
				return;
		told.add(pos);
		sendChatMessage("AutoPilot: " + what + " at " + Privacy.coords(pos) + ".");
		if (searching) {
			searching = false;
			goalX = pos.getX();
			goalZ = pos.getZ();
			cruise.goal(goalX, goalZ);
		}
	}

	private void lookForElytra() {
		ships.tick();
		if (MC.level.dimension() == Level.END && !ships.found().isEmpty())
			found(ships.found().get(0), "an end ship");
		for (Entity entity : MC.level.entitiesForRendering())
			if (entity instanceof ItemFrame frame && frame.getItem().is(Items.ELYTRA))
				found(entity.blockPosition(), "an elytra");
	}

	/** A square spiral: each side a little longer than the last. */
	private void spiral() {
		if (leg != 0 && Math.hypot(goalX - MC.player.getX(), goalZ - MC.player.getZ()) >= 100)
			return;
		int length = 256 * (leg / 2 + 1);
		int[][] turns = { { 1, 0 }, { 0, 1 }, { -1, 0 }, { 0, -1 } };
		goalX += turns[leg % 4][0] * length;
		goalZ += turns[leg % 4][1] * length;
		leg++;
		cruise.goal(goalX, goalZ);
	}

	@Override
	protected void tick() {
		if (rocketWait > 0)
			rocketWait--;
		if (engine == Engine.WAITING) {
			choose();
			if (!state.getValue())
				return;
		}
		keepVanilla();
		if (report.getValue() || search.getValue())
			lookForElytra();
		switch (engine) {
		case ROUTE -> route.tick();
		case CRUISE -> {
			if (searching)
				spiral();
			cruise.tick();
		}
		case PITCH40 -> {
			if (hasGoal) {
				double dx = goalX + 0.5 - MC.player.getX(), dz = goalZ + 0.5 - MC.player.getZ();
				double far = Math.hypot(dx, dz);
				status = (int) far + " blocks to go.";
				if (far < 150 && MC.player.isFallFlying()) {
					// Close enough: the normal flight brings it down.
					cruise.begin(goalX, goalZ);
					engine = Engine.LANDING;
					status = "Landing.";
					return;
				}
				MC.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
			}
			pitch40.tick();
		}
		case LANDING -> cruise.tick();
		default -> {
		}
		}
	}

	@Override
	public void buildPanel(Ui ui) {
		ui.note(status());
		if (MC.level != null && MC.level.dimension() == Level.NETHER) {
			if (MC.getSingleplayerServer() != null)
				ui.note("World seed: automatic in singleplayer.");
			else
				ui.field("seed", "World seed of this server", OreSeeds.shared().typed(), OreSeeds.shared()::type);
		}
		String trip = route.unfinished();
		if (!state.getValue() && trip != null)
			ui.button("resume", "Resume Nether trip", () -> {
				resumeAsked = true;
				ui.closeMenu();
				state.setValue(true);
			});
		ui.button("fly", state.getValue() ? "Stop and land" : "Fly", () -> {
			if (!state.getValue())
				ui.closeMenu();
			state.setValue(!state.getValue());
		});
	}
}
