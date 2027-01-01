/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.movement;

import net.aoba.Aoba;
import net.aoba.event.events.SendPacketEvent;
import net.aoba.event.events.TickEvent.Post;
import net.aoba.event.events.TickEvent.Pre;
import net.aoba.event.listeners.SendPacketListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.mixin.interfaces.IServerboundMovePlayerPacket;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.utils.FindItemResult;
import net.aoba.utils.player.CombatHand;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.EnumSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public class NoFall extends Module implements TickListener, SendPacketListener {
	public enum Mode {
		Packet, Bucket
	}

	private final EnumSetting<Mode> mode = EnumSetting.<Mode>builder().id("nofall_mode").displayName("Mode")
			.description("Packet tells the server you are on the ground. Bucket pours water under you.").defaultValue(Mode.Packet).build();

	private final BooleanSetting ignoreElytra = BooleanSetting.builder().id("nofall_ignore_elytra").displayName("Ignore Elytra")
			.description("Does not trigger NoFall when the player is flying with an elytra.").defaultValue(false)
			.build();

	private final BooleanSetting ignoreMace = BooleanSetting.builder().id("nofall_ignore_mace")
			.displayName("Ignore Mace").description("Does not trigger NoFall when a mace is in the players hand.")
			.defaultValue(true).build();

	/** The hotbar slot of the bucket while a clutch is under way, or -1. */
	private int clutchSlot = -1;
	private boolean poured;
	private int waited;
	private float pitchBefore;

	public NoFall() {
		super("No-Fall");
		setCategory(Category.of("Movement"));
		setDescription("Prevents fall damage.");

		addSetting(mode);
		addSetting(ignoreElytra);
		addSetting(ignoreMace);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(SendPacketListener.class, this);
		finishClutch();
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(SendPacketListener.class, this);
	}

	@Override
	public void onToggle() {

	}

	@Override
	public void onSendPacket(SendPacketEvent event) {
		// Only trigger if the current mode is packet mode.
		if (mode.getValue() != Mode.Packet)
			return;

		Packet<?> packet = event.GetPacket();
		if (packet instanceof ServerboundMovePlayerPacket) {
			// Ignore creative mode
			if (MC.player.getAbilities().instabuild)
				return;

			// Ignore Mace
			if (ignoreMace.getValue() && MC.player.getMainHandItem().is(Items.MACE))
				return;

			// Ignore Elytras
			if (ignoreElytra.getValue() && MC.player.isFallFlying())
				return;

			// Set packet to onGround
			IServerboundMovePlayerPacket iPacket = (IServerboundMovePlayerPacket) packet;
			iPacket.setOnGround(true);
		}
	}

	/**
	 * The water clutch: look down, pour the bucket just before landing, scoop the water up again.
	 * Your view really does look down while it happens.
	 */
	@Override
	public void onTick(Pre event) {
		if (MC.player == null || MC.level == null || MC.gameMode == null)
			return;
		if (mode.getValue() != Mode.Bucket) {
			finishClutch();
			return;
		}
		if (clutchSlot >= 0) {
			CombatHand.claim(this);
			CombatHand.borrow(clutchSlot);
			if (poured) {
				// Down and wet: take the water back, or give up after a second.
				if (MC.player.isInWater() || MC.player.onGround()) {
					if (MC.player.getMainHandItem().is(Items.BUCKET))
						MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND);
					finishClutch();
				} else if (++waited > 20) {
					finishClutch();
				}
				return;
			}
			if (MC.player.onGround() || MC.player.isInWater()) {
				finishClutch();
				return;
			}
			Vec3 eye = MC.player.getEyePosition();
			BlockHitResult ground = MC.level.clip(new ClipContext(eye,
					eye.subtract(0, MC.player.blockInteractionRange() - 0.1, 0), ClipContext.Block.OUTLINE,
					ClipContext.Fluid.NONE, MC.player));
			if (ground.getType() == HitResult.Type.BLOCK) {
				MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND);
				poured = true;
				waited = 0;
			}
			return;
		}
		// Water boils away in the Nether.
		if (MC.player.onGround() || MC.player.isInWater() || MC.player.isFallFlying()
				|| MC.player.getAbilities().flying || MC.player.fallDistance < 3.5
				|| MC.level.dimension() == Level.NETHER || willPlayerLandInWater()
				|| ignoreMace.getValue() && MC.player.getMainHandItem().is(Items.MACE))
			return;
		FindItemResult bucket = findInHotbar(Items.WATER_BUCKET);
		if (!bucket.found() || !bucket.isHotbar())
			return;
		clutchSlot = bucket.slot();
		pitchBefore = MC.player.getXRot();
		poured = false;
		CombatHand.claim(this);
		CombatHand.borrow(clutchSlot);
		MC.player.setXRot(90f);
	}

	private void finishClutch() {
		if (clutchSlot < 0)
			return;
		clutchSlot = -1;
		if (MC.player != null)
			MC.player.setXRot(pitchBefore);
		CombatHand.giveBack();
		CombatHand.release(this);
	}

	@Override
	public void onTick(Post event) {

	}

	private boolean willPlayerLandInWater() {
		for (int i = 0; i < 64; i++) {
			BlockPos blockPos = MC.player.blockPosition().offset(0, -i, 0);
			BlockState state = MC.level.getBlockState(blockPos);

			if (state.isSolid())
				break;

			Fluid fluid = state.getFluidState().getType();
			if (fluid == Fluids.WATER || fluid == Fluids.FLOWING_WATER) {
				return true;
			}
		}

		return false;
	}
}
