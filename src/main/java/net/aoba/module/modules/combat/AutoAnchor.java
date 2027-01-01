package net.aoba.module.modules.combat;

import net.aoba.utils.player.CombatHand;
import net.aoba.managers.rotation.goals.Goal;
import net.minecraft.world.attribute.EnvironmentAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.commons.lang3.mutable.MutableObject;
import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.colors.Colors;
import net.aoba.managers.rotation.RotationMode;
import net.aoba.managers.rotation.goals.EasingFunction;
import net.aoba.managers.rotation.goals.Vec3dGoal;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.RangeSetting;
import net.aoba.settings.types.ShaderSetting;
import net.aoba.utils.types.Range;
import net.aoba.utils.BlockPlacement;
import net.aoba.utils.FindItemResult;
import net.aoba.utils.entity.DamageUtils;
import net.aoba.utils.entity.TargetPriority;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class AutoAnchor extends Module implements TickListener, Render3DListener {

	private final FloatSetting radius = FloatSetting.builder().id("autoanchor_radius").displayName("Radius")
			.description("Radius that the anchor will be placed / activated.").defaultValue(3.0f).minValue(1.0f)
			.maxValue(15.0f).step(0.1f).build();

	private final ShaderSetting blockColor = ShaderSetting.builder().id("autoanchor_color").displayName("Color")
			.description("The color of the placement position of respawn anchors.")
			.defaultValue(Shader.solid(Colors.Red)).build();

	private final RangeSetting chargeDelay = RangeSetting.builder().id("autoanchor_charge_delay_v2")
			.displayName("Charge Delay").description("Random delay in milliseconds between anchor activations (min, max).")
			.defaultValue(new Range(50f, 50f)).minValue(0f).maxValue(2000f).step(50f).build();

	private final RangeSetting placeDelay = RangeSetting.builder().id("autoanchor_place_delay_v2")
			.displayName("Place Delay").description("Random delay in milliseconds between placing anchors (min, max).")
			.defaultValue(new Range(50f, 100f)).minValue(0f).maxValue(2000f).step(50f).build();

	private final BooleanSetting autoPlace = BooleanSetting.builder().id("autoanchor_autoplace")
			.displayName("AutoPlace")
			.description("Automatically places the anchor near players within a radius from the player.")
			.defaultValue(true).build();

	private final BooleanSetting autoActivate = BooleanSetting.builder().id("autoanchor_auto_activate")
			.displayName("AutoActivate")
			.description(
					"Automatically charges and detonates anchors. If disabled, anchors are placed but left for manual activation.")
			.defaultValue(true).build();

	private final BooleanSetting autoSwitch = BooleanSetting.builder().id("autoanchor_auto_switch")
			.displayName("Auto Switch").description("Automatically switch to Respawn Anchor / Glowstone.")
			.defaultValue(true).build();

	private final BooleanSetting safeAnchor = BooleanSetting.builder().id("autoanchor_safe_anchor")
			.displayName("SafeAnchor").description("Places a block in front of the player to reduce damage.")
			.defaultValue(true).build();

	private final BooleanSetting antiSuicide = BooleanSetting.builder().id("autoanchor_anti_suicide")
			.displayName("AntiSuicide").description("Prevents activating anchors if it would result in player's death.")
			.defaultValue(true).build();

	private final FloatSetting minDamage = FloatSetting.builder().id("autoanchor_min_damage").displayName("Min Damage")
			.description("Minimum damage an anchor must deal to be placed or activated.").defaultValue(6f).minValue(0f)
			.maxValue(36f).step(0.5f).build();

	private final FloatSetting maxSelfDamage = FloatSetting.builder().id("autoanchor_max_self_damage")
			.displayName("Max Self Damage")
			.description("Maximum self-damage the player can take from a single anchor activation.").defaultValue(4f)
			.minValue(0f).maxValue(20f).step(0.5f).build();

	private final FloatSetting enemyRange = FloatSetting.builder().id("autoanchor_enemy_range")
			.displayName("Enemy Range").description("Maximum distance an enemy can be to be considered a target.")
			.defaultValue(12f).minValue(0f).maxValue(32f).step(1f).build();

	private final BooleanSetting ignoreWalls = BooleanSetting.builder().id("autoanchor_ignore_walls")
			.displayName("Ignore Walls").description("Ignore walls when targeting enemies.").defaultValue(true).build();

	private final EnumSetting<TargetPriority> targetPriority = EnumSetting.<TargetPriority>builder()
			.id("autoanchor_target_priority").displayName("Target Priority").description("Priority to target players.")
			.defaultValue(TargetPriority.CLOSEST).build();

	private final BooleanSetting targetAnimals = BooleanSetting.builder().id("autoanchor_target_mobs")
			.displayName("Target Mobs").description("Target mobs.").defaultValue(false).build();

	private final BooleanSetting targetPlayers = BooleanSetting.builder().id("autoanchor_target_players")
			.displayName("Target Players").description("Target Players.").defaultValue(true).build();

	private final EnumSetting<RotationMode> rotationMode = EnumSetting.<RotationMode>builder()
			.id("autoanchor_rotation_mode_v2").displayName("Rotation Mode")
			.description("Controls how the player's view rotates.").defaultValue(RotationMode.INSTANT).build();

	private final BooleanSetting useRaycast = BooleanSetting.builder().id("autoanchor_use_raycast").displayName("Use Raycast")
			.description(
					"Whether a raycast will be used to ensure that auto anchor is aiming at the target positions before placing/activating the anchor.")
			.defaultValue(true).build();

	private final BooleanSetting placeOnClick = BooleanSetting.builder().id("autoanchor_place_on_click")
			.displayName("Place On Click").description("Only place anchors while right-click is held.")
			.defaultValue(false).build();

	private final BooleanSetting activateOnClick = BooleanSetting.builder().id("autoanchor_activate_on_click")
			.displayName("Activate On Click").description("Only charge/detonate anchors while right-click is held.")
			.defaultValue(false).build();

	private final FloatSetting maxRotation = FloatSetting.builder().id("autoanchor_max_rotation")
			.displayName("Max Rotation").description("The max speed that Aimbot will rotate").defaultValue(10.0f)
			.minValue(1.0f).maxValue(360.0f).build();

	private final EnumSetting<EasingFunction> easingFunction = EnumSetting.<EasingFunction>builder()
			.id("autoanchor_easing").displayName("Easing")
			.description("Easing curve applied to the rotation speed as it approaches the target.")
			.defaultValue(EasingFunction.SineEaseInOut).build();

	private final FloatSetting yawRandomness = FloatSetting.builder().id("autoanchor_yaw_randomness")
			.displayName("Yaw Rotation Jitter").description("The randomness of the player's yaw").defaultValue(0.0f)
			.minValue(0.0f).maxValue(10.0f).step(0.1f).build();

	private final FloatSetting pitchRandomness = FloatSetting.builder().id("autoanchor_pitch_randomness")
			.displayName("Pitch Rotation Jitter").description("The randomness of the player's pitch").defaultValue(0.0f)
			.minValue(0.0f).maxValue(10.0f).step(0.1f).build();

	private final BooleanSetting fakeRotation = BooleanSetting.builder().id("autoanchor_fake_rotation")
			.displayName("Fake Rotation")
			.description("Spoofs the client's rotation so that the player appears rotated on the server")
			.defaultValue(false).build();

	private final BooleanSetting moveFix = BooleanSetting.builder().id("autoanchor_move_fix").displayName("Move Fix")
			.description("Corrects movement to match spoofed rotation by using the server yaw for velocity.")
			.defaultValue(false).build();

	private static final long BOX_DISPLAY_TIME_MS = 3000;

	private final BooleanSetting freeLook = BooleanSetting.builder().id("autoanchor_free_look").displayName("Free Look")
			.description("Aim silently: the server gets the aim, your camera and walking stay yours.")
			.defaultValue(true).build();

	private final BooleanSetting smartAnchor = BooleanSetting.builder().id("autoanchor_smart").displayName("Smart Anchor")
			.description("Opens with an anchor, then chains crystals while the target is still reeling. Needs crystals, and obsidian if there is none around.")
			.defaultValue(false).build();

	/** Ticks since our blast while chaining crystals, or -1. */
	private int chain = -1;
	private float blast;
	private boolean opening;

	/** Ticks to go before the next charge or placement. */
	private int chargeWait, placeWait;
	private Goal<?> aim;
	private final Map<BlockPos, Long> displayedBoxes = new HashMap<>();

	public AutoAnchor() {
		super("AutoAnchor");
		setCategory(Category.of("Combat"));
		setDescription("Automatically places and charges a respawn anchor.");

		addSetting(radius);
		addSetting(blockColor);
		addSetting(autoPlace);
		addSetting(autoActivate);
		addSetting(autoSwitch);
		addSetting(safeAnchor);
		addSetting(chargeDelay);
		addSetting(placeDelay);

		addSetting(antiSuicide);
		addSetting(minDamage);
		addSetting(maxSelfDamage);
		addSetting(enemyRange);
		addSetting(ignoreWalls);

		addSetting(targetPriority);
		addSetting(targetAnimals);
		addSetting(targetPlayers);

		addSetting(rotationMode);
		addSetting(useRaycast);
		addSetting(placeOnClick);
		addSetting(activateOnClick);
		addSetting(maxRotation);
		addSetting(easingFunction);
		addSetting(yawRandomness);
		addSetting(pitchRandomness);
		addSetting(fakeRotation);
		addSetting(moveFix);
		addSetting(freeLook);
		addSetting(smartAnchor);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().rotationManager.release(aim);
		if (chain >= 0)
			Aoba.getInstance().moduleManager.autocrystal.stopAiming();
		chain = -1;
		opening = false;
		CombatHand.giveBack();
	}

	/** The most one of our own blasts may take off us. */
	private double selfLimit() {
		AutoCPvP auto = Aoba.getInstance().moduleManager.autocpvp;
		if (auto.running())
			return auto.selfLimit();
		return antiSuicide.getValue() ? maxSelfDamage.getValue() : Double.MAX_VALUE;
	}

	private boolean smart() {
		AutoCPvP auto = Aoba.getInstance().moduleManager.autocpvp;
		return auto.running() ? auto.smartAnchor() : smartAnchor.getValue();
	}

	/** Has crystals wait for our next tick, so a new fight can open with an anchor. */
	void openNext() {
		opening = smart();
	}

	/** True while Smart Anchor is setting up its blast, so crystals hold back. */
	boolean opening() {
		return state.getValue() && opening;
	}

	/** Runs the crystal chain after a blast. False once the crystals stop landing. */
	private boolean chainCrystals() {
		AutoCrystal crystal = Aoba.getInstance().moduleManager.autocrystal;
		// An enabled AutoCrystal runs itself; we only need to stay out of its way.
		if (!crystal.state.getValue())
			crystal.follow(blast, chain == 0);
		chain++;
		if (!crystal.stalled())
			return true;
		crystal.stopAiming();
		CombatHand.release(crystal);
		return false;
	}

	private boolean hasCrystals() {
		FindItemResult crystals = find(Items.END_CRYSTAL);
		return MC.player.getOffhandItem().is(Items.END_CRYSTAL) || crystals.found() && crystals.isHotbar();
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		chargeWait = placeWait = 0;
		chain = -1;
		// Crystals may tick before we do, and the anchor goes first.
		opening = smart();
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (chargeWait > 0)
			chargeWait--;
		if (placeWait > 0)
			placeWait--;
		CombatHand.tick();
		opening = false;
		if (chain >= 0) {
			if (smart() && !CombatHand.busy() && chainCrystals()) {
				// Let go of our own aim; the crystals have theirs.
				Aoba.getInstance().rotationManager.release(aim);
				return;
			}
			chain = -1;
		}
		// Crystals that are getting nowhere don't keep the anchor waiting.
		AutoCrystal crystals = Aoba.getInstance().moduleManager.autocrystal;
		if (smart() && crystals.stalled())
			CombatHand.release(crystals);
		if (CombatHand.busy() || !CombatHand.free(this)) {
			Aoba.getInstance().rotationManager.release(aim);
			return;
		}

		// Where anchors work (the Nether) using one sets your spawn instead of exploding.
		if (MC.level.environmentAttributes().getValue(EnvironmentAttributes.RESPAWN_ANCHOR_WORKS,
				MC.player.blockPosition())) {
			Aoba.getInstance().rotationManager.release(aim);
			return;
		}

		// Get all targets within the radius
		double rangeSq = enemyRange.getValueSqr();
		List<LivingEntity> targets = new ArrayList<>();
		for (Entity entity : Aoba.getInstance().entityManager.getEntities()) {
			if (entity == MC.player)
				continue;

			if (!(entity instanceof LivingEntity living) || !living.isAlive())
				continue;

			if (MC.player.distanceToSqr(living) > rangeSq)
				continue;

			LivingEntity locked = Aoba.getInstance().moduleManager.autocpvp.target();
			if (locked != null && living != locked)
				continue;

			// Conditionally skip players.
			if (living instanceof Player playerEntity) {
				if (!targetPlayers.getValue() || playerEntity.isSpectator() || playerEntity.isCreative()
						|| Friends.is(playerEntity)) {
					continue;
				}
			} else {
				if (!targetAnimals.getValue()) {
					continue;
				}
			}
			targets.add(living);
		}

		// Do nothing if no targets are in range.
		if (targets.isEmpty()) {
			Aoba.getInstance().rotationManager.release(aim);
			return;
		}

		// Find a nearby anchor. If there is no anchor, try to place one.
		BlockPos anchor = usableAnchor(targets);
		if (anchor == null) {
			BlockPlacement chosenPlacement = pickPlacement(targets);
			boolean placeClickOk = !placeOnClick.getValue() || MC.options.keyUse.isDown();
			boolean canPlaceNow = autoPlace.getValue() && placeClickOk;

			if (canPlaceNow && chosenPlacement != null) {
				CombatHand.claim(this);
				opening = smart() && hasCrystals();
				if (placeWait == 0 && placeAnchor(chosenPlacement))
					placeWait = ticks(placeDelay);
			} else if (rotationMode.getValue() != RotationMode.NONE && chosenPlacement != null) {
				// Aim at the best location so that the player can place manually
				Vec3 clickVec = Vec3.atCenterOf(chosenPlacement.placementPos()).add(
						chosenPlacement.placementFace().getStepX() * 0.5,
						chosenPlacement.placementFace().getStepY() * 0.5,
						chosenPlacement.placementFace().getStepZ() * 0.5);
				aimAt(clickVec);
			} else {
				Aoba.getInstance().rotationManager.release(aim);
			}
			return;
		}

		// If auto-activation is disabled, rotate towards the closest anchor.
		if (!autoActivate.getValue()) {
			if (rotationMode.getValue() != RotationMode.NONE) {
				Direction clickFace = InteractionUtils.getClosestDirection(anchor);
				if (clickFace != null) {
					Vec3 hitPos = Vec3.atCenterOf(anchor).add(clickFace.getStepX() * 0.5, clickFace.getStepY() * 0.5,
							clickFace.getStepZ() * 0.5);
					aimAt(hitPos);
				} else {
					Aoba.getInstance().rotationManager.release(aim);
				}
			} else {
				Aoba.getInstance().rotationManager.release(aim);
			}
			return;
		}

		// Place a shield if we're about to detonate and the path isn't already
		// shielded.
		int charge = MC.level.getBlockState(anchor).getValue(RespawnAnchorBlock.CHARGE);
		// One charge already explodes as hard as four.
		boolean willDetonate = charge > 0;
		boolean placeClickOk = !placeOnClick.getValue() || MC.options.keyUse.isDown();
		if (willDetonate && safeAnchor.getValue() && !isShielded(anchor) && placeClickOk) {
			BlockPos shieldPos = findShieldPosition(anchor);
			if (shieldPos != null) {
				CombatHand.claim(this);
				opening = smart() && hasCrystals();
				if (placeWait == 0 && placeShield(shieldPos))
					placeWait = ticks(placeDelay);
				return;
			}
		}

		// Do not detonate if the detonation will cause the player to die.
		if (willDetonate) {
			double selfDamage = DamageUtils.anchorDamage(MC.player, Vec3.atCenterOf(anchor));
			if (selfDamage > selfLimit()) {
				Aoba.getInstance().rotationManager.release(aim);
				return;
			}
		}

		// Skip if the anchor is behind a wall.
		if (!ignoreWalls.getValue() && InteractionUtils.isBehindWall(anchor)) {
			Aoba.getInstance().rotationManager.release(aim);
			return;
		}

		// Click the anchor (server interprets it as charge or detonation depending on
		// charge state).
		boolean activateClickOk = !activateOnClick.getValue() || MC.options.keyUse.isDown();
		if (activateClickOk) {
			CombatHand.claim(this);
				opening = smart() && hasCrystals();
			if (chargeWait == 0) {
				// Work out what the blast does while the anchor is still there.
				float damage = 0;
				for (LivingEntity target : targets)
					damage = Math.max(damage, DamageUtils.anchorDamage(target, Vec3.atCenterOf(anchor)));
				if (chargeAnchor(anchor)) {
					chargeWait = ticks(chargeDelay);
					if (willDetonate && smart() && hasCrystals()) {
						chain = 0;
						blast = damage;
						opening = false;
						CombatHand.release(this);
						Aoba.getInstance().moduleManager.autocrystal.noteBlast(damage);
					}
				}
			}
		}
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}

	private void aimAt(Vec3 point) {
		AutoCPvP auto = Aoba.getInstance().moduleManager.autocpvp;
		boolean free = freeLook.getValue() || auto.running();
		RotationMode mode = auto.running() || free && rotationMode.getValue() == RotationMode.NONE ? RotationMode.INSTANT
				: rotationMode.getValue();
		Aoba.getInstance().rotationManager.setGoal(aim = Vec3dGoal.builder().goal(point).mode(mode)
				.maxRotation(maxRotation.getValue()).pitchRandomness(pitchRandomness.getValue())
				.yawRandomness(yawRandomness.getValue()).fakeRotation(free || fakeRotation.getValue())
				// With free look walking has to follow the camera, not the aim.
				.moveFix(!free && moveFix.getValue()).easingFunction(easingFunction.getValue()).build());
	}

	/**
	 * Attempts to place a new respawn anchor at the chosen placement.
	 *
	 * @param chosenPlacement Pre-computed placement to use.
	 * @return True if an anchor is placed, false otherwise.
	 */
	private boolean placeAnchor(BlockPlacement chosenPlacement) {
		// Find the Respawn Anchor item in the hotbar.
		FindItemResult result = find(Items.RESPAWN_ANCHOR);
		if (!result.found() || !result.isHotbar()) {
			Aoba.getInstance().rotationManager.release(aim);
			return false;
		}

		// Get the placement position in world space
		BlockPos placementPos = chosenPlacement.placementPos();
		Direction placementFace = chosenPlacement.placementFace();
		BlockPos targetPos = chosenPlacement.targetPos();

		Vec3 targetVec = Vec3.atCenterOf(placementPos).add(placementFace.getStepX() * 0.5,
				placementFace.getStepY() * 0.5, placementFace.getStepZ() * 0.5);

		aimAt(targetVec);

		// Check crosshair raycast if useRaycast enabled.
		BlockHitResult hit;
		if (useRaycast.getValue()) {
			hit = InteractionUtils.raycastBlock(placementPos, placementFace);
		} else
			hit = new BlockHitResult(targetVec, placementFace, placementPos, false);

		// Place block if raycast is valid.
		if (hit == null)
			return false;

		// Swap only after we've confirmed we'll actually click.
		if (autoSwitch.getValue())
			CombatHand.borrow(result.slot());

		SwingAnimation swingAnimation = MC.player.getMainHandItem().getInteractAnimation();
		InteractionResult useResult = MC.gameMode.useItemOn(MC.player, InteractionHand.MAIN_HAND, hit);
		if (useResult instanceof InteractionResult.Success success
				&& success.swingSource() == InteractionResult.SwingSource.PREDICTED)
			MC.player.swing(InteractionHand.MAIN_HAND, swingAnimation, false);

		displayedBoxes.put(targetPos, System.currentTimeMillis());
		return true;
	}

	/**
	 * Returns the best possible block placement for a respawn anchor based on the
	 * target priority and list of available targets.
	 * 
	 * @param targetsInRange List of available targets.
	 * @return Placement record containing placement information.
	 */
	private BlockPlacement pickPlacement(List<LivingEntity> targetsInRange) {
		BlockPlacement chosenPlacement = null;
		double chosenDamage = 0;
		double chosenDistanceSq = Double.MAX_VALUE;
		double chosenHealth = Double.MAX_VALUE;
		double minDamageRequired = minDamage.getValue();

		for (LivingEntity target : targetsInRange) {
			double distanceSquared = MC.player.distanceToSqr(target);

			// Find the optimal placement for a given target.
			Optional<BlockPlacement> candidate = findPlacement(target);
			if (candidate.isEmpty())
				continue;
			BlockPlacement placement = candidate.get();

			// Calculate the explosion damage and check if it deals the minimum allowable
			// damage. Check whether the explosion will also kill the player.
			Vec3 explosionPos = Vec3.atCenterOf(placement.targetPos());
			double damage = DamageUtils.anchorDamage(target, explosionPos, plannedCover(placement.targetPos()));
			if (damage < minDamageRequired)
				continue;

			// Get whether the placement is better than the previous.
			boolean isPlacementBetter;
			switch (targetPriority.getValue()) {
			case CLOSEST:
				isPlacementBetter = chosenPlacement == null || distanceSquared < chosenDistanceSq;
				break;
			case HIGHEST_DAMAGE:
				isPlacementBetter = chosenPlacement == null || damage > chosenDamage;
				break;
			case LOWEST_HEALTH:
				isPlacementBetter = chosenPlacement == null || target.getHealth() < chosenHealth;
				break;
			case MOST_HEALTH:
				isPlacementBetter = chosenPlacement == null || target.getHealth() > chosenHealth;
				break;
			default:
				isPlacementBetter = false;
				break;
			}

			if (isPlacementBetter) {
				chosenPlacement = placement;
				chosenDamage = damage;
				chosenDistanceSq = distanceSquared;
				chosenHealth = target.getHealth();
			}
		}

		return chosenPlacement;
	}

	/**
	 * Calculates whether an anchor placed at the anchorPos will cause any damage to
	 * the targets.
	 * 
	 * @param anchorPos The position to place the anchor.
	 * @param targets   List of the targets to calculate.
	 * @return True if it will do damage to any target, false otherwise.
	 */
	private boolean willDamageAnyTarget(BlockPos anchorPos, List<LivingEntity> targets) {
		Vec3 explosionPos = Vec3.atCenterOf(anchorPos);
		double minDamageRequired = minDamage.getValue();
		for (LivingEntity target : targets) {
			if (DamageUtils.anchorDamage(target, explosionPos) >= minDamageRequired)
				return true;
		}
		return false;
	}

	/**
	 * Finds the best respawn anchor placement for a given target to maximize dmg.
	 * 
	 * @param target Target to place anchor next to.
	 * @return Returns the optimal block placement if one exists.
	 */
	private Optional<BlockPlacement> findPlacement(LivingEntity target) {
		BlockPos playerBlockPos = MC.player.blockPosition();
		Vec3 playerPos = MC.player.position();
		BlockPos targetBlockPos = target.blockPosition();

		double radiusSqr = radius.getValueSqr();
		double maxDamage = 0;
		double minDistance = Double.MAX_VALUE;

		// Scan each block in the radius.
		BlockPlacement best = null;
		int blockScanExtent = (int) Math.ceil(radius.getValue());
		for (int x = -blockScanExtent; x <= blockScanExtent; x++) {
			for (int y = -blockScanExtent; y <= blockScanExtent; y++) {
				for (int z = -blockScanExtent; z <= blockScanExtent; z++) {

					// Skip if the distance is too far.
					BlockPos anchorPos = playerBlockPos.offset(x, y, z);
					if (Vec3.atCenterOf(anchorPos).distanceToSqr(playerPos) > radiusSqr)
						continue;

					// Skip if can't be replaced.
					if (!MC.level.getBlockState(anchorPos).canBeReplaced())
						continue;

					// Check whether it is obstructed.
					AABB anchorBox = new AABB(anchorPos);
					boolean obstructed = false;
					for (Entity other : MC.level.getEntities((Entity) null, anchorBox)) {
						if (other.blocksBuilding) {
							obstructed = true;
							break;
						}
					}
					if (obstructed)
						continue;

					// Find the face to place on.
					BlockPos placementBlockPos = null;
					Direction placementFace = null;
					for (Direction d : Direction.values()) {
						BlockPos neighbor = anchorPos.relative(d);
						if (!MC.level.getBlockState(neighbor).isSolid()
								|| !InteractionUtils.isFacingPlayer(neighbor, d.getOpposite())
								|| useRaycast.getValue() && !(InteractionUtils.canSee(neighbor, d.getOpposite())
										&& InteractionUtils.inReach(neighbor, d.getOpposite())))
							continue;
						if (d == Direction.DOWN) {
							placementBlockPos = neighbor;
							placementFace = Direction.UP;
							break;
						}
						if (placementBlockPos == null) {
							placementBlockPos = neighbor;
							placementFace = d.getOpposite();
						}
					}
					if (placementBlockPos == null)
						continue;

					// Skip if the support block has no reachable face (wall in the way).
					if (!ignoreWalls.getValue() && InteractionUtils.isBehindWall(placementBlockPos))
						continue;

					Vec3 eye = MC.player.getEyePosition();
					double reach = MC.player.blockInteractionRange();
					if (new AABB(placementBlockPos).distanceToSqr(eye) > reach * reach)
						continue;

					// Calculate the explosion damage of the position. Spots that would hurt us too
					// much are out, so the best of the safe ones wins.
					Vec3 explosionPos = Vec3.atCenterOf(anchorPos);
					BlockPos cover = plannedCover(anchorPos);
					if (DamageUtils.anchorDamage(MC.player, explosionPos, cover) > selfLimit())
						continue;
					double explosionDmg = DamageUtils.anchorDamage(target, explosionPos, cover);
					double distance = targetBlockPos.distSqr(anchorPos);

					if (explosionDmg > maxDamage || (explosionDmg == maxDamage && distance < minDistance)) {
						maxDamage = explosionDmg;
						minDistance = distance;
						best = new BlockPlacement(anchorPos, placementBlockPos, placementFace);
					}
				}
			}
		}

		return Optional.ofNullable(best);
	}

	/**
	 * The nearest anchor in reach that we can click and that would hurt a target. Others are left
	 * alone and a new one is placed. With AutoActivate off any anchor will do.
	 */
	private BlockPos usableAnchor(List<LivingEntity> targets) {
		BlockPos nearest = null;
		double nearestDistance = radius.getValueSqr();
		int extent = (int) Math.ceil(radius.getValue());
		BlockPos center = MC.player.blockPosition();
		for (BlockPos found : BlockPos.betweenClosed(center.offset(-extent, -extent, -extent),
				center.offset(extent, extent, extent))) {
			double distance = Vec3.atCenterOf(found).distanceToSqr(MC.player.position());
			if (distance > nearestDistance || !MC.level.getBlockState(found).is(Blocks.RESPAWN_ANCHOR))
				continue;
			BlockPos pos = found.immutable();
			if (autoActivate.getValue()
					&& (InteractionUtils.getClosestDirection(pos) == null || !willDamageAnyTarget(pos, targets)))
				continue;
			// One we would refuse to set off must not hold everything else up.
			if (autoActivate.getValue() && DamageUtils.anchorDamage(MC.player, Vec3.atCenterOf(pos),
					plannedCover(pos)) > selfLimit())
				continue;
			nearest = pos;
			nearestDistance = distance;
		}
		return nearest;
	}

	/** Where SafeAnchor will put its block for an anchor here, or null. */
	private BlockPos plannedCover(BlockPos anchorPos) {
		if (!safeAnchor.getValue() || isShielded(anchorPos))
			return null;
		FindItemResult glowstone = find(Items.GLOWSTONE);
		// One to charge with and one to hide behind.
		if (!glowstone.found() || !glowstone.isHotbar())
			return null;
		return findShieldPosition(anchorPos);
	}

	/** The game runs in ticks of 50 ms. */
	private static int ticks(RangeSetting delay) {
		return Math.round(delay.randomValue() / 50f);
	}

	/**
	 * Attempts to charge an anchor at a given position.
	 * 
	 * @param anchorPos Position of the respawn anchor.
	 * @return True if the anchor was charged, false otherwise.
	 */
	private boolean chargeAnchor(BlockPos anchorPos) {
		// Get nearest face.
		Direction clickFace = InteractionUtils.getClosestDirection(anchorPos);
		if (clickFace == null) {
			Aoba.getInstance().rotationManager.release(aim);
			return false;
		}

		// Rotate towards the face.
		Vec3 hitPos = Vec3.atCenterOf(anchorPos).add(clickFace.getStepX() * 0.5, clickFace.getStepY() * 0.5,
				clickFace.getStepZ() * 0.5);

		aimAt(hitPos);

		// An empty anchor needs glowstone. A charged one is set off with anything else.
		boolean charged = MC.level.getBlockState(anchorPos).getValue(RespawnAnchorBlock.CHARGE) > 0;
		int slot = -1;
		if (charged) {
			for (int i = 0; i < 9 && slot < 0; i++)
				if (!MC.player.getInventory().getItem(i).is(Items.GLOWSTONE))
					slot = i;
		} else {
			FindItemResult glowstone = find(Items.GLOWSTONE);
			if (glowstone.found() && glowstone.isHotbar())
				slot = glowstone.slot();
		}
		if (slot < 0) {
			Aoba.getInstance().rotationManager.release(aim);
			return false;
		}

		// Check for crosshair raycast if useRaycast enabled.
		BlockHitResult hit;
		if (useRaycast.getValue()) {
			hit = InteractionUtils.raycastBlock(anchorPos);
		} else
			hit = new BlockHitResult(hitPos, clickFace, anchorPos, false);

		// Place block if raycast is valid.
		if (hit == null)
			return false;

		// Swap only after we've confirmed we'll actually click.
		if (autoSwitch.getValue())
			CombatHand.borrow(slot);

		SwingAnimation swingAnimation = MC.player.getMainHandItem().getInteractAnimation();
		InteractionResult useResult = MC.gameMode.useItemOn(MC.player, InteractionHand.MAIN_HAND, hit);
		if (useResult instanceof InteractionResult.Success success
				&& success.swingSource() == InteractionResult.SwingSource.PREDICTED)
			MC.player.swing(InteractionHand.MAIN_HAND, swingAnimation, false);
		return true;
	}

	/**
	 * Attempts to find the best position to place a shield.
	 * 
	 * @param anchorPos Position of the anchor to shield.
	 * @return Best placement position of the shield.
	 */
	private BlockPos findShieldPosition(BlockPos anchorPos) {
		Vec3 from = MC.player.getBoundingBox().getCenter();
		Vec3 to = Vec3.atCenterOf(anchorPos);
		AABB playerBox = MC.player.getBoundingBox();

		MutableObject<BlockPos> best = new MutableObject<BlockPos>();
		BlockGetter.traverseBlocks(from, to, anchorPos, (anchor, pos) -> {
			if (pos.equals(anchor))
				return Boolean.TRUE;
			if (playerBox.intersects(new AABB(pos)))
				return null;
			if (!hasPlaceableFace(pos) || !MC.level.getBlockState(pos).canBeReplaced()
					|| !MC.level.getEntities((Entity) null, new AABB(pos)).isEmpty())
				return null;
			best.setValue(pos.immutable());
			return null;
		}, _ -> null);

		return best.get();
	}

	/**
	 * Returns whether the block has a place-able face. Skips respawn anchors to
	 * prevent blowing them up by accident.
	 * 
	 * @param pos Position to check.
	 * @return True if the block has a place-able face, false otherwise.
	 */
	private boolean hasPlaceableFace(BlockPos pos) {
		for (Direction d : Direction.values()) {
			BlockPos neighbor = pos.relative(d);
			BlockState neighborState = MC.level.getBlockState(neighbor);

			if (neighborState.is(Blocks.RESPAWN_ANCHOR))
				continue;

			if (neighborState.isSolid() && InteractionUtils.isFacingPlayer(neighbor, d.getOpposite())
					&& (!useRaycast.getValue() || InteractionUtils.canSee(neighbor, d.getOpposite())))
				return true;
		}
		return false;
	}

	/**
	 * Gets whether the player is shielded from an anchor explosion at a position.
	 * 
	 * @param anchorPos Position of the anchor.
	 * @return True if the player has a block between them and the anchor, false
	 *         otherwise.
	 */
	private boolean isShielded(BlockPos anchorPos) {
		Vec3 from = MC.player.getBoundingBox().getCenter();
		Vec3 to = Vec3.atCenterOf(anchorPos);
		AABB playerAABB = MC.player.getBoundingBox();

		MutableObject<Boolean> shielded = new MutableObject<Boolean>(Boolean.FALSE);
		BlockGetter.traverseBlocks(from, to, anchorPos, (anchor, pos) -> {
			if (pos.equals(anchor))
				return Boolean.TRUE;

			if (playerAABB.intersects(new AABB(pos)))
				return null;

			if (!MC.level.getBlockState(pos).canBeReplaced()) {
				shielded.setValue(Boolean.TRUE);
				return Boolean.TRUE;
			}
			return null;
		}, _ -> null);

		return shielded.get();
	}

	/**
	 * Attempts to place a shield at a given position.
	 * 
	 * @param shieldPos Position to place the shield.
	 * @return True if the shield was placed, false otherwise.
	 */
	private boolean placeShield(BlockPos shieldPos) {
		// Find ideal placement position and face.
		Direction placementFace = null;
		BlockPos placementPos = null;
		for (Direction d : Direction.values()) {
			BlockPos neighbor = shieldPos.relative(d);
			BlockState neighborState = MC.level.getBlockState(neighbor);
			if (neighborState.is(Blocks.RESPAWN_ANCHOR))
				continue;
			if (!neighborState.isSolid() || !InteractionUtils.isFacingPlayer(neighbor, d.getOpposite())
					|| useRaycast.getValue() && !InteractionUtils.canSee(neighbor, d.getOpposite()))
				continue;
			if (d == Direction.DOWN) {
				placementPos = neighbor;
				placementFace = Direction.UP;
				break;
			}
			if (placementPos == null) {
				placementPos = neighbor;
				placementFace = d.getOpposite();
			}
		}
		if (placementPos == null)
			return false;

		// Rotate towards the position to place.
		Vec3 clickVec = Vec3.atCenterOf(placementPos).add(placementFace.getStepX() * 0.5,
				placementFace.getStepY() * 0.5, placementFace.getStepZ() * 0.5);

		aimAt(clickVec);

		// Find glowstone in the hotbar.
		FindItemResult glowstone = find(Items.GLOWSTONE);
		if (!glowstone.found() || !glowstone.isHotbar()) {
			Aoba.getInstance().rotationManager.release(aim);
			return false;
		}

		// Check for crosshair raycast if useRaycast enabled.
		BlockHitResult hit;
		if (useRaycast.getValue()) {
			hit = InteractionUtils.raycastBlock(placementPos, placementFace);
		} else
			hit = new BlockHitResult(clickVec, placementFace, placementPos, false);

		// Place block if raycast is valid.
		if (hit == null)
			return false;

		// Swap only after we've confirmed we'll actually click.
		if (autoSwitch.getValue())
			CombatHand.borrow(glowstone.slot());

		SwingAnimation swingAnimation = MC.player.getMainHandItem().getInteractAnimation();
		InteractionResult useResult = MC.gameMode.useItemOn(MC.player, InteractionHand.MAIN_HAND, hit);
		if (useResult instanceof InteractionResult.Success success
				&& success.swingSource() == InteractionResult.SwingSource.PREDICTED)
			MC.player.swing(InteractionHand.MAIN_HAND, swingAnimation, false);
		displayedBoxes.put(shieldPos, System.currentTimeMillis());
		return true;
	}

	@Override
	public void onRender(Render3DEvent event) {
		long currentTime = System.currentTimeMillis();
		displayedBoxes.entrySet().removeIf(entry -> currentTime - entry.getValue() >= BOX_DISPLAY_TIME_MS);
		for (Map.Entry<BlockPos, Long> entry : displayedBoxes.entrySet()) {
			event.getRenderer().drawBox(new AABB(entry.getKey()), blockColor.getValue(), 1.0f);
		}
	}
}