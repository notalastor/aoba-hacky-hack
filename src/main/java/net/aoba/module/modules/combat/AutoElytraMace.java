package net.aoba.module.modules.combat;

import com.mojang.blaze3d.platform.InputConstants;

import net.aoba.Aoba;
import net.aoba.event.events.KeyDownEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.KeyDownListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.AntiCheat;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.utils.FindItemResult;
import net.aoba.utils.input.Keybind;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The strike sequence follows the open-source Meteor "Elytra Mace" addon by
 * devrim-5710 (CC0): take the elytra off a little before arriving, hit the
 * moment the target is in reach, put it back on.
 *
 * Press the start key while looking at someone and the module chains elytra
 * mace smashes on them: rocket up above the target, dive, swap the elytra for a
 * chestplate (a smash needs you to not be gliding), hit, swap back, repeat.
 *
 * The aiming is silent. Each tick your real rotation is set to the aim angle so
 * the glide physics and the packets follow it, then your camera is put back,
 * so you can look around freely.
 */
public class AutoElytraMace extends Module implements TickListener, KeyDownListener {
	private final FloatSetting speed = FloatSetting.builder().id("autoelytramace_speed").displayName("Speed")
			.description("1 is slow and smooth. 10 is as fast as the game allows: instant turning and rockets every other tick.")
			.defaultValue(10f).minValue(1f).maxValue(10f).step(1f).build();

	private final FloatSetting climbHeight = FloatSetting.builder().id("autoelytramace_height")
			.displayName("Climb Height").description("How many blocks above the target to climb before each dive.")
			.defaultValue(14f).minValue(6f).maxValue(40f).step(1f).build();

	private final FloatSetting lockRange = FloatSetting.builder().id("autoelytramace_range").displayName("Lock Range")
			.description("The lock is dropped if the target gets further away than this.").defaultValue(96f)
			.minValue(16f).maxValue(256f).step(1f).build();

	private final FloatSetting aimCone = FloatSetting.builder().id("autoelytramace_cone").displayName("Look Cone")
			.description("How close to your crosshair a player must be for the start key to lock onto them, in degrees.")
			.defaultValue(10f).minValue(1f).maxValue(45f).step(1f).build();

	private final FloatSetting swapDelay = FloatSetting.builder().id("autoelytramace_swap_delay")
			.displayName("Swap Delay")
			.description("Ticks between swapping to the chestplate and swinging. 1 is fastest. Raise it if hits do not smash on your server.")
			.defaultValue(1f).minValue(0f).maxValue(4f).step(1f).build();

	private final BooleanSetting waitCooldown = BooleanSetting.builder().id("autoelytramace_cooldown")
			.displayName("Wait For Cooldown")
			.description("Only dive in once the mace will be recharged, so every hit does full damage.")
			.defaultValue(true).build();

	private final BooleanSetting autoStun = BooleanSetting.builder().id("autoelytramace_stun")
			.displayName("Auto Stun")
			.description("If the target is blocking with a shield, hit it with an axe from your hotbar first to disable the shield, then smash.")
			.defaultValue(true).build();

	private final BooleanSetting spearDTap = BooleanSetting.builder().id("autoelytramace_spear_dtap")
			.displayName("Spear D-Tap")
			.description("Hold a hotbar spear charge while diving, then switch to the mace and smash the moment the spear lands, to try to pop two totems. Needs Density on the mace (otherwise it just smashes). Locks the climb height to at least "
					+ "20 blocks.")
			.defaultValue(false).build();

	private final BooleanSetting saveRockets = BooleanSetting.builder().id("autoelytramace_save_rockets")
			.displayName("Save Rockets")
			.description("Wait for the current rocket boost to run out before using the next one.")
			.defaultValue(true).build();

	private final BooleanSetting lightning = BooleanSetting.builder().id("autoelytramace_lightning")
			.displayName("Lightning")
			.description("Very fast low hops: hit, the elytra and rocket drive you straight back, hit again. Lights a new rocket whenever the last one burns out. Best with Wind Burst.")
			.defaultValue(false).build();

	private final FloatSetting smashHeight = FloatSetting.builder().id("autoelytramace_smash_height_v3")
			.displayName("Smash Height")
			.description("Lightning: blocks to fall before each strike. 1.5 is a hop to 3.5 blocks above their feet. Higher hits harder but slower.")
			.defaultValue(1.5f).minValue(1.5f).maxValue(8f).step(0.5f).build();

	private final KeybindSetting startKey = KeybindSetting.builder().id("autoelytramace_start")
			.displayName("Start Key")
			.description("Look at a player and press to start chaining smashes on them. Press again to release.")
			.defaultValue(Keybind.from(InputConstants.KEY_G)).build();

	private final KeybindSetting stopKey = KeybindSetting.builder().id("autoelytramace_stop")
			.displayName("Stop Key").description("Press to turn the module off right away, even mid-chain.")
			.defaultValue(Keybind.from(InputConstants.KEY_END)).build();

	private enum Phase {
		CLIMB, DIVE, STRIKE
	}

	private static final double MIN_DROP = 3.0;
	// Small tolerance on the reach test, enough for a fast target, tight enough to not swing at misses.
	private static final double REACH_MARGIN = 0.15;
	// Mace bonus is 4/block for the first 3, 2/block for the next 5, then 1/block. Past ~24 blocks of
	// height the extra damage per block is small, but speed for the spear charge keeps building.
	private static final double DTAP_MIN_HEIGHT = 20.0;

	// Lightning's state: the height the current fall started at, whether this pass is high
	// enough, ticks without wings, and ticks left to ride a Wind Burst.
	private double fallPeak;
	private boolean climbed;
	private int falling, bounce, burnUntil;

	private LivingEntity target;
	private Phase phase = Phase.CLIMB;
	private int rocketWait, openWait, swapWait, strikeTicks;
	private boolean stunned;
	private double peakY;
	private boolean holdingSpear, spearHit, usedSpear, jumpHeld, warnedMace;
	private double lastDist;

	// Silent aim: the camera is saved and put back around every tick.
	private boolean borrowed;
	private float camYaw, camPitch;
	private float aimYaw, aimPitch;

	public AutoElytraMace() {
		super("AutoElytraMace");
		setCategory(Category.of("Combat"));
		setDescription(
				"Look at a player and press the start key to chain elytra mace smashes on them, without moving your camera. Needs a mace and fireworks in your hotbar, an elytra, and one free inventory slot (or a chestplate in your hotbar).");
		addSetting(speed);
		addSetting(climbHeight);
		addSetting(lockRange);
		addSetting(aimCone);
		addSetting(swapDelay);
		addSetting(waitCooldown);
		addSetting(autoStun);
		addSetting(spearDTap);
		addSetting(saveRockets);
		addSetting(lightning);
		addSetting(smashHeight);
		addSetting(startKey);
		addSetting(stopKey);

		setDetectable(AntiCheat.NoCheatPlus, AntiCheat.Vulcan, AntiCheat.AdvancedAntiCheat, AntiCheat.Verus,
				AntiCheat.Grim, AntiCheat.Matrix, AntiCheat.Negativity, AntiCheat.Karhu, AntiCheat.Buzz);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(KeyDownListener.class, this);
		target = null;
		sendChatMessage("AutoElytraMace ready. Look at a player and press the start key.");
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(KeyDownListener.class, this);
		restoreCamera();
		if (MC.options != null)
		{
			MC.options.keyUse.setDown(false);
			MC.options.keyJump.setDown(false);
		}
		jumpHeld = false;
		holdingSpear = false;
		usedSpear = false;
		target = null;
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onKeyDown(KeyDownEvent event) {
		if (MC.player == null || MC.gui.screen() != null || event.GetKey() == InputConstants.UNKNOWN.getValue())
			return;
		if (event.GetKey() == stopKey.getValue().getKeyCode()) {
			sendChatMessage("AutoElytraMace stopped.");
			state.setValue(false);
		} else if (event.GetKey() == startKey.getValue().getKeyCode()) {
			if (target != null) {
				sendChatMessage("Released " + target.getName().getString());
				target = null;
				return;
			}
			LivingEntity found = pickTarget();
			if (found == null) {
				sendChatMessage("Nobody in your crosshair.");
				return;
			}
			target = found;
			phase = Phase.CLIMB;
			resetChain();
			warnedMace = false;
			rocketWait = 0;
			swapWait = 0;
			peakY = MC.player.getY();
			aimYaw = MC.player.getYRot();
			aimPitch = MC.player.getXRot();
			sendChatMessage("Locked on " + found.getName().getString());
		}
	}

	/** The player closest to where you are looking, within the look cone. */
	private LivingEntity pickTarget() {
		Vec3 eye = MC.player.getEyePosition();
		Vec3 look = MC.player.getLookAngle();
		double bestAngle = aimCone.getValue();
		LivingEntity best = null;
		for (AbstractClientPlayer other : MC.level.players()) {
			if (other == MC.player || Friends.is(other) || other.isSpectator())
				continue;
			Vec3 to = other.getBoundingBox().getCenter().subtract(eye);
			if (to.length() > lockRange.getValue() || to.length() < 0.5)
				continue;
			double angle = Math.toDegrees(Math.acos(Mth.clamp(look.dot(to.normalize()), -1.0, 1.0)));
			if (angle < bestAngle) {
				bestAngle = angle;
				best = other;
			}
		}
		return best;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		restoreCamera();
		if (jumpHeld) {
			jumpHeld = false;
			MC.options.keyJump.setDown(false); // the jump input lasts one tick
		}
		if (target == null && (holdingSpear || usedSpear) && MC.player != null)
			releaseSpear();
		if (MC.player == null || MC.level == null || target == null)
			return;
		runLogic();
		if (target != null && state.getValue()) {
			// Put the aim angle in as the real rotation for this tick only.
			camYaw = MC.player.getYRot();
			camPitch = MC.player.getXRot();
			borrowed = true;
			MC.player.setYRot(aimYaw);
			MC.player.setXRot(aimPitch);
		}
	}

	@Override
	public void onTick(TickEvent.Post event) {
		restoreCamera();
	}

	private void restoreCamera() {
		if (!borrowed)
			return;
		borrowed = false;
		if (MC.player == null)
			return;
		MC.player.setYRot(camYaw);
		MC.player.setXRot(camPitch);
		MC.player.yRotO = camYaw;
		MC.player.xRotO = camPitch;
	}

	private void runLogic() {
		if (target.isRemoved() || !target.isAlive()) {
			sendChatMessage("Target is down. Press the start key on the next one.");
			target = null;
			return;
		}
		if (target.distanceTo(MC.player) > lockRange.getValue()) {
			sendChatMessage("Lost the target.");
			target = null;
			return;
		}

		FindItemResult mace = findInHotbar(Items.MACE);
		FindItemResult rocket = findInHotbar(Items.FIREWORK_ROCKET);
		if (mace.slot() < 0) {
			stop("No mace in your hotbar.");
			return;
		}
		if (rocket.slot() < 0) {
			stop("No fireworks in your hotbar.");
			return;
		}
		if (!holdingSpear && MC.player.getInventory().getSelectedSlot() != mace.slot())
			swap(mace.slot(), false);

		if (holdingSpear && target.hurtTime >= 7)
			spearHit = true; // the spear landed on the target
		rocketWait--;
		openWait--;
		float turn = speed.getValue() * 36f;
		int rocketGap = Math.round(22 - 2 * speed.getValue());
		boolean elytraOn = MC.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
		double y = MC.player.getY();

		if (lightning.getValue()) {
			runLightning(rocket, elytraOn);
			return;
		}

		// Let an armor swap reach the server before doing anything that depends on it.
		if (--swapWait > 0) {
			steer(aimPoint(), turn);
			return;
		}

		switch (phase) {
		case CLIMB -> {
			if (!elytraOn) {
				// Back from a strike: put the elytra on again.
				if (!equipElytra()) {
					stop("No elytra on you or in your inventory.");
					return;
				}
				swapWait = 1;
				return;
			}
			ItemStack chest = MC.player.getItemBySlot(EquipmentSlot.CHEST);
			if (chest.getMaxDamage() - chest.getDamageValue() <= 10) {
				stop("Elytra nearly broken.");
				return;
			}
			if (!MC.player.isFallFlying()) {
				reopenElytra();
				return;
			}
			peakY = Math.max(peakY, y);
			double top = target.getY() + effectiveHeight();
			steer(new Vec3(target.getX(), top + 4, target.getZ()), turn);
			if (y >= top) {
				// Only dive in when the mace will be recharged by the time we arrive.
				if (!waitCooldown.getValue() || MC.player.getAttackStrengthScale(10) >= 0.95f)
					phase = Phase.DIVE;
				else if (rocketWait <= 0 && (y < top + 1 || MC.player.getDeltaMovement().length() < 0.8)) {
					useRocket(rocket); // circle above the target until the mace is ready
					rocketWait = rocketDelay(rocket, rocketGap);
				}
			} else if (rocketWait <= 0) {
				useRocket(rocket);
				rocketWait = rocketDelay(rocket, rocketGap);
			}
		}
		case DIVE -> {
			if (!elytraOn) {
				phase = Phase.CLIMB;
				return;
			}
			if (!MC.player.isFallFlying()) {
				reopenElytra();
				return;
			}
			peakY = Math.max(peakY, y);
			steer(aimPoint(), turn);
			int ahead = Math.round(swapDelay.getValue());
			double dist = MC.player.position().distanceTo(target.position());
			boolean coming = MC.player.getDeltaMovement().y < -0.3 || peakY - y >= MIN_DROP;
			boolean trigger = inReach(ahead) || (dist <= 7.0 && coming);
			int spearSlot = spearDTap.getValue() && (holdingSpear || maceBeatsSpear(mace.slot())) ? findSpear() : -1;
			if (spearSlot >= 0 && coming) {
				// Start holding the spear's charge a bit out, it needs a moment to wind up. Hysteresis
				// so a target that runs off does not make it flip-flop.
				if (dist <= 24.0 || holdingSpear)
					chargeSpear(spearSlot);
				if (holdingSpear && dist > 34.0)
					releaseSpear();
			}
			lastDist = dist;
			if (trigger) {
				if (!coming) {
					enterClimb(y); // too little height for a smash, go back up
				} else if (removeElytra()) {
					// The client only clears its gliding flag when the server confirms, which takes
					// a round trip, so clear it ourselves right away.
					MC.player.stopFallFlying(); // the spear charge keeps being held through the fall
					phase = Phase.STRIKE;
					strikeTicks = 0;
					stunned = false;
					swapWait = Math.round(swapDelay.getValue());
				} else {
					stop("Free one inventory slot, or put a chestplate in your hotbar.");
				}
			} else if (dist > 8 && rocketWait <= 0 && !holdingSpear) {
				// (A rocket swaps your held item, which would cancel the spear charge.)
				useRocket(rocket); // keep up with a fleeing target
				rocketWait = rocketDelay(rocket, rocketGap);
			}
		}
		case STRIKE -> {
			strikeTicks++;
			steer(aimPoint(), turn);
			double dist = MC.player.position().distanceTo(target.position());
			boolean dtap = holdingSpear;
			if (dtap) {
				// Keep the spear charged until it lands, then swap to the mace and smash this same tick.
				int sp = findSpear();
				if (!spearHit && sp >= 0 && strikeTicks <= 16 && !MC.player.onGround()) {
					chargeSpear(sp);
					return;
				}
				finishSpear();
			}
			// The spear reaches further than the mace: after it lands, keep falling until
			// the mace can reach, or the server drops the swing and the fall kills.
			if (inReach(0)) {
				int axe = findAxe();
				if (!spearHit && autoStun.getValue() && !stunned && axe >= 0 && target.isBlocking()) {
					// Disable the shield first. The mace is selected again on the next tick.
					swap(axe, false);
					InteractionUtils.attack(target);
					stunned = true;
					return;
				}
				// The spear/axe swap reset the mace's recharge, so skip that check then.
				boolean cooled = spearHit || stunned || !waitCooldown.getValue()
						|| MC.player.getAttackStrengthScale(0) >= 0.9f;
				if (cooled)
					InteractionUtils.attack(target);
				enterClimb(y);
			} else if (strikeTicks > swapDelay.getValue() + (spearHit ? 20 : 6)) {
				enterClimb(y); // missed it, go again
			}
		}
		}
	}

	private void resetChain() {
		fallPeak = MC.player.getY();
		climbed = false;
		falling = 0;
		bounce = 0;
		burnUntil = 0;
	}

	/**
	 * Lightning: no high dives. Get just enough height, smash the moment the fall
	 * counts, and let the elytra turn whatever speed is left back onto the target.
	 */
	/** Lightning never goes lower than this above the target's feet. */
	private static final double FLOOR_GAP = 0.6;

	private void runLightning(FindItemResult rocket, boolean elytraOn) {
		double y = MC.player.getY();
		double vy = MC.player.getDeltaMovement().y;
		boolean ground = MC.player.onGround();
		double need = smashHeight.getValue();
		// At least two ticks: with one, the server can still think we are gliding when the hit
		// arrives, and then it is only a tap.
		int delay = Math.max(2, Math.round(swapDelay.getValue()));

		System.out.println("PROBE OLD t=" + MC.player.tickCount + " y=" + Math.round(y * 10) / 10.0 + " vy=" + Math.round(vy * 100) / 100.0
				+ " fly=" + MC.player.isFallFlying() + " ely=" + elytraOn + " g=" + ground + " climbed=" + climbed + " fall=" + Math.round(fallPeak - y)
				+ " d=" + Math.round(MC.player.distanceTo(target) * 10) / 10.0 + " rk=" + MC.player.getInventory().countItem(Items.FIREWORK_ROCKET));
		// The server forgets a fall while the elytra is gliding gently.
		if (ground)
			fallPeak = y;
		else if (MC.player.isFallFlying() && vy > -0.5)
			fallPeak = Math.min(Math.max(fallPeak, y), y + 1);
		else
			fallPeak = Math.max(fallPeak, y);
		double fallen = fallPeak - y;
		bounce--;
		if (ground && bounce < 27)
			bounce = 0; // the bounce is over, rockets are allowed again

		// A rocket stays attached and pushes again every time the wings reopen.
		boolean burning = burning();
		System.out.println("PROBE LT t=" + MC.player.tickCount + " y=" + Math.round(y * 10) / 10.0 + " vy=" + Math.round(vy * 100) / 100.0
				+ " fly=" + MC.player.isFallFlying() + " ely=" + elytraOn + " g=" + ground + " cl=" + climbed + " burn=" + burning
				+ " rockets=" + MC.level.getEntitiesOfClass(FireworkRocketEntity.class, MC.player.getBoundingBox().inflate(2)).size() + " b=" + bounce
				+ " fall=" + Math.round(fallen * 10) / 10.0 + " d=" + Math.round(MC.player.distanceTo(target) * 10) / 10.0
				+ " pitch=" + Math.round(aimPitch) + " rk=" + MC.player.getInventory().countItem(Items.FIREWORK_ROCKET));

		// Where the climb has to reach for there to be room to fall and still hit.
		double top = target.getY() + need + 2;
		if (y >= top)
			climbed = true;

		if (!elytraOn) {
			falling++;
			steer(aimPoint(), 360f);
			if (falling >= delay && fallen >= need && inReach(0)) {
				smash();
				return;
			}
			// Missed, or nothing to hit yet: wings back on to turn toward them.
			boolean landing = falling > delay && y + vy < target.getY() + FLOOR_GAP;
			if (ground && bounce < 27 || falling > delay && !inReach(3) || landing) {
				if (landing)
					climbed = false;
				if (equipElytra())
					falling = 0;
				else
					stop("No elytra on you or in your inventory.");
			}
			return;
		}

		ItemStack chest = MC.player.getItemBySlot(EquipmentSlot.CHEST);
		if (chest.getMaxDamage() - chest.getDamageValue() <= 10) {
			stop("Elytra nearly broken.");
			return;
		}

		// Commit as soon as the fall will count by the time we are on them.
		// (Not right after a smash: the old falling speed is still there until the server answers.)
		// The server wants a little more than the number itself.
		double wanted = need + 0.1;
		double strikeY = y + Math.min(0, vy) * delay;
		if (!ground && bounce <= 20 + delay && fallen + Math.max(0, -vy) * delay >= wanted && inReach(delay)
				&& strikeY >= target.getY() + FLOOR_GAP) {
			if (removeElytra()) {
				MC.player.stopFallFlying();
				falling = 0;
			} else {
				stop("Free one inventory slot, or put a chestplate in your hotbar.");
			}
			return;
		}

		if (!MC.player.isFallFlying()) {
			reopenElytra();
			if (!MC.player.isFallFlying())
				return;
		}

		// About to get too low without having struck: pull out and go up again.
		if (climbed && y + vy * (delay + 1) < target.getY() + FLOOR_GAP)
			climbed = false;

		Vec3 above = new Vec3(target.getX(), top + 2, target.getZ());
		// A target shrugs off a hit within half a second of the last one. If we are back up
		// sooner, hang there: with a rocket, looking straight down and up by turns stays put.
		if (climbed && burning && bounce > 23)
			steer(new Vec3(MC.player.getX(), y + (vy > 0 ? -10 : 10), MC.player.getZ()), 360f);
		else
			steer(!climbed ? above : burning ? beside(aimPoint()) : aimPoint(), 360f);

		// Always have a rocket burning: it is what turns each hop straight back down.
		if (!burning && rocketWait <= 0) {
			useRocket(rocket);
			burnUntil = MC.player.tickCount + 4; // until the rocket shows up
			rocketWait = 2;
		}
	}

	private void smash() {
		int axe = findAxe();
		if (autoStun.getValue() && !stunned && axe >= 0 && target.isBlocking()) {
			swap(axe, false);
			InteractionUtils.attack(target);
			stunned = true;
			return;
		}
		bounce = 30;
		InteractionUtils.attack(target);
		stunned = false;
		climbed = false;
		fallPeak = MC.player.getY();
		rocketWait = 0;
		falling = 0;
		// The server stops the fall on a smash, but that answer takes a round trip, in which a
		// fast dive would hit the floor. Stop it here the same way.
		if (lightning.getValue()) {
			Vec3 v = MC.player.getDeltaMovement();
			MC.player.setDeltaMovement(v.x, 0.01, v.z);
		}
		// Wings straight back on: the rocket pushes again the moment they open.
		if (equipElytra())
			falling = 0;
	}

	/**
	 * A rocket goes off, and is gone, if it flies into the target. Dive just past
	 * them instead, still well inside reach.
	 */
	private Vec3 beside(Vec3 point) {
		double dx = MC.player.getX() - target.getX(), dz = MC.player.getZ() - target.getZ();
		double flat = Math.hypot(dx, dz);
		if (flat < 0.1) {
			dx = flat = 1;
			dz = 0;
		}
		return point.add(dx / flat * 1.4, 0, dz / flat * 1.4);
	}

	/** Is a rocket of ours still attached? It stays on us with the wings off too. */
	private boolean burning() {
		return MC.player.tickCount < burnUntil || !MC.level.getEntitiesOfClass(FireworkRocketEntity.class,
				MC.player.getBoundingBox().inflate(2)).isEmpty();
	}

	private double effectiveHeight() {
		double h = climbHeight.getValue();
		return spearDTap.getValue() ? Math.max(h, DTAP_MIN_HEIGHT) : h;
	}

	/** Ticks to wait before the next rocket. */
	private int rocketDelay(FindItemResult rocket, int gap) {
		if (!saveRockets.getValue())
			return gap;
		var fw = MC.player.getInventory().getItem(rocket.slot()).get(DataComponents.FIREWORKS);
		int flight = fw == null ? 1 : fw.flightDuration();
		// A rocket boosts for 10 * flight + up to 11 ticks.
		return Math.max(gap, 10 * flight + 11);
	}

	/**
	 * The mace hit lands inside the spear hit's immunity window, so the server drops it
	 * unless it does more damage than the spear did. A dropped smash also leaves the
	 * fall damage on us, which kills. Only D-Tap when this mace (with Density) wins.
	 */
	private boolean maceBeatsSpear(int maceSlot) {
		int density = 0;
		for (var entry : MC.player.getInventory().getItem(maceSlot).getEnchantments().entrySet())
			if (entry.getKey().is(Enchantments.DENSITY))
				density = entry.getIntValue();
		double fall = peakY - target.getY() - 2;
		double bonus = fall <= 3 ? 4 * fall : fall <= 8 ? 12 + 2 * (fall - 3) : 22 + (fall - 8);
		double maceDamage = 1 + bonus + 0.5 * density * fall;
		// A netherite spear at full dive speed does about this much.
		boolean wins = maceDamage > 52;
		if (!wins && !warnedMace && density == 0) {
			warnedMace = true;
			sendChatMessage("Spear D-Tap needs a Density mace to out-damage the spear. Smashing without it.");
		}
		return wins;
	}

	/** Select the spear and keep its charge held. */
	private void chargeSpear(int slot) {
		holdingSpear = true;
		if (MC.player.getInventory().getSelectedSlot() != slot)
			swap(slot, false);
		// Vanilla lets go of a held item every tick while the use key is up, which looked like
		// right-click spam. Keep the key held, and only start the use once.
		MC.options.keyUse.setDown(true);
		if (!MC.player.isUsingItem() && !usedSpear) {
			MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND);
			usedSpear = true;
		}
	}

	/** Let go of the charge and take the mace back in hand (same tick as the attack that follows). */
	private void finishSpear() {
		releaseSpear();
		int m = findInHotbar(Items.MACE).slot();
		if (m >= 0)
			swap(m, false);
	}

	private int findSpear() {
		for (int i = 0; i < 9; i++) {
			ItemStack stack = MC.player.getInventory().getItem(i);
			if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_spear"))
				return i;
		}
		return -1;
	}

	private void releaseSpear() {
		MC.options.keyUse.setDown(false);
		if (holdingSpear && MC.player != null && MC.player.isUsingItem())
			MC.gameMode.releaseUsingItem(MC.player);
		holdingSpear = false;
		usedSpear = false;
	}

	private void enterClimb(double y) {
		releaseSpear();
		spearHit = false;
		phase = Phase.CLIMB;
		peakY = y;
		rocketWait = 0;
		stunned = false;
	}

	private int findAxe() {
		for (int i = 0; i < 9; i++) {
			ItemStack stack = MC.player.getInventory().getItem(i);
			if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_axe"))
				return i;
		}
		return -1;
	}

	/**
	 * Will the target be inside the server's hit range this many ticks from now?
	 * Uses the same box test the server does, with a safety margin.
	 */
	private boolean inReach(int ticksAhead) {
		Vec3 playerVel = MC.player.getDeltaMovement();
		Vec3 targetVel = new Vec3(target.getX() - target.xo, target.getY() - target.yo, target.getZ() - target.zo);
		Vec3 eye = MC.player.getEyePosition().add(playerVel.scale(ticksAhead));
		AABB box = target.getBoundingBox().move(targetVel.scale(ticksAhead)).inflate(REACH_MARGIN);
		double range = MC.player.entityInteractionRange();
		return box.distanceToSqr(eye) <= range * range;
	}

	private void click(int slot, int button, ContainerInput type) {
		MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, slot, button, type, MC.player);
	}

	/**
	 * Takes the elytra off. A chestplate in the hotbar is swapped in; otherwise the
	 * elytra goes into a free inventory slot. Menu slot 6 is the chest armor slot.
	 */
	private boolean removeElytra() {
		for (int i = 0; i < 9; i++) {
			if (isChestplate(MC.player.getInventory().getItem(i))) {
				click(6, i, ContainerInput.SWAP);
				return true;
			}
		}
		for (int i = 9; i <= 35; i++) {
			if (MC.player.getInventory().getItem(i).isEmpty()) {
				click(6, 0, ContainerInput.PICKUP);
				click(i, 0, ContainerInput.PICKUP);
				return true;
			}
		}
		return false;
	}

	/** Puts an elytra from the hotbar or inventory back on. */
	private boolean equipElytra() {
		for (int i = 0; i < 9; i++) {
			if (MC.player.getInventory().getItem(i).is(Items.ELYTRA)) {
				click(6, i, ContainerInput.SWAP);
				return true;
			}
		}
		for (int i = 9; i <= 35; i++) {
			if (MC.player.getInventory().getItem(i).is(Items.ELYTRA)) {
				click(i, 0, ContainerInput.PICKUP);
				click(6, 0, ContainerInput.PICKUP);
				if (!MC.player.inventoryMenu.getCarried().isEmpty())
					click(i, 0, ContainerInput.PICKUP);
				return true;
			}
		}
		return false;
	}

	private static boolean isChestplate(ItemStack stack) {
		return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_chestplate");
	}

	private void reopenElytra() {
		if (MC.player.onGround()) {
			// An ordinary jump through the game's own jump input.
			MC.options.keyJump.setDown(true);
			jumpHeld = true;
		} else if (openWait <= 0 && (lightning.getValue() || MC.player.getDeltaMovement().y <= 0)) {
			// Airborne and past the top of the jump: open the elytra like a player would.
			// Lightning doesn't wait for the top; a second jump press works on the way up too.
			MC.player.tryToStartFallFlying();
			MC.player.connection.send(new ServerboundPlayerCommandPacket(MC.player,
					ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
			openWait = 2;
		}
	}

	/** Where the target will be shortly, so fast fleeing targets are still hit. */
	private Vec3 aimPoint() {
		Vec3 center = target.getBoundingBox().getCenter();
		Vec3 velocity = new Vec3(target.getX() - target.xo, target.getY() - target.yo, target.getZ() - target.zo);
		double speedNow = Math.max(0.5, MC.player.getDeltaMovement().length());
		double lead = Math.min(8, MC.player.position().distanceTo(target.position()) / speedNow);
		return center.add(velocity.scale(lead));
	}

	/** Turns the silent aim toward a point. Your camera is not touched. */
	private void steer(Vec3 point, float maxTurn) {
		Vec3 eye = MC.player.getEyePosition();
		double dx = point.x - eye.x, dy = point.y - eye.y, dz = point.z - eye.z;
		float wantYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float wantPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
		aimYaw += Math.max(-maxTurn, Math.min(maxTurn, Mth.wrapDegrees(wantYaw - aimYaw)));
		aimPitch = Mth.clamp(aimPitch + Math.max(-maxTurn, Math.min(maxTurn, wantPitch - aimPitch)), -90f, 90f);
	}

	private void useRocket(FindItemResult rocket) {
		if (!swap(rocket.slot(), true))
			return;
		MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND);
		swapBack();
	}

	private void stop(String reason) {
		sendChatMessage("AutoElytraMace: " + reason);
		releaseSpear();
		state.setValue(false);
	}
}
