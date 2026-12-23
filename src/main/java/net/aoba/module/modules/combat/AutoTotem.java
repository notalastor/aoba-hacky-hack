/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.combat;

import net.aoba.Aoba;
import net.aoba.event.events.ReceivePacketEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.ReceivePacketListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;

/**
 * Keeps a totem in your offhand.
 *
 * The swaps are plain inventory click packets, sent without opening any screen, so nothing
 * flashes on your screen mid-fight. Moves go: inventory -> the hotbar slot you pick -> offhand.
 * (A vanilla client sends no packet for "opening" your own inventory, so there is nothing to send
 * for that step.)
 *
 * Double Totem keeps a spare totem staged in the hotbar slot. When a totem pops, that spare goes
 * straight to the offhand, and only then is the hotbar slot refilled from the inventory.
 *
 * Triggers (any of them): health at or below the limit, an end crystal spawning close by,
 * a totem popping, or Always Keep.
 */
public class AutoTotem extends Module implements TickListener, ReceivePacketListener {

	private final FloatSetting healthTrigger = FloatSetting.builder().id("autototem_health").displayName("Health")
			.description("Put a totem in your offhand when your health (with absorption) is at or below this.")
			.defaultValue(10.0f).minValue(1.0f).maxValue(20.0f).step(1.0f).build();

	private final FloatSetting crystalRadiusTrigger = FloatSetting.builder().id("autototem_crystal_radius")
			.displayName("Crystal Radius")
			.description("An end crystal spawning within this many blocks makes it put a totem in your offhand.")
			.defaultValue(6.0f).minValue(1.0f).maxValue(10.0f).step(1.0f).build();

	private final BooleanSetting alwaysKeep = BooleanSetting.builder().id("autototem_always").displayName("Always Keep")
			.description("Keep a totem in your offhand at all times, not only when a trigger fires.")
			.defaultValue(true).build();

	private final FloatSetting delay = FloatSetting.builder().id("autototem_delay").displayName("Re-Totem Delay")
			.description("Ticks to wait before swapping a new totem in (20 ticks = 1 second).").defaultValue(0f)
			.minValue(0f).maxValue(10f).step(1f).build();

	private final FloatSetting hotbarSlot = FloatSetting.builder().id("autototem_hotbar_slot")
			.displayName("Hotbar Slot").description("The hotbar slot (1-9) the totem is placed in on its way to the offhand.")
			.defaultValue(9f).minValue(1f).maxValue(9f).step(1f).build();

	private final BooleanSetting doubleTotem = BooleanSetting.builder().id("autototem_double")
			.displayName("Double Totem")
			.description("Keep a spare totem in the hotbar slot. After a pop it goes straight to the offhand, then the hotbar slot is refilled.")
			.defaultValue(false).build();

	private final BooleanSetting mainHand = BooleanSetting.builder().id("autototem_mainhand").displayName("Mainhand")
			.description("Hold the totem in your main hand instead of the offhand.").defaultValue(false).build();

	private int wait = -1; // -1 = nothing pending
	private boolean popped, crystalNear;
	private int stageCooldown;

	public AutoTotem() {
		super("AutoTotem");

		setCategory(Category.of("Combat"));
		setDescription("Keeps a totem in your offhand, with silent inventory swaps, a re-totem delay and double totem.");

		addSetting(healthTrigger);
		addSetting(crystalRadiusTrigger);
		addSetting(alwaysKeep);
		addSetting(delay);
		addSetting(hotbarSlot);
		addSetting(doubleTotem);
		addSetting(mainHand);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(ReceivePacketListener.class, this);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(ReceivePacketListener.class, this);
		wait = -1;
		popped = crystalNear = false;
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onReceivePacket(ReceivePacketEvent event) {
		if (MC.player == null || MC.level == null)
			return;
		if (event.GetPacket() instanceof ClientboundEntityEventPacket ev) {
			if (ev.getEventId() == EntityEvent.PROTECTED_FROM_DEATH && ev.getEntity(MC.level) == MC.player)
				popped = true;
		} else if (event.GetPacket() instanceof ClientboundAddEntityPacket add && add.getType() == EntityTypes.END_CRYSTAL) {
			double r = crystalRadiusTrigger.getValue();
			if (MC.player.distanceToSqr(add.getX(), add.getY(), add.getZ()) < r * r)
				crystalNear = true;
		}
	}

	private int hotbarIndex() {
		return Math.round(hotbarSlot.getValue()) - 1;
	}

	private boolean isTotem(int invIndex) {
		return MC.player.getInventory().getItem(invIndex).is(Items.TOTEM_OF_UNDYING);
	}

	/** Inventory index (0-8 hotbar, 9-35 main) to the slot number the inventory menu uses. */
	private static int menuSlot(int invIndex) {
		return invIndex < 9 ? 36 + invIndex : invIndex;
	}

	private void click(int slot, int button) {
		MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, slot, button, ContainerInput.SWAP,
				MC.player);
	}

	/** First totem that is not in the chosen hotbar slot, or -1. */
	private int findSpare() {
		int hb = hotbarIndex();
		for (int i = 9; i <= 35; i++)
			if (isTotem(i))
				return i;
		for (int i = 0; i < 9; i++)
			if (i != hb && isTotem(i))
				return i;
		return -1;
	}

	/** Step 2: bring a totem from the inventory into the chosen hotbar slot. */
	private boolean stage() {
		int hb = hotbarIndex();
		if (isTotem(hb))
			return true;
		int from = findSpare();
		if (from < 0)
			return false;
		click(menuSlot(from), hb);
		return true;
	}

	/** Step 3: hotbar slot to the offhand (the offhand's old item lands in the hotbar slot). */
	private void toOffhand() {
		click(menuSlot(hotbarIndex()), 40);
	}

	private boolean hasTotemInHand() {
		if (mainHand.getValue())
			return MC.player.getMainHandItem().is(Items.TOTEM_OF_UNDYING);
		return MC.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
	}

	private boolean triggered() {
		if (alwaysKeep.getValue() || popped || crystalNear)
			return true;
		return MC.player.getHealth() + MC.player.getAbsorptionAmount() <= healthTrigger.getValue();
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.level == null || MC.gameMode == null)
			return;
		// Leave things alone while you have a chest or similar open, its slots would not line up.
		if (MC.player.containerMenu != MC.player.inventoryMenu)
			return;
		if (stageCooldown > 0)
			stageCooldown--;

		if (hasTotemInHand()) {
			wait = -1;
			popped = false;
			crystalNear = false;
			// Double Totem: keep the spare staged in the hotbar slot.
			if (doubleTotem.getValue() && stageCooldown == 0 && !isTotem(hotbarIndex())) {
				stage();
				stageCooldown = 10;
			}
			return;
		}

		if (!triggered())
			return;

		if (wait < 0)
			wait = Math.round(delay.getValue());
		if (wait > 0) {
			wait--;
			return;
		}

		boolean spareReady = isTotem(hotbarIndex());
		if (!spareReady && findSpare() < 0)
			return; // no totems at all

		if (mainHand.getValue()) {
			// Main hand: stage it in the hotbar slot and select that slot.
			if (stage())
				swap(hotbarIndex(), false);
		} else if (doubleTotem.getValue() && spareReady) {
			// Skip steps 1-2: the spare is already in the hotbar, so it goes straight over,
			// then the hotbar slot is refilled.
			toOffhand();
			stage();
		} else {
			// Normal order: inventory -> hotbar slot -> offhand.
			if (stage())
				toOffhand();
		}
		wait = -1;
		popped = false;
		crystalNear = false;
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
