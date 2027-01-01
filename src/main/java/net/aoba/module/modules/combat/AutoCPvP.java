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
import net.aoba.utils.input.Keybind;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * One key for the whole crystal fight. Look at a player and press the start key:
 * AutoAnchor and AutoCrystal go after that player only, with free look, D-Tap
 * and Smart Anchor, until they die, get away, or the key is pressed again. Your
 * movement stays yours.
 */
public class AutoCPvP extends Module implements TickListener, KeyDownListener {
	private final BooleanSetting dTapSetting = BooleanSetting.builder().id("autocpvp_dtap").displayName("D-Tap")
			.description("Knock the target up with your sword and time two crystals onto them.").defaultValue(true)
			.build();

	private final BooleanSetting smartSetting = BooleanSetting.builder().id("autocpvp_smart_anchor")
			.displayName("Smart Anchor").description("Open with an anchor, then chain crystals.").defaultValue(true)
			.build();

	private final FloatSetting maxSelfDamage = FloatSetting.builder().id("autocpvp_max_self_damage")
			.displayName("Max Self Damage")
			.description("The most one blast may take off you during a fight. It never takes your last heart, and never more than it takes off them.")
			.defaultValue(12f).minValue(2f).maxValue(20f).step(0.5f).build();

	private final FloatSetting lockRange = FloatSetting.builder().id("autocpvp_range").displayName("Lock Range")
			.description("The lock is dropped if the target gets further away than this.").defaultValue(24f)
			.minValue(8f).maxValue(64f).step(1f).build();

	private final FloatSetting aimCone = FloatSetting.builder().id("autocpvp_cone").displayName("Look Cone")
			.description("How close to your crosshair a player must be for the start key to lock onto them, in degrees.")
			.defaultValue(15f).minValue(1f).maxValue(45f).step(1f).build();

	private final KeybindSetting startKey = KeybindSetting.builder().id("autocpvp_start").displayName("Start Key")
			.description("Look at a player and press to fight them. Press again to stop.")
			.defaultValue(Keybind.from(InputConstants.KEY_V)).build();

	private LivingEntity target;
	/** Which auras we switched on ourselves, to switch off again. */
	private boolean startedCrystal, startedAnchor;

	public AutoCPvP() {
		super("AutoCPvP");
		setCategory(Category.of("Combat"));
		setDescription(
				"Look at a player and press the start key: anchors, crystals and d-taps them for you while your camera stays free. Uses your AutoCrystal and AutoAnchor settings. Hotbar: crystals, obsidian, anchors, glowstone, a sword.");
		addSetting(dTapSetting);
		addSetting(smartSetting);
		addSetting(maxSelfDamage);
		addSetting(lockRange);
		addSetting(aimCone);
		addSetting(startKey);
		setDetectable(AntiCheat.NoCheatPlus, AntiCheat.Vulcan, AntiCheat.AdvancedAntiCheat, AntiCheat.Verus,
				AntiCheat.Grim, AntiCheat.Matrix, AntiCheat.Negativity, AntiCheat.Karhu, AntiCheat.Buzz);
	}

	/** The locked player while a fight is on, otherwise null. */
	public LivingEntity target() {
		return state.getValue() ? target : null;
	}

	public boolean running() {
		return target() != null;
	}

	boolean dTap() {
		return dTapSetting.getValue();
	}

	boolean smartAnchor() {
		return smartSetting.getValue();
	}

	double selfLimit() {
		return Math.min(maxSelfDamage.getValue(), MC.player.getHealth() + MC.player.getAbsorptionAmount() - 2);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(KeyDownListener.class, this);
		target = null;
		sendChatMessage("AutoCPvP ready. Look at a player and press the start key.");
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(KeyDownListener.class, this);
		release();
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onKeyDown(KeyDownEvent event) {
		if (MC.player == null || MC.gui.screen() != null || event.GetKey() == InputConstants.UNKNOWN.getValue()
				|| event.GetKey() != startKey.getValue().getKeyCode())
			return;
		if (target != null) {
			sendChatMessage("AutoCPvP: released " + target.getName().getString());
			release();
			return;
		}
		Player found = pickTarget();
		if (found == null)
			sendChatMessage("AutoCPvP: nobody in your crosshair.");
		else
			lock(found);
	}

	public void lock(Player found) {
		target = found;
		AutoCrystal crystal = Aoba.getInstance().moduleManager.autocrystal;
		AutoAnchor anchor = Aoba.getInstance().moduleManager.autoanchor;
		startedCrystal = !crystal.state.getValue();
		startedAnchor = !anchor.state.getValue();
		crystal.state.setValue(true);
		anchor.state.setValue(true);
		anchor.openNext();
		sendChatMessage("AutoCPvP: locked on " + found.getName().getString());
	}

	private void release() {
		if (target == null)
			return;
		target = null;
		if (startedCrystal)
			Aoba.getInstance().moduleManager.autocrystal.state.setValue(false);
		if (startedAnchor)
			Aoba.getInstance().moduleManager.autoanchor.state.setValue(false);
	}

	/** The player closest to where you are looking, within the look cone. */
	private Player pickTarget() {
		Vec3 look = MC.player.getLookAngle();
		Player best = null;
		double bestAngle = aimCone.getValue();
		for (Player player : MC.level.players()) {
			if (player == MC.player || Friends.is(player) || !player.isAlive() || player.isSpectator() || player.isCreative()
					|| player.distanceTo(MC.player) > lockRange.getValue())
				continue;
			Vec3 to = player.getBoundingBox().getCenter().subtract(MC.player.getEyePosition()).normalize();
			double angle = Math.toDegrees(Math.acos(Mth.clamp(look.dot(to), -1.0, 1.0)));
			if (angle <= bestAngle) {
				bestAngle = angle;
				best = player;
			}
		}
		return best;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (target == null)
			return;
		if (MC.player == null || !MC.player.isAlive()) {
			release();
		} else if (target.isRemoved() || !target.isAlive()) {
			sendChatMessage("AutoCPvP: target is down.");
			release();
		} else if (target.distanceTo(MC.player) > lockRange.getValue()) {
			sendChatMessage("AutoCPvP: target got away.");
			release();
		}
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
