package net.aoba.module.modules.combat;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.utils.FindItemResult;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.Vec3;

/**
 * Bind a key to it: one press throws an ender pearl and puts your item back. It can aim at
 * the closest player, and can follow the pearl with a wind charge to send it further. Your
 * view really does turn for both.
 */
public class KeyPearl extends Module implements TickListener {
	public enum Aim {
		CROSSHAIR, PLAYER
	}

	private final EnumSetting<Aim> aim = EnumSetting.<Aim>builder().id("keypearl_aim").displayName("Aim")
			.description("Throw where you look, or at the closest player.").defaultValue(Aim.CROSSHAIR).build();
	private final BooleanSetting windCatch = BooleanSetting.builder().id("keypearl_wind")
			.displayName("Wind Charge Boost")
			.description("Hit your own pearl with a wind charge right after throwing it. Works with Crosshair aim.")
			.defaultValue(false).build();

	private int step;
	private int previous = -1;
	private float yaw, pitch;
	private boolean turned;

	public KeyPearl() {
		super("KeyPearl");
		setCategory(Category.of("Combat"));
		setDescription("Bind a key to it: throws an ender pearl, then switches back.");
		addSetting(aim);
		addSetting(windCatch);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		step = 0;
		previous = -1;
		turned = false;
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		if (MC.player != null) {
			if (previous >= 0)
				swap(previous, false);
			if (turned) {
				MC.player.setYRot(yaw);
				MC.player.setXRot(pitch);
			}
		}
		previous = -1;
		turned = false;
	}

	@Override
	public void onToggle() {
	}

	private void look(float[] angles) {
		turned = true;
		MC.player.setYRot(angles[0]);
		MC.player.setXRot(angles[1]);
	}

	/** Uses the item from the offhand or the hotbar; false when there is none. */
	private boolean use(FindItemResult item) {
		if (!item.found() || !item.isHotbar() && !item.isOffhand())
			return false;
		InteractionHand hand = item.isOffhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
		if (!item.isOffhand())
			swap(item.slot(), false);
		ItemStack stack = MC.player.getItemInHand(hand);
		SwingAnimation swing = stack.getInteractAnimation();
		if (MC.gameMode.useItem(MC.player, hand) instanceof InteractionResult.Success success
				&& success.swingSource() == InteractionResult.SwingSource.PREDICTED)
			MC.player.swing(hand, swing, false);
		return true;
	}

	private Vec3 ownMotion() {
		Vec3 motion = MC.player.getDeltaMovement();
		return MC.player.onGround() ? new Vec3(motion.x, 0, motion.z) : motion;
	}

	private void stop(String why) {
		if (why != null)
			sendChatMessage(why);
		state.setValue(false);
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.level == null || MC.gameMode == null)
			return;
		if (step == 0) {
			FindItemResult pearl = findInHotbar(Items.ENDER_PEARL);
			if (!pearl.found()) {
				stop("No ender pearl in the hotbar.");
				return;
			}
			previous = MC.player.getInventory().getSelectedSlot();
			yaw = MC.player.getYRot();
			pitch = MC.player.getXRot();
			step = 1;
			if (aim.getValue() == Aim.PLAYER) {
				AbstractClientPlayer target = CombatTargets.nearest(60);
				float[] angles = target == null ? null
						: PearlMath.aimAt(MC.player.getEyePosition(), ownMotion(), target.position(),
								target.position().subtract(target.xo, target.yo, target.zo));
				if (angles == null) {
					stop("No player a pearl can reach.");
					return;
				}
				look(angles);
				return; // Throw on the next tick, once the server has seen the turn.
			}
		}
		if (step == 1) {
			Vec3 eye = MC.player.getEyePosition();
			Vec3 flight = PearlMath.direction(MC.player.getYRot(), MC.player.getXRot()).scale(PearlMath.SPEED)
					.add(ownMotion());
			if (!use(findInHotbar(Items.ENDER_PEARL))) {
				stop(null);
				return;
			}
			step = 3;
			if (windCatch.getValue() && aim.getValue() == Aim.CROSSHAIR
					&& findInHotbar(Items.WIND_CHARGE).found()) {
				float[] angles = PearlMath.catchAim(eye, flight, eye, ownMotion());
				if (angles != null) {
					look(angles);
					step = 2;
				}
			}
		} else if (step == 2) {
			use(findInHotbar(Items.WIND_CHARGE));
			step = 3;
		} else {
			state.setValue(false);
		}
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
