package net.aoba.module.modules.world;

import net.aoba.utils.player.Priority;
import java.util.HashSet;

import com.google.common.collect.Lists;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent.Post;
import net.aoba.event.events.TickEvent.Pre;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.colors.Color;
import net.aoba.interfaces.IMultiPlayerGameMode;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.BlocksSetting;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.ShaderSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Mines for you: everything in reach, or a tunnel that it walks down by itself. */
public class AutoMine extends Module implements Render3DListener, TickListener {

	public enum Mode {
		AREA, TUNNEL
	}

	private final EnumSetting<Mode> mode = EnumSetting.<Mode>builder().id("automine_mode").displayName("Mode")
			.description("Area: breaks what is in reach. Tunnel: digs a 1x2 tunnel the way you face and walks down it.")
			.defaultValue(Mode.AREA).build();

	private final FloatSetting radius = FloatSetting.builder().id("automine_radius").displayName("Radius")
			.description("How far Area mode looks. Never past your reach.").defaultValue(5f).minValue(1f).maxValue(6f)
			.step(1f).build();

	private final BooleanSetting onlyListed = BooleanSetting.builder().id("automine_only_listed")
			.displayName("Only Listed").description("Area mode breaks only the blocks in the list (ores by default).")
			.defaultValue(false).build();

	private final BlocksSetting blocks = BlocksSetting.builder().id("automine_blocks").displayName("Blocks")
			.description("Blocks broken when Only Listed is on.")
			.defaultValue(new HashSet<Block>(Lists.newArrayList(Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE,
					Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE,
					Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.NETHER_GOLD_ORE, Blocks.REDSTONE_ORE,
					Blocks.DEEPSLATE_REDSTONE_ORE, Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE, Blocks.DIAMOND_ORE,
					Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE,
					Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS)))
			.build();

	private final BooleanSetting noDelay = BooleanSetting.builder().id("automine_no_delay").displayName("No Break Delay")
			.description("Starts the next block at once, and breaks several per tick when they break instantly.")
			.defaultValue(true).build();

	private final BooleanSetting autoTool = BooleanSetting.builder().id("automine_auto_tool").displayName("Auto Tool")
			.description("Picks the fastest hotbar tool for each block.").defaultValue(true).build();

	private final BooleanSetting keepFloor = BooleanSetting.builder().id("automine_keep_floor").displayName("Keep Floor")
			.description("Never breaks blocks below your feet.").defaultValue(true).build();

	private final BooleanSetting avoidLiquids = BooleanSetting.builder().id("automine_avoid_liquids")
			.displayName("Avoid Liquids").description("Leaves blocks that are holding back water or lava.")
			.defaultValue(true).build();

	private final BooleanSetting stopOnDamage = BooleanSetting.builder().id("automine_stop_damage")
			.displayName("Stop On Damage").description("Turns off when you get hurt.").defaultValue(true).build();

	private final ShaderSetting color = ShaderSetting.builder().id("automine_color").displayName("Color")
			.description("Color of the block being mined.").defaultValue(Shader.solid(new Color(0f, 1f, 1f, 1f)))
			.build();

	private BlockPos current;
	private boolean mining, walking;
	private int slotBefore = -1;
	private float lastHealth;
	private Direction heading;

	public AutoMine() {
		super("AutoMine");
		setCategory(Category.of("World"));
		setDescription("Mines blocks around you, or digs a tunnel by itself.");
		addSettings(mode, radius, onlyListed, blocks, noDelay, autoTool, keepFloor, avoidLiquids, stopOnDamage, color);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		heading = null;
		lastHealth = MC.player == null ? 0 : MC.player.getHealth();
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		stopMining();
		stopWalking();
		if (slotBefore >= 0 && MC.player != null)
			MC.player.getInventory().setSelectedSlot(slotBefore);
		slotBefore = -1;
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onRender(Render3DEvent event) {
		if (current != null)
			event.getRenderer().drawBox(new AABB(current), color.getValue(), 1.0f);
	}

	/** True while a break is running, so vanilla's "attack released" reset is skipped. */
	public boolean isMining() {
		return mining;
	}

	private void stopMining() {
		boolean was = mining;
		mining = false;
		current = null;
		if (was && MC.gameMode != null)
			MC.gameMode.stopDestroyBlock();
	}

	private void stopWalking() {
		if (walking)
			MC.options.keyUp.setDown(false);
		walking = false;
	}

	private boolean holdsBackLiquid(BlockPos pos) {
		for (Direction side : Direction.values())
			if (side != Direction.DOWN && !MC.level.getFluidState(pos.relative(side)).isEmpty())
				return true;
		return false;
	}

	private boolean breakable(BlockPos pos) {
		BlockState state = MC.level.getBlockState(pos);
		if (state.isAir() || !state.getFluidState().isEmpty() && state.getShape(MC.level, pos).isEmpty())
			return false;
		if (!MC.player.isCreative() && state.getDestroySpeed(MC.level, pos) < 0)
			return false;
		return !avoidLiquids.getValue() || !holdsBackLiquid(pos);
	}

	private boolean inReach(BlockPos pos) {
		double range = MC.player.blockInteractionRange();
		return new AABB(pos).distanceToSqr(MC.player.getEyePosition()) <= range * range;
	}

	private BlockPos nextInArea() {
		int rad = radius.getValue().intValue();
		Vec3 eyes = MC.player.getEyePosition();
		BlockPos center = MC.player.blockPosition();
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-rad, -rad, -rad), center.offset(rad, rad + 1, rad))) {
			double distance = Vec3.atCenterOf(pos).distanceToSqr(eyes);
			if (distance >= bestDistance || !inReach(pos) || !breakable(pos))
				continue;
			if (keepFloor.getValue() && pos.getY() < MC.player.getBlockY())
				continue;
			if (onlyListed.getValue() && !blocks.getValue().contains(MC.level.getBlockState(pos).getBlock()))
				continue;
			best = pos.immutable();
			bestDistance = distance;
		}
		return best;
	}

	private BlockPos nextInTunnel() {
		BlockPos feet = MC.player.blockPosition();
		for (int ahead = 1; ahead <= 3; ahead++) {
			BlockPos column = feet.relative(heading, ahead);
			for (BlockPos pos : new BlockPos[] { column.above(), column })
				if (inReach(pos) && breakable(pos))
					return pos;
		}
		return null;
	}

	/** Walks on only over solid, dry ground into a cleared space. */
	private void walkTunnel() {
		BlockPos next = MC.player.blockPosition().relative(heading);
		for (BlockPos pos : new BlockPos[] { next, next.above() }) {
			if (!MC.level.getFluidState(pos).isEmpty() || !MC.level.getFluidState(pos.relative(heading)).isEmpty()) {
				stopHere("liquid ahead");
				return;
			}
		}
		if (MC.level.getBlockState(next.below()).getCollisionShape(MC.level, next.below()).isEmpty()) {
			stopHere("a drop ahead");
			return;
		}
		boolean clear = MC.level.getBlockState(next).getCollisionShape(MC.level, next).isEmpty()
				&& MC.level.getBlockState(next.above()).getCollisionShape(MC.level, next.above()).isEmpty();
		if (!clear) {
			stopWalking();
			// Blocked by something we will not break.
			if (nextInTunnel() == null)
				stopHere("a block it can't break");
			return;
		}
		// Steer at the middle of the tunnel so we don't snag on its sides.
		Vec3 aim = Vec3.atBottomCenterOf(MC.player.blockPosition().relative(heading, 2));
		MC.player.setYRot((float) Math.toDegrees(Math.atan2(-(aim.x - MC.player.getX()), aim.z - MC.player.getZ())));
		MC.options.keyUp.setDown(true);
		walking = true;
	}

	private void stopHere(String why) {
		sendChatMessage("AutoMine stopped: " + why + ".");
		state.setValue(false);
	}

	private void selectTool(BlockPos pos) {
		if (!autoTool.getValue())
			return;
		int best = findFastestTool(MC.level.getBlockState(pos)).slot();
		int selected = MC.player.getInventory().getSelectedSlot();
		if (best >= 0 && best < 9 && best != selected) {
			if (slotBefore < 0)
				slotBefore = selected;
			MC.player.getInventory().setSelectedSlot(best);
		}
	}

	private boolean instant(BlockPos pos) {
		return MC.player.isCreative()
				|| MC.level.getBlockState(pos).getDestroyProgress(MC.player, MC.level, pos) >= 1.0f;
	}

	@Override
	public void onTick(Pre event) {
		if (MC.player == null || MC.level == null)
			return;
		// With KillAura on guard, hits taken in a fight don't stop it; being low for any other reason does.
		boolean guarded = Aoba.getInstance().moduleManager.killaura.state.getValue()
				&& (Priority.blocked(Priority.EAT) || MC.player.getHealth() > 6);
		if (stopOnDamage.getValue() && !guarded && MC.player.getHealth() < lastHealth) {
			stopHere("you took damage");
			return;
		}
		lastHealth = MC.player.getHealth();
		if (Priority.containerOpen() || MC.player.isUsingItem() || Priority.blocked(Priority.WORK)) {
			stopMining();
			stopWalking();
			return;
		}

		boolean tunnel = mode.getValue() == Mode.TUNNEL;
		if (tunnel && heading == null)
			heading = MC.player.getDirection();

		IMultiPlayerGameMode gameMode = (IMultiPlayerGameMode) MC.gameMode;
		// Instant blocks can go several to a tick; the cap keeps the connection from flooding.
		for (int broken = 0; broken < 8; broken++) {
			if (current == null || !breakable(current) || !inReach(current)) {
				current = tunnel ? nextInTunnel() : nextInArea();
				mining = false;
			}
			if (current == null)
				break;
			selectTool(current);
			if (noDelay.getValue())
				gameMode.aoba$clearDestroyDelay();
			boolean wasInstant = instant(current);
			if (mining)
				MC.gameMode.continueDestroyBlock(current, Direction.UP);
			else {
				// Like holding the button: the first swing already counts towards the break.
				mining = MC.gameMode.startDestroyBlock(current, Direction.UP);
				if (mining && !wasInstant)
					MC.gameMode.continueDestroyBlock(current, Direction.UP);
			}
			MC.player.swing(InteractionHand.MAIN_HAND, MC.player.getMainHandItem().getAttackAnimation(), false);
			if (!noDelay.getValue() || !wasInstant)
				break;
			current = null;
			mining = false;
		}

		if (tunnel)
			walkTunnel();
	}

	@Override
	public void onTick(Post event) {
	}
}
