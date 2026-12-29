package net.aoba.utils.player;

import net.aoba.Aoba;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Keeps the combat modules out of the player's way. They borrow the hotbar and give it
 * back, stand aside while the player eats, mines or has a screen open, and take turns.
 */
public final class CombatHand {
	private static final Minecraft MC = Minecraft.getInstance();
	/** Ticks without an action before the player's own slot comes back. */
	private static final int RETURN_AFTER = 15, TURN = 8;

	private static int original = -1, borrowed = -1, lastUse;
	private static Object owner;
	private static int ownedAt;

	private CombatHand() {
	}

	/** True when the player is doing something a module must not interrupt. */
	public static boolean busy() {
		if (MC.player == null || MC.level == null || !MC.player.isAlive() || MC.player.isSpectator())
			return true;
		// AutoMine's digging gives way to a fight; the player's own digging does not.
		boolean digging = MC.gameMode.isDestroying() && !Aoba.getInstance().moduleManager.automine.isMining();
		if (Priority.containerOpen() || MC.player.isUsingItem() || digging || Priority.blocked(Priority.FIGHT))
			return true;
		if (wantsToEat() || wantsToThrow()) {
			giveBack();
			return true;
		}
		return false;
	}

	/** Throwing something by hand must go where the player looks, not where the aura aims. */
	private static boolean wantsToThrow() {
		if (!MC.options.keyUse.isDown())
			return false;
		ItemStack main = original >= 0 ? MC.player.getInventory().getItem(original) : MC.player.getMainHandItem();
		return main.is(Items.ENDER_PEARL) || main.is(Items.WIND_CHARGE) || main.is(Items.EXPERIENCE_BOTTLE)
				|| main.is(Items.SPLASH_POTION) || main.is(Items.FIREWORK_ROCKET);
	}

	private static boolean wantsToEat() {
		if (!MC.options.keyUse.isDown())
			return false;
		ItemStack main = original >= 0 ? MC.player.getInventory().getItem(original) : MC.player.getMainHandItem();
		return main.has(DataComponents.CONSUMABLE) || MC.player.getOffhandItem().has(DataComponents.CONSUMABLE);
	}

	/** False while another module is in the middle of its own sequence. */
	public static boolean free(Object module) {
		int since = MC.player.tickCount - ownedAt;
		return owner == null || owner == module || since < 0 || since > TURN;
	}

	public static void claim(Object module) {
		Priority.claim(Priority.FIGHT, 10);
		owner = module;
		ownedAt = MC.player.tickCount;
	}

	public static void borrow(int slot) {
		if (slot < 0 || slot > 8)
			return;
		int current = MC.player.getInventory().getSelectedSlot();
		// Anything we didn't select ourselves is the player's own choice.
		if (original < 0 || current != borrowed)
			original = current;
		MC.player.getInventory().setSelectedSlot(slot);
		borrowed = slot;
		keep();
	}

	/** Done with its turn early, so the next step of a combo can follow at once. */
	public static void release(Object module) {
		if (owner == module)
			owner = null;
	}

	/** Still in use: don't give the slot back yet. */
	public static void keep() {
		lastUse = MC.player.tickCount;
	}

	/** Called every tick by the modules that borrow. */
	public static void tick() {
		if (original < 0 || MC.player == null)
			return;
		int since = MC.player.tickCount - lastUse;
		if (since < 0 || since > RETURN_AFTER)
			giveBack();
		else if (MC.player.getInventory().getSelectedSlot() != borrowed)
			original = -1;
	}

	public static void giveBack() {
		if (original >= 0 && MC.player != null && MC.player.getInventory().getSelectedSlot() == borrowed)
			MC.player.getInventory().setSelectedSlot(original);
		original = -1;
	}
}
