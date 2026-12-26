/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.combat;

import net.aoba.utils.player.CombatHand;
import net.aoba.managers.rotation.goals.Goal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.colors.Color;
import net.aoba.managers.rotation.RotationMode;
import net.aoba.managers.rotation.goals.EasingFunction;
import net.aoba.managers.rotation.goals.Vec3dGoal;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.ShaderSetting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.RangeSetting;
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
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

public class AutoCrystal extends Module implements TickListener, Render3DListener {
	private final FloatSetting radius = FloatSetting.builder().id("autocrystal_radius").displayName("Radius")
			.description("Radius, in blocks, that you can place/attack a crystal.").defaultValue(5f).minValue(1f)
			.maxValue(15f).step(1f).build();

	private final FloatSetting placeRadius = FloatSetting.builder().id("autocrystal_place_radius")
			.displayName("Place Radius").description("Radius, in blocks, that you can place/attack a crystal.")
			.defaultValue(5f).minValue(1f).maxValue(15f).step(1f).build();

	private final RangeSetting attackDelay = RangeSetting.builder().id("autocrystal_attack_delay_v2")
			.displayName("Attack Delay").description("Random delay in milliseconds between attacks (min, max).")
			.defaultValue(new Range(0f, 50f)).minValue(0f).maxValue(2000f).step(50f).build();

	private final BooleanSetting autoSwitch = BooleanSetting.builder().id("autocrystal_auto_switch")
			.displayName("Auto Switch").description("Automatically switch to End Crystal.").defaultValue(true).build();

	private final RangeSetting placeDelay = RangeSetting.builder().id("autocrystal_place_delay_v2")
			.displayName("Place Delay").description("Random delay in milliseconds between placing crystals (min, max).")
			.defaultValue(new Range(50f, 100f)).minValue(0f).maxValue(2000f).step(50f).build();

	private final BooleanSetting multiPlace = BooleanSetting.builder().id("autocrystal_multi_place")
			.displayName("MultiPlace").description("Allows placing multiple crystals simultaneously.")
			.defaultValue(false).build();

	private final BooleanSetting antiSuicide = BooleanSetting.builder().id("autocrystal_anti_suicide")
			.displayName("AntiSuicide").description("Prevents attacking crystals if it would result in player's death.")
			.defaultValue(true).build();

	private final FloatSetting minDamage = FloatSetting.builder().id("autocrystal_min_damage").displayName("Min Damage")
			.description("Minimum damage a crystal must deal to be placed or attacked.").defaultValue(6f).minValue(0f)
			.maxValue(36f).step(0.5f).build();

	private final BooleanSetting ignoreWalls = BooleanSetting.builder().id("autocrystal_ignore_walls")
			.displayName("Ignore Walls").description("Ignore walls when targeting enemies.").defaultValue(true).build();

	private final EnumSetting<TargetPriority> targetPriority = EnumSetting.<TargetPriority>builder()
			.id("autocrystal_target_priority").displayName("Target Priority").description("Priority to target players.")
			.defaultValue(TargetPriority.CLOSEST).build();

	private final EnumSetting<RotationMode> rotationMode = EnumSetting.<RotationMode>builder()
			.id("autocrystal_rotation_mode_v2").displayName("Rotation Mode")
			.description("Controls how the player's view rotates.").defaultValue(RotationMode.INSTANT).build();

	private final BooleanSetting useRaycast = BooleanSetting.builder().id("autocrystal_use_raycast").displayName("Use Raycast")
			.description(
					"Whether a raycast will be used to ensure that the player is aiming at the crystal before attacking it.")
			.defaultValue(true).build();

	private final BooleanSetting attackOnClick = BooleanSetting.builder().id("autocrystal_attack_on_click")
			.displayName("Attack On Click").description("Only attack crystals while left-click is held.")
			.defaultValue(false).build();

	private final BooleanSetting placeOnClick = BooleanSetting.builder().id("autocrystal_place_on_click")
			.displayName("Place On Click").description("Only place crystals while right-click is held.")
			.defaultValue(false).build();

	private final FloatSetting maxRotation = FloatSetting.builder().id("autocrystal_max_rotation")
			.displayName("Max Rotation").description("The max speed that Aimbot will rotate").defaultValue(10.0f)
			.minValue(1.0f).maxValue(360.0f).build();

	private final EnumSetting<EasingFunction> easingFunction = EnumSetting.<EasingFunction>builder()
			.id("autocrystal_easing").displayName("Easing")
			.description("Easing curve applied to the rotation speed as it approaches the target.")
			.defaultValue(EasingFunction.SineEaseInOut).build();

	private final FloatSetting yawRandomness = FloatSetting.builder().id("autocrystal_yaw_randomness")
			.displayName("Yaw Rotation Jitter").description("The randomness of the player's yaw").defaultValue(0.0f)
			.minValue(0.0f).maxValue(10.0f).step(0.1f).build();

	private final FloatSetting pitchRandomness = FloatSetting.builder().id("autocrystal_pitch_randomness")
			.displayName("Pitch Rotation Jitter").description("The randomness of the player's pitch").defaultValue(0.0f)
			.minValue(0.0f).maxValue(10.0f).step(0.1f).build();

	private final BooleanSetting fakeRotation = BooleanSetting.builder().id("autocrystal_fake_rotation")
			.displayName("Fake Rotation")
			.description("Spoofs the client's rotation so that the player appears rotated on the server")
			.defaultValue(false).build();

	private final BooleanSetting moveFix = BooleanSetting.builder().id("autocrystal_move_fix").displayName("Move Fix")
			.description("Corrects movement to match spoofed rotation by using the server yaw for velocity.")
			.defaultValue(false).build();

	private final FloatSetting maxSelfDamage = FloatSetting.builder().id("autocrystal_max_self_damage")
			.displayName("Max Self Damage")
			.description("Maximum self-damage the player can take from a single crystal.").defaultValue(4f).minValue(0f)
			.maxValue(20f).step(0.5f).build();

	private final FloatSetting enemyRange = FloatSetting.builder().id("autocrystal_enemy_range")
			.displayName("Enemy Range").description("Maximum distance an enemy can be to be considered a target.")
			.defaultValue(12f).minValue(0f).maxValue(32f).step(1f).build();

	private final ShaderSetting color = ShaderSetting.builder().id("autocrystal_color").displayName("Color")
			.description("Color").defaultValue(Shader.solid(new Color(0, 1f, 1f))).build();

	private static final long BOX_DISPLAY_TIME_MS = 3000;

	private final BooleanSetting placeObsidian = BooleanSetting.builder().id("autocrystal_place_obsidian")
			.displayName("Place Obsidian").description("Puts down obsidian from the hotbar when there is none to use.")
			.defaultValue(true).build();

	private final BooleanSetting freeLook = BooleanSetting.builder().id("autocrystal_free_look").displayName("Free Look")
			.description("Aim silently: the server gets the aim, your camera and walking stay yours.")
			.defaultValue(true).build();

	private final BooleanSetting dTap = BooleanSetting.builder().id("autocrystal_dtap").displayName("D-Tap")
			.description("Knocks a target up with your sword first, then times two crystals onto them while they take more damage than you.")
			.defaultValue(false).build();

	/** How long one d-tap may take, and the rest between two. */
	private static final int DTAP_TICKS = 30, DTAP_REST = 20;
	/** Sword hits are weak, so any crystal above this gets through their immunity. */
	private static final double SWORD_HIT = 5;

	private int dtapTicks = -1, dtapRest, dtapBlasts;
	private LivingEntity dtapTarget;
	/** Damage of the last thing that hit the target, which the next one has to beat while they're immune. */
	private double lastHit;
	private boolean worked;
	private int comboTicks, actedAt = -1000;
	/** Longer than a target's immunity, so holding a crystal for it isn't a stall. */
	private static final int STALL = 14;
	/** Set while another module is chaining crystals after its own blast. */
	private boolean followUp;

	/** Ticks to go before the next hit or placement. */
	private int attackWait, placeWait;
	/** Crystals already hit, by id, so none is hit twice while the server removes it. */
	private final Map<Integer, Integer> attacked = new HashMap<>();
	/** Where the last crystal was put, until it shows up. */
	private BlockPos pending;
	private int pendingTicks;
	private Goal<?> aim;
	private final Map<BlockPos, Long> displayedBoxes = new HashMap<>();

	public AutoCrystal() {
		super("AutoCrystal");

		setCategory(Category.of("Combat"));
		setDescription("Attacks anything within your personal space with a End Crystal.");

		addSetting(ignoreWalls);
		addSetting(radius);
		addSetting(placeRadius);
		addSetting(attackDelay);
		addSetting(autoSwitch);
		addSetting(placeDelay);
		addSetting(multiPlace);
		addSetting(antiSuicide);
		addSetting(minDamage);
		addSetting(maxSelfDamage);
		addSetting(enemyRange);
		addSetting(targetPriority);
		addSetting(rotationMode);
		addSetting(useRaycast);
		addSetting(attackOnClick);
		addSetting(placeOnClick);
		addSetting(maxRotation);
		addSetting(easingFunction);
		addSetting(yawRandomness);
		addSetting(pitchRandomness);
		addSetting(fakeRotation);
		addSetting(moveFix);
		addSetting(placeObsidian);
		addSetting(freeLook);
		addSetting(dTap);
		addSetting(color);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().rotationManager.release(aim);
		CombatHand.giveBack();
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		attackWait = placeWait = pendingTicks = 0;
		attacked.clear();
		dtapTicks = -1;
		dtapRest = 0;
	}

	@Override
	public void onToggle() {

	}

	@Override
	public void onTick(TickEvent.Pre event) {
		AutoAnchor anchor = Aoba.getInstance().moduleManager.autoanchor;
		// Smart Anchor goes first: wait while it is setting up its blast.
		if (anchor.opening()) {
			Aoba.getInstance().rotationManager.release(aim);
			return;
		}
		step();
	}

	/** True when nothing has actually been hit or placed for a while, whatever we are trying. */
	boolean stalled() {
		int since = MC.player.tickCount - actedAt;
		return since < 0 || since > STALL;
	}

	/** One tick of the chain for a module that has just blown something up. False if there is nothing to do. */
	boolean follow(float blastDamage, boolean begin) {
		if (begin) {
			actedAt = MC.player.tickCount;
			lastHit = blastDamage;
			attackWait = placeWait = 0;
		}
		followUp = true;
		boolean worked = step();
		followUp = false;
		return worked;
	}

	/** Another blast just hit them; time the next crystal around it. */
	void noteBlast(float damage) {
		lastHit = damage;
		actedAt = MC.player.tickCount;
		if (state.getValue()) {
			comboTicks = 10;
			attackWait = placeWait = 0;
		}
	}

	void stopAiming() {
		Aoba.getInstance().rotationManager.release(aim);
	}

	private boolean step() {
		if (attackWait > 0)
			attackWait--;
		if (placeWait > 0)
			placeWait--;
		int now = MC.player.tickCount;
		attacked.values().removeIf(at -> now - at > 10 || now < at);
		if (pendingTicks > 0)
			pendingTicks = crystalAt(pending) ? 0 : pendingTicks - 1;

		CombatHand.tick();
		if (dtapRest > 0)
			dtapRest--;
		if (comboTicks > 0)
			comboTicks--;
		if (CombatHand.busy() || !CombatHand.free(this)) {
			Aoba.getInstance().rotationManager.release(aim);
			return false;
		}
		if (dTapping() && tickDTap())
			return true;

		// Find a target to attack first before finding a place target.
		EndCrystal attackTarget = pickAttackTarget();
		BlockPlacement placeTarget = null;
		boolean base = false;
		if (attackTarget == null && pendingTicks == 0 && crystalHand() != null) {
			placeTarget = pickPlaceTarget();
			if ((placeTarget == null || dtapTicks >= 0) && placeObsidian.getValue()) {
				BlockPlacement fresh = pickBaseTarget();
				// Mid d-tap a new, higher block often beats the floor.
				if (fresh != null && (placeTarget == null
						|| spotScore(fresh.placementPos()) > spotScore(placeTarget.placementPos()) + 1)) {
					placeTarget = fresh;
					base = true;
				}
			}
		}

		// Rotate towards either attack target or placement.
		Vec3 rotationGoal = null;
		if (attackTarget != null) {
			// The nearest part of the crystal: its middle can be out of reach when its side isn't.
			AABB box = attackTarget.getBoundingBox().deflate(0.1);
			Vec3 eye = MC.player.getEyePosition();
			rotationGoal = new Vec3(Math.clamp(eye.x, box.minX, box.maxX), Math.clamp(eye.y, box.minY, box.maxY),
					Math.clamp(eye.z, box.minZ, box.maxZ));
		} else if (placeTarget != null) {
			Direction face = placeTarget.placementFace();
			rotationGoal = Vec3.atCenterOf(placeTarget.placementPos()).add(face.getStepX() * 0.5, face.getStepY() * 0.5,
					face.getStepZ() * 0.5);
		}

		// Set rotation goal.
		if (rotationGoal != null) {
			aimAt(rotationGoal);
		} else {
			Aoba.getInstance().rotationManager.release(aim);
		}

		// Attack the crystal if one is in range and the cooldown has elapsed.
		boolean canAttack = !attackOnClick.getValue() || MC.options.keyAttack.isDown();
		if (canAttack && attackTarget != null) {
			CombatHand.claim(this);
			// In a combo, a crystal set off inside their immunity is a wasted crystal.
			if ((followUp || comboTicks > 0 || dtapTicks >= 0) && !getsThrough(attackTarget.position()))
				return true;
			if (attackWait == 0 && attackCrystal(attackTarget)) {
				attackWait = ticks(attackDelay);
				actedAt = now;
				attacked.put(attackTarget.getId(), now);
				CombatHand.keep();
				lastHit = bestDamage(attackTarget.position());
				if (dtapTicks >= 0)
					dtapBlasts++;
			}
			return true;
		}

		// Otherwise, place a new crystal if there's a valid spot and the cooldown has
		// elapsed.
		boolean canPlace = !placeOnClick.getValue() || MC.options.keyUse.isDown();
		if (canPlace && placeTarget != null) {
			CombatHand.claim(this);
			if (placeWait > 0)
				return true;
			if (base) {
				if (placeBase(placeTarget)) {
					placeWait = ticks(placeDelay);
					actedAt = now;
				}
			} else if (placeCrystal(placeTarget)) {
				actedAt = now;
				placeWait = ticks(placeDelay);
				pending = placeTarget.placementPos();
				pendingTicks = 10;
			}
			return true;
		}
		return attackTarget != null || pendingTicks > 0;
	}

	/** The most one of our own blasts may take off us. */
	private double selfLimit() {
		AutoCPvP auto = Aoba.getInstance().moduleManager.autocpvp;
		if (auto.running())
			return auto.selfLimit();
		return antiSuicide.getValue() ? maxSelfDamage.getValue() : Double.MAX_VALUE;
	}

	private boolean freeLooking() {
		return freeLook.getValue() || Aoba.getInstance().moduleManager.autocpvp.running();
	}

	private boolean dTapping() {
		AutoCPvP auto = Aoba.getInstance().moduleManager.autocpvp;
		return auto.running() ? auto.dTap() : dTap.getValue();
	}

	private RotationMode mode() {
		if (Aoba.getInstance().moduleManager.autocpvp.running())
			return RotationMode.INSTANT;
		return freeLooking() && rotationMode.getValue() == RotationMode.NONE ? RotationMode.INSTANT : rotationMode.getValue();
	}

	private void aimAt(Vec3 point) {
		boolean free = freeLooking();
		Aoba.getInstance().rotationManager.setGoal(aim = Vec3dGoal.builder().goal(point).mode(mode())
				.maxRotation(maxRotation.getValue()).pitchRandomness(pitchRandomness.getValue())
				.yawRandomness(yawRandomness.getValue()).fakeRotation(free || fakeRotation.getValue())
				// With free look walking has to follow the camera, not the aim.
				.moveFix(!free && moveFix.getValue()).easingFunction(easingFunction.getValue()).build());
	}

	/** The enemy the combo is aimed at: the nearest one. */
	private Player nearestEnemy() {
		Player nearest = null;
		for (Player player : MC.level.players())
			if (isEnemy(player) && (nearest == null || MC.player.distanceToSqr(player) < MC.player.distanceToSqr(nearest)))
				nearest = player;
		return nearest;
	}

	private double bestDamage(Vec3 explosion) {
		Player enemy = nearestEnemy();
		return enemy == null ? 0 : DamageUtils.crystalDamage(enemy, explosion);
	}

	/** Whether a blast here would do anything: they're out of immunity, or it beats what hit them. */
	private boolean getsThrough(Vec3 explosion) {
		Player enemy = nearestEnemy();
		return enemy == null || enemy.hurtTime <= 1 || bestDamage(explosion) > lastHit + 1;
	}

	/** Starts and ends a d-tap. True while it is busy with the opening sword hit. */
	private boolean tickDTap() {
		if (dtapTicks >= 0) {
			dtapTicks++;
			boolean landed = dtapTicks > 8 && dtapTarget.onGround() && dtapTarget.hurtTime == 0;
			if (dtapBlasts >= 2 || dtapTicks > DTAP_TICKS || landed || !dtapTarget.isAlive()) {
				dtapTicks = -1;
				dtapRest = DTAP_REST;
			}
			return false;
		}

		Player target = nearestEnemy();
		if (target == null || dtapRest > 0 || !target.onGround() || target.hurtTime > 0 || crystalHand() == null)
			return false;
		int sword = knockbackSword();
		double reach = MC.player.entityInteractionRange();
		// A weak swing barely moves them, so keep crystaling until the sword is charged.
		if (sword < 0 || target.getBoundingBox().distanceToSqr(MC.player.getEyePosition()) > reach * reach
				|| !charged(sword)
				// No point knocking them up if no crystal may follow.
				|| pickPlaceTarget() == null && (!placeObsidian.getValue() || pickBaseTarget() == null))
			return false;

		CombatHand.claim(this);
		aimAt(target.getBoundingBox().getCenter());
		if (InteractionUtils.raycastEntity(target, reach) == null)
			return true;
		// Swap and swing in one tick: swapping earlier would restart the charge.
		CombatHand.borrow(sword);
		InteractionUtils.attack(target);
		dtapTarget = target;
		dtapTicks = 0;
		dtapBlasts = 0;
		lastHit = SWORD_HIT;
		attackWait = placeWait = 0;
		return true;
	}

	/** Whether the sword in this slot would swing at full strength right now. */
	private boolean charged(int slot) {
		int held = MC.player.getInventory().getSelectedSlot();
		MC.player.getInventory().setSelectedSlot(slot);
		float charge = MC.player.getAttackStrengthScale(0.5f);
		MC.player.getInventory().setSelectedSlot(held);
		return charge >= 0.9f;
	}

	/** A sword in the hotbar, preferring one with Knockback. */
	private int knockbackSword() {
		int plain = -1;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = MC.player.getInventory().getItem(i);
			if (!stack.is(ItemTags.SWORDS))
				continue;
			for (var entry : stack.getEnchantments().entrySet())
				if (entry.getKey().is(Enchantments.KNOCKBACK))
					return i;
			if (plain < 0)
				plain = i;
		}
		return plain;
	}

	/** Damage to the target, looking a couple of ticks ahead while a d-tap has them in the air. */
	private double damageTo(Player player, Vec3 explosion) {
		return damageTo(player, explosion, null);
	}

	private double damageTo(Player player, Vec3 explosion, BlockPos cover) {
		Vec3 ahead = dtapTicks < 0 || player != dtapTarget ? Vec3.ZERO
				: new Vec3(player.getX() - player.xo, player.getY() - player.yo, player.getZ() - player.zo).scale(2);
		return DamageUtils.crystalDamage(player, explosion, ahead, cover);
	}

	/** The game runs in ticks of 50 ms. */
	private static int ticks(RangeSetting delay) {
		return Math.round(delay.randomValue() / 50f);
	}

	private boolean crystalAt(BlockPos base) {
		return !MC.level.getEntitiesOfClass(EndCrystal.class, new AABB(base.above())).isEmpty();
	}

	/** The hand a crystal can be placed from, or null if there is none to place. */
	private InteractionHand crystalHand() {
		if (MC.player.getOffhandItem().is(Items.END_CRYSTAL))
			return InteractionHand.OFF_HAND;
		FindItemResult result = find(Items.END_CRYSTAL);
		if (!result.found() || !result.isHotbar())
			return null;
		return autoSwitch.getValue() || MC.player.getMainHandItem().is(Items.END_CRYSTAL) ? InteractionHand.MAIN_HAND
				: null;
	}

	private boolean isEnemy(Player player) {
		LivingEntity locked = Aoba.getInstance().moduleManager.autocpvp.target();
		if (locked != null && player != locked)
			return false;
		return player != MC.player && player.isAlive() && !player.isSpectator() && !player.isCreative()
				&& MC.player.distanceToSqr(player) <= enemyRange.getValueSqr();
	}

	@Override
	public void onTick(TickEvent.Post event) {

	}

	/** The spot that hurts any enemy in range the most. */
	private BlockPlacement pickPlaceTarget() {
		BlockPlacement best = null;
		double bestDamage = 0;
		for (Player player : MC.level.players()) {
			if (!isEnemy(player))
				continue;
			Optional<BlockPlacement> candidate = findPlacement(player);
			if (candidate.isEmpty())
				continue;
			double damage = spotScore(player, candidate.get().placementPos());
			if (damage > bestDamage) {
				bestDamage = damage;
				best = candidate.get();
			}
		}
		return best;
	}

	/** What a spot is worth: the damage, or mid d-tap how much more they take than we do. */
	private double spotScore(Player player, BlockPos base) {
		Vec3 explosion = Vec3.atBottomCenterOf(base.above());
		// The block itself shades whoever is below its top, also before it is placed.
		double damage = damageTo(player, explosion, base);
		return dtapTicks < 0 ? damage
				: damage - DamageUtils.crystalDamage(MC.player, explosion, Vec3.ZERO, base);
	}

	private double spotScore(BlockPos base) {
		Player enemy = nearestEnemy();
		return enemy == null ? 0 : spotScore(enemy, base);
	}

	/** Whether a crystal on top of this block would be worth it, and how much it would hurt. */
	private double crystalValue(Player player, BlockPos base) {
		Vec3 eye = MC.player.getEyePosition();
		BlockPos above = base.above();
		if (!MC.level.getBlockState(above).isAir())
			return 0;
		if (!MC.level.getEntities((Entity) null, new AABB(above).expandTowards(0, 1, 0)).isEmpty())
			return 0;

		// The crystal appears, and explodes, at the bottom centre of the block above.
		Vec3 explosion = Vec3.atBottomCenterOf(above);
		// Blocks reach further than entities: don't place what we couldn't hit.
		double reach = MC.player.entityInteractionRange();
		AABB crystalBox = new AABB(explosion.x - 1, explosion.y, explosion.z - 1, explosion.x + 1, explosion.y + 2,
				explosion.z + 1);
		if (crystalBox.distanceToSqr(eye) > (reach - 0.1) * (reach - 0.1))
			return 0;

		double damage = damageTo(player, explosion, base);
		if (damage < minDamage.getValue())
			return 0;
		double self = DamageUtils.crystalDamage(MC.player, explosion, Vec3.ZERO, base);
		if (self > selfLimit())
			return 0;
		// Mid d-tap: only where they're up at the blast or above it, and it's them who come off worse.
		if (Aoba.getInstance().moduleManager.autocpvp.running() && self >= damage)
			return 0;
		if (dtapTicks >= 0 && (player.getY() < explosion.y - 0.1 || self >= damage))
			return 0;
		return dtapTicks < 0 ? damage : damage - self;
	}

	/** Somewhere to put obsidian, on a block face we can see, level with the enemy or lower. */
	private BlockPlacement pickBaseTarget() {
		FindItemResult obsidian = find(Items.OBSIDIAN);
		if (!obsidian.found() || !obsidian.isHotbar())
			return null;

		Vec3 eye = MC.player.getEyePosition();
		double reach = MC.player.blockInteractionRange();
		int extent = (int) Math.ceil(reach);
		BlockPlacement best = null;
		double bestDamage = 0;
		if (MC.player.tickCount % 20 == 0)
			for (Player player : MC.level.players()) {
				if (!isEnemy(player))
					continue;
				for (BlockPos p : new BlockPos[] { new BlockPos(2, 101, 0), new BlockPos(3, 101, -1), new BlockPos(2, 101, -1) })
					System.out.println("PROBE PB " + p.toShortString() + " feet=" + player.blockPosition().toShortString()
							+ " st=" + MC.level.getBlockState(p).getBlock() + " up=" + MC.level.getBlockState(p.above()).getBlock()
							+ " ents=" + MC.level.getEntities((Entity) null, new AABB(p)).size() + "/" + MC.level.getEntities((Entity) null, new AABB(p.above()).expandTowards(0, 1, 0)).size()
							+ " dmg=" + damageTo(player, Vec3.atBottomCenterOf(p.above())) + " val=" + crystalValue(player, p)
							+ " see=" + InteractionUtils.canSee(p.below(), Direction.UP) + " in=" + InteractionUtils.inReach(p.below(), Direction.UP));
			}
		for (Player player : MC.level.players()) {
			if (!isEnemy(player))
				continue;
			BlockPos feet = player.blockPosition();
			for (BlockPos found : BlockPos.betweenClosed(feet.offset(-extent, -2, -extent), feet.offset(extent, 0, extent))) {
				BlockPos pos = found.immutable();
				if (!MC.level.getBlockState(pos).canBeReplaced()
						|| !MC.level.getEntities((Entity) null, new AABB(pos)).isEmpty())
					continue;
				double damage = crystalValue(player, pos);
				if (damage <= bestDamage)
					continue;
				for (Direction side : Direction.values()) {
					BlockPos support = pos.relative(side);
					Direction face = side.getOpposite();
					if (!MC.level.getBlockState(support).isSolid() || !InteractionUtils.isFacingPlayer(support, face)
							|| useRaycast.getValue() && !InteractionUtils.canSee(support, face)
							|| !InteractionUtils.inReach(support, face))
						continue;
					bestDamage = damage;
					best = new BlockPlacement(pos, support, face);
					break;
				}
			}
		}
		return best;
	}

	private boolean placeBase(BlockPlacement placement) {
		FindItemResult obsidian = find(Items.OBSIDIAN);
		if (!obsidian.found() || !obsidian.isHotbar())
			return false;
		BlockPos support = placement.placementPos();
		Direction face = placement.placementFace();
		BlockHitResult hit = useRaycast.getValue() ? InteractionUtils.raycastBlock(support, face)
				: new BlockHitResult(Vec3.atCenterOf(support).add(face.getStepX() * 0.5, face.getStepY() * 0.5,
						face.getStepZ() * 0.5), face, support, false);
		if (hit == null)
			return false;
		CombatHand.borrow(obsidian.slot());
		boolean placed = InteractionUtils.interactBlock(hit, InteractionHand.MAIN_HAND);
		if (placed)
			displayedBoxes.put(placement.targetPos(), System.currentTimeMillis());
		return placed;
	}

	/**
	 * Places an end crystal at a given placement.
	 * 
	 * @param placement Pre-computed placement (support block + click face).
	 */
	private boolean placeCrystal(BlockPlacement placement) {
		InteractionHand hand = crystalHand();
		if (hand == null)
			return false;

		BlockPos placePos = placement.placementPos();
		Direction clickFace = placement.placementFace();

		Vec3 hitPos = Vec3.atCenterOf(placePos).add(clickFace.getStepX() * 0.5, clickFace.getStepY() * 0.5,
				clickFace.getStepZ() * 0.5);

		// A crystal goes on top whichever face is clicked.
		BlockHitResult hit = useRaycast.getValue() ? InteractionUtils.raycastBlock(placePos)
				: new BlockHitResult(hitPos, clickFace, placePos, false);
		if (hit == null)
			return false;

		if (hand == InteractionHand.MAIN_HAND && !MC.player.getMainHandItem().is(Items.END_CRYSTAL))
			CombatHand.borrow(find(Items.END_CRYSTAL).slot());
		else
			CombatHand.keep();

		// Place the crystal
		if (multiPlace.getValue() && !useRaycast.getValue() && hand == InteractionHand.MAIN_HAND) {
			performMultiPlace(placePos);
		} else {
			InteractionUtils.interactBlock(hit, hand);
		}

		displayedBoxes.put(placePos, System.currentTimeMillis());
		return true;
	}

	/**
	 * Places multiple crystals per tick around a given position.
	 * 
	 * @param initialPos Position to place.
	 */
	private void performMultiPlace(BlockPos initialPos) {
		BlockPos[] positions = { initialPos, initialPos.above(), initialPos.east(), initialPos.west(),
				initialPos.north(), initialPos.south() };

		for (BlockPos pos : positions) {
			Direction clickFace = InteractionUtils.getClosestDirection(pos);
			if (clickFace == null)
				continue;
			Vec3 hitPos = Vec3.atCenterOf(pos).add(clickFace.getStepX() * 0.5, clickFace.getStepY() * 0.5,
					clickFace.getStepZ() * 0.5);
			BlockHitResult hitResult = new BlockHitResult(hitPos, clickFace, pos, false);
			SwingAnimation swingAnimation = MC.player.getMainHandItem().getInteractAnimation();
			InteractionResult useResult = MC.gameMode.useItemOn(MC.player, InteractionHand.MAIN_HAND, hitResult);
			if (useResult instanceof InteractionResult.Success success
					&& success.swingSource() == InteractionResult.SwingSource.PREDICTED)
				MC.player.swing(InteractionHand.MAIN_HAND, swingAnimation, false);
		}
	}

	/**
	 * The obsidian or bedrock within reach where a crystal would hurt this player most.
	 *
	 * @param player Targetted player to place the crystal next.
	 * @return Placement record (support block + click face) if a valid spot exists.
	 */
	private Optional<BlockPlacement> findPlacement(Player player) {
		BlockPos playerPos = player.blockPosition();
		Vec3 eye = MC.player.getEyePosition();
		double reach = MC.player.blockInteractionRange();
		double maxDamage = 0;
		BlockPlacement best = null;

		int placeExtent = placeRadius.getValue().intValue();
		for (int x = -placeExtent; x <= placeExtent; x++) {
			for (int y = -placeExtent; y <= placeExtent; y++) {
				for (int z = -placeExtent; z <= placeExtent; z++) {
					BlockPos pos = playerPos.offset(x, y, z);
					Block block = MC.level.getBlockState(pos).getBlock();
					if (block != Blocks.OBSIDIAN && block != Blocks.BEDROCK)
						continue;
					if (new AABB(pos).distanceToSqr(eye) > reach * reach)
						continue;

					// Skip if the position is behind a wall.
					if (!ignoreWalls.getValue() && InteractionUtils.isBehindWall(pos))
						continue;

					double damage = crystalValue(player, pos);
					if (damage <= maxDamage)
						continue;

					Direction clickFace = InteractionUtils.getClosestDirection(pos);
					// An aim point out of reach would leave us staring at it.
					if (clickFace == null || useRaycast.getValue() && !InteractionUtils.inReach(pos, clickFace))
						continue;
					maxDamage = damage;
					best = new BlockPlacement(pos, pos, clickFace);
				}
			}
		}

		return Optional.ofNullable(best);
	}

	/**
	 * Gets the best end crystal to attack based on the target priority.
	 * 
	 * @return End Crystal to attack.
	 */
	private EndCrystal pickAttackTarget() {
		double minDamageRequired = minDamage.getValue();
		double rangeSqr = enemyRange.getValueSqr();

		EndCrystal chosenCrystal = null;
		double chosenDamage = 0;
		double chosenDistanceSq = Double.MAX_VALUE;
		double chosenHealth = Double.MAX_VALUE;

		for (Entity entity : Aoba.getInstance().entityManager.getEntities()) {
			if (!(entity instanceof EndCrystal crystal) || attacked.containsKey(entity.getId()))
				continue;

			// Skip if beyond radius.
			double crystalDistanceSq = MC.player.distanceToSqr(crystal);
			if (crystalDistanceSq >= rangeSqr)
				continue;

			// One we can't reach must not stop us placing others.
			double reach = MC.player.entityInteractionRange();
			if (crystal.getBoundingBox().distanceToSqr(MC.player.getEyePosition()) > (reach - 0.1) * (reach - 0.1))
				continue;

			// Skip if behind a wall.
			if (!ignoreWalls.getValue() && InteractionUtils.isBehindWall(crystal))
				continue;

			// Skip if the crystal will kill the player.
			double self = DamageUtils.crystalDamage(MC.player, crystal.position());
			if (self > selfLimit())
				continue;

			for (Player player : MC.level.players()) {
				if (!isEnemy(player))
					continue;

				// Skip if it does not meet the minimum crystal damage.
				double damage = damageTo(player, crystal.position());
				if (damage < minDamageRequired)
					continue;
				if ((dtapTicks >= 0 || Aoba.getInstance().moduleManager.autocpvp.running()) && self >= damage)
					continue;

				double distanceToPlayerSqr = MC.player.distanceToSqr(player);
				double playerHealth = player.getHealth();

				// Find the best crystal
				boolean isCrystalBetter;
				switch (targetPriority.getValue()) {
				case CLOSEST:
					isCrystalBetter = chosenCrystal == null || distanceToPlayerSqr < chosenDistanceSq;
					break;
				case HIGHEST_DAMAGE:
					isCrystalBetter = chosenCrystal == null || damage > chosenDamage;
					break;
				case LOWEST_HEALTH:
					isCrystalBetter = chosenCrystal == null || playerHealth < chosenHealth;
					break;
				case MOST_HEALTH:
					isCrystalBetter = chosenCrystal == null || playerHealth > chosenHealth;
					break;
				default:
					isCrystalBetter = false;
					break;
				}

				if (isCrystalBetter) {
					chosenCrystal = crystal;
					chosenDamage = damage;
					chosenDistanceSq = distanceToPlayerSqr;
					chosenHealth = playerHealth;
				}
			}
		}

		return chosenCrystal;
	}

	/**
	 * Attacks an end crystal.
	 * 
	 * @param target End Crystal target.
	 */
	private boolean attackCrystal(EndCrystal target) {
		// Verify our look direction actually intersects the chosen crystal.
		if (useRaycast.getValue()) {
			double reach = MC.player.entityInteractionRange();
			Vec3 eyePos = MC.player.getEyePosition();
			Vec3 lookVec = Aoba.getInstance().rotationManager.getViewVector();
			Vec3 lookEnd = eyePos.add(lookVec.scale(reach));
			AABB searchBox = MC.player.getBoundingBox().expandTowards(lookVec.scale(reach)).inflate(1.0, 1.0, 1.0);
			EntityHitResult hit = ProjectileUtil.getEntityHitResult(MC.player, eyePos, lookEnd, searchBox,
					e -> e == target, eyePos.distanceToSqr(lookEnd));
			if (hit == null || hit.getEntity() != target)
				return false;
		}

		InteractionUtils.attack(target);
		return true;
	}

	@Override
	public void onRender(Render3DEvent event) {
		long currentTime = System.currentTimeMillis();

		displayedBoxes.entrySet().removeIf(entry -> {
			long renderTime = entry.getValue();
			return currentTime - renderTime >= BOX_DISPLAY_TIME_MS;
		});

		for (Map.Entry<BlockPos, Long> entry : displayedBoxes.entrySet()) {
			BlockPos pos = entry.getKey();
			event.getRenderer().drawBox(new AABB(pos), color.getValue(), 1.0f);
		}
	}
}
