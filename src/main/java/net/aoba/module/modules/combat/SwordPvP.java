package net.aoba.module.modules.combat;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Sword PvP toolkit: aim assist (0 = off ... 10 = aimbot), automatic hit selection between
 * critical hits and sprint knockback hits, S-tap / W-tap after every hit, jump reset when you are
 * hit, and a running count of the hits you deal, take and trade.
 *
 * Technique notes (Java Edition):
 *  - A critical hit needs you airborne, falling, and NOT sprinting, at near full attack cooldown.
 *  - A sprint knockback hit needs you sprinting at the moment of the hit. The hit cancels your
 *    sprint, so the next one needs a fresh sprint (that is what the W-tap / S-tap is for).
 *  - After a hit the target is invulnerable to weaker hits for about 10 ticks.
 *  - Jumping as you get hit cuts the horizontal knockback you take.
 */
public class SwordPvP extends Module implements TickListener {
	public enum HitMode {
		SMART("Smart"), CRIT("Critical"), KNOCKBACK("Knockback");

		private final String label;

		HitMode(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public enum TapMode {
		S_TAP("S-Tap"), W_TAP("W-Tap");

		private final String label;

		TapMode(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	private final FloatSetting aim = FloatSetting.builder().id("swordpvp_aim").displayName("Aim Assist")
			.description("0 = no aim assist, 1-9 = pulls your aim toward the target more and more, 10 = aimbot (snaps on).")
			.defaultValue(0f).minValue(0f).maxValue(10f).step(1f).build();

	private final FloatSetting range = FloatSetting.builder().id("swordpvp_range").displayName("Reach")
			.description("How far away you attack from, in blocks.").defaultValue(3.0f).minValue(2.0f).maxValue(6.0f)
			.step(0.1f).build();

	private final FloatSetting assistFov = FloatSetting.builder().id("swordpvp_fov").displayName("Assist FOV")
			.description("Aim assist only works on targets this many degrees from your crosshair (aimbot ignores it).")
			.defaultValue(90f).minValue(10f).maxValue(180f).step(5f).build();

	private final BooleanSetting autoAttack = BooleanSetting.builder().id("swordpvp_attack").displayName("Auto Attack")
			.description("Attack by itself when the target is in reach, you are aiming at it and the hit type is right.")
			.defaultValue(true).build();

	private final EnumSetting<HitMode> hitMode = EnumSetting.<HitMode>builder().id("swordpvp_hit_mode")
			.displayName("Hit Type")
			.description("Smart picks a critical when you are falling and a knockback hit when you are sprinting.")
			.defaultValue(HitMode.SMART).build();

	private final FloatSetting minCooldown = FloatSetting.builder().id("swordpvp_cooldown").displayName("Min Cooldown")
			.description("Attack strength needed before swinging. 0.85 is a half-swing, 1.0 is a full one.")
			.defaultValue(0.9f).minValue(0.5f).maxValue(1.0f).step(0.01f).build();

	private final BooleanSetting critJump = BooleanSetting.builder().id("swordpvp_crit_jump").displayName("Crit Jump")
			.description("Jump to set up a critical hit when you are ready to swing on the ground.")
			.defaultValue(true).build();

	private final BooleanSetting hitSelect = BooleanSetting.builder().id("swordpvp_hit_select")
			.displayName("Hit Select")
			.description("Wait for the target's damage immunity to run out before swinging, but swing straight away right after they hit you (a sprint hit then cuts the knockback you take).")
			.defaultValue(true).build();

	private final BooleanSetting tap = BooleanSetting.builder().id("swordpvp_tap").displayName("Tap After Hit")
			.description("Reset your sprint after each hit.").defaultValue(true).build();

	private final EnumSetting<TapMode> tapMode = EnumSetting.<TapMode>builder().id("swordpvp_tap_mode")
			.displayName("Tap Type")
			.description("S-Tap backs off for a moment (more spacing). W-Tap just lets go of forward.")
			.defaultValue(TapMode.S_TAP).build();

	private final FloatSetting tapTicks = FloatSetting.builder().id("swordpvp_tap_ticks").displayName("Tap Length")
			.description("How many ticks the tap lasts (20 ticks = 1 second).").defaultValue(2f).minValue(1f)
			.maxValue(6f).step(1f).build();

	private final BooleanSetting jumpReset = BooleanSetting.builder().id("swordpvp_jump_reset")
			.displayName("Jump Reset").description("Jump the moment you get hit by someone to take less knockback.")
			.defaultValue(true).build();

	private final FloatSetting jumpResetDelay = FloatSetting.builder().id("swordpvp_jump_reset_delay")
			.displayName("Jump Reset Delay").description("Ticks to wait after the hit before jumping.")
			.defaultValue(0f).minValue(0f).maxValue(4f).step(1f).build();

	private final BooleanSetting targetFriends = BooleanSetting.builder().id("swordpvp_friends")
			.displayName("Target Friends").description("Allow aiming at and hitting friends.").defaultValue(false)
			.build();

	private final BooleanSetting report = BooleanSetting.builder().id("swordpvp_report").displayName("Trade Report")
			.description("Show how many hits you dealt, took and traded when you turn the module off.")
			.defaultValue(true).build();

	private LivingEntity target;
	private int tapLeft;
	private boolean tapActive, jumpHeld, jumpQueued;
	private int jumpDelayLeft;
	private int prevHurt;
	private long tick, lastDealt = -100, lastTaken = -100;
	private int dealt, taken, trades;

	public SwordPvP() {
		super("SwordPvP");
		setCategory(Category.of("Combat"));
		setDescription(
				"Sword PvP toolkit: aim assist 0-10, auto crit / knockback hit selection, S-tap, jump reset and trade tracking.");
		addSetting(aim);
		addSetting(range);
		addSetting(assistFov);
		addSetting(autoAttack);
		addSetting(hitMode);
		addSetting(minCooldown);
		addSetting(critJump);
		addSetting(hitSelect);
		addSetting(tap);
		addSetting(tapMode);
		addSetting(tapTicks);
		addSetting(jumpReset);
		addSetting(jumpResetDelay);
		addSetting(targetFriends);
		addSetting(report);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		dealt = taken = trades = 0;
		tick = 0;
		lastDealt = lastTaken = -100;
		prevHurt = 0;
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		releaseKeys();
		target = null;
		if (report.getValue() && (dealt + taken) > 0)
			sendChatMessage("SwordPvP: dealt " + dealt + " hits, took " + taken + ", traded " + trades + ".");
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.level == null || MC.gui.screen() != null)
			return;
		tick++;
		releaseKeys(); // inputs we pressed last tick go back to what your keyboard says

		track();
		target = pickTarget();
		if (target != null)
			aimAt(target);
		handleTap();
		handleJumpReset();
		if (target != null && autoAttack.getValue())
			handleAttack(target);
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}

	/** Spot the moment we get hit and count trades. */
	private void track() {
		int hurt = MC.player.hurtTime;
		if (hurt > prevHurt && hurt >= 8) {
			taken++;
			lastTaken = tick;
			if (tick - lastDealt <= 6)
				trades++; // we landed one just before, so they traded
			if (jumpReset.getValue() && nearEnemy()) {
				jumpQueued = true;
				jumpDelayLeft = Math.round(jumpResetDelay.getValue());
			}
		}
		prevHurt = hurt;
	}

	private boolean nearEnemy() {
		for (AbstractClientPlayer other : MC.level.players()) {
			if (other == MC.player || other.isSpectator())
				continue;
			if (!targetFriends.getValue() && Aoba.getInstance().friendsList.contains(other))
				continue;
			if (other.distanceTo(MC.player) <= range.getValue() + 3.0f)
				return true;
		}
		return false;
	}

	private void handleJumpReset() {
		if (!jumpQueued)
			return;
		if (jumpDelayLeft-- > 0)
			return;
		jumpQueued = false;
		if (MC.player.onGround()) {
			MC.options.keyJump.setDown(true);
			jumpHeld = true;
		}
	}

	private void handleTap() {
		if (tapLeft <= 0)
			return;
		tapLeft--;
		MC.options.keyUp.setDown(false);
		if (tapMode.getValue() == TapMode.S_TAP)
			MC.options.keyDown.setDown(true);
		tapActive = true;
	}

	/** Put every key we forced back to the real keyboard state. */
	private void releaseKeys() {
		if (jumpHeld || tapActive) {
			KeyMapping.setAll();
			jumpHeld = false;
			tapActive = false;
		}
	}

	private LivingEntity pickTarget() {
		Vec3 eye = MC.player.getEyePosition();
		Vec3 look = MC.player.getLookAngle();
		double best = Double.MAX_VALUE;
		LivingEntity found = null;
		float maxRange = range.getValue() + 3.0f;
		for (AbstractClientPlayer other : MC.level.players()) {
			if (other == MC.player || other.isSpectator() || !other.isAlive())
				continue;
			if (!targetFriends.getValue() && Aoba.getInstance().friendsList.contains(other))
				continue;
			Vec3 to = aimPoint(other).subtract(eye);
			double len = to.length();
			if (len > maxRange || len < 0.3)
				continue;
			double angle = Math.toDegrees(Math.acos(Mth.clamp(look.dot(to.normalize()), -1.0, 1.0)));
			// Aimbot (10) takes the closest anyone, assist only takes what is near the crosshair.
			if (aim.getValue() < 10f && angle > assistFov.getValue())
				continue;
			double score = aim.getValue() >= 10f ? len : angle;
			if (score < best) {
				best = score;
				found = other;
			}
		}
		return found;
	}

	private Vec3 aimPoint(LivingEntity e) {
		AABB box = e.getBoundingBox();
		return new Vec3(box.getCenter().x, box.minY + (box.maxY - box.minY) * 0.7, box.getCenter().z);
	}

	/** Pulls your real aim toward the target. The strength is the Aim Assist slider. */
	private void aimAt(LivingEntity e) {
		float strength = aim.getValue();
		if (strength <= 0f)
			return;
		Vec3 eye = MC.player.getEyePosition();
		Vec3 p = aimPoint(e);
		double dx = p.x - eye.x, dy = p.y - eye.y, dz = p.z - eye.z;
		float wantYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float wantPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
		float dyaw = Mth.wrapDegrees(wantYaw - MC.player.getYRot());
		float dpitch = wantPitch - MC.player.getXRot();
		if (strength >= 10f) {
			MC.player.setYRot(MC.player.getYRot() + dyaw);
			MC.player.setXRot(Mth.clamp(wantPitch, -90f, 90f));
			return;
		}
		float k = (strength / 10f) * 0.6f; // share of the gap closed each tick
		float maxStep = strength * 5f; // and never faster than this many degrees a tick
		MC.player.setYRot(MC.player.getYRot() + Mth.clamp(dyaw * k, -maxStep, maxStep));
		MC.player.setXRot(Mth.clamp(MC.player.getXRot() + Mth.clamp(dpitch * k, -maxStep, maxStep), -90f, 90f));
	}

	private double reachTo(LivingEntity e) {
		Vec3 eye = MC.player.getEyePosition();
		AABB b = e.getBoundingBox();
		double cx = Mth.clamp(eye.x, b.minX, b.maxX);
		double cy = Mth.clamp(eye.y, b.minY, b.maxY);
		double cz = Mth.clamp(eye.z, b.minZ, b.maxZ);
		return eye.distanceTo(new Vec3(cx, cy, cz));
	}

	private double aimError(LivingEntity e) {
		Vec3 to = aimPoint(e).subtract(MC.player.getEyePosition()).normalize();
		return Math.toDegrees(Math.acos(Mth.clamp(MC.player.getLookAngle().dot(to), -1.0, 1.0)));
	}

	private boolean critWindow() {
		return !MC.player.onGround() && MC.player.fallDistance > 0 && MC.player.getDeltaMovement().y < 0
				&& !MC.player.isSprinting() && !MC.player.onClimbable() && !MC.player.isInWater()
				&& !MC.player.isPassenger();
	}

	private void handleAttack(LivingEntity e) {
		if (reachTo(e) > range.getValue())
			return;
		// The crosshair has to be on them. Aimbot gets there on its own, the other levels need you close.
		if (aimError(e) > 9.0)
			return;

		float cooldown = MC.player.getAttackStrengthScale(0.5f);
		boolean ready = cooldown >= minCooldown.getValue();

		// Hit select: let their damage immunity run out, unless they just hit us.
		boolean justHit = tick - lastTaken <= 3;
		if (hitSelect.getValue() && e.hurtTime > 0 && !justHit)
			return;

		HitMode mode = hitMode.getValue();
		boolean crit = critWindow();
		boolean sprintHit = MC.player.isSprinting();

		if (ready && MC.player.onGround() && critJump.getValue() && mode != HitMode.KNOCKBACK && !sprintHit
				&& !MC.player.isInWater()) {
			// Ready to swing but on the ground: hop and take the hit on the way down.
			MC.options.keyJump.setDown(true);
			jumpHeld = true;
			return;
		}
		if (!ready)
			return;

		boolean go = switch (mode) {
		case CRIT -> crit;
		case KNOCKBACK -> sprintHit;
		case SMART -> crit || sprintHit;
		};
		if (!go)
			return;

		InteractionUtils.attack(e);
		dealt++;
		lastDealt = tick;
		if (tap.getValue() && !crit) {
			// A knockback hit used the sprint up, so reset it for the next one.
			tapLeft = Math.round(tapTicks.getValue());
		}
	}
}
