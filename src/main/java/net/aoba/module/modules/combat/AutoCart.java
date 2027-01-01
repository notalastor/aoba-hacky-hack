package net.aoba.module.modules.combat;

import net.aoba.module.TickModule;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.entity.DamageUtils;
import net.aoba.utils.player.CombatHand;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Rail, TNT minecart, then a flaming arrow into it. One key press, one cart. */
public class AutoCart extends TickModule {
	private final FloatSetting range = number("range", "Target Range", 4.5f, 3f, 5f, 0.5f);
	private final FloatSetting draw = number("draw", "Draw Ticks", 14f, 5f, 20f, 1f);
	private int step, ticks, previous;
	private BlockPos rail;

	public AutoCart() {
		super("AutoCart", "Combat", "Bind a key: TNT cart on the closest player, lit with a Flame bow.");
	}

	@Override
	protected void start() {
		step = ticks = 0;
		previous = -1;
	}

	@Override
	protected void stop() {
		if (MC.player != null) {
			MC.options.keyUse.setDown(false);
			if (previous >= 0)
				swap(previous, false);
		}
	}

	private static boolean flameBow(ItemStack stack) {
		return stack.is(Items.BOW)
				&& stack.getEnchantments().keySet().stream().anyMatch(e -> e.is(Enchantments.FLAME));
	}

	/** At the cart, a little high to make up for the arrow's drop. */
	private void aim() {
		Vec3 cart = Vec3.atBottomCenterOf(rail).add(0, 0.4, 0);
		double power = Math.min(1, (Math.pow(draw.getValue() / 20, 2) + draw.getValue() / 10) / 3);
		double time = cart.distanceTo(MC.player.getEyePosition()) / (power * 3);
		Aiming.at(cart.add(0, 0.025 * time * time, 0));
	}

	@Override
	protected void tick() {
		int rails = hotbar(s -> s.is(Items.RAIL) || s.is(Items.POWERED_RAIL) || s.is(Items.DETECTOR_RAIL)
				|| s.is(Items.ACTIVATOR_RAIL));
		int cart = hotbar(s -> s.is(Items.TNT_MINECART));
		int bow = hotbar(AutoCart::flameBow);
		if (step == 0) {
			AbstractClientPlayer target = CombatTargets.nearest(range.getValue());
			if (target == null || rails < 0 || cart < 0 || bow < 0
					|| !find(s -> s.getItem() instanceof net.minecraft.world.item.ArrowItem).found()) {
				finish(target == null ? "no player in range." : "needs rails, a TNT minecart, a Flame bow and arrows.");
				return;
			}
			if (target.distanceTo(MC.player) < 2.5) {
				finish("too close, the blast would hit you.");
				return;
			}
			rail = target.blockPosition();
			// The cart blows up about as hard as a crystal.
			float self = DamageUtils.crystalDamage(MC.player, Vec3.atBottomCenterOf(rail).add(0, 0.4, 0));
			if (self >= MC.player.getHealth() + MC.player.getAbsorptionAmount()
					&& !MC.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
				finish("that blast would kill you. Wear armor, hold a totem or get cover.");
				return;
			}
			previous = MC.player.getInventory().getSelectedSlot();
			CombatHand.giveBack();
			swap(rails, false);
			Aiming.at(Vec3.atBottomCenterOf(rail));
			step = 1;
		} else if (step == 1) {
			if (!(MC.level.getBlockState(rail).getBlock() instanceof BaseRailBlock)) {
				BlockPos floor = rail.below();
				InteractionUtils.interactBlock(new BlockHitResult(Vec3.atBottomCenterOf(rail), Direction.UP, floor, false),
						InteractionHand.MAIN_HAND);
			}
			step = 2;
		} else if (step == 2) {
			if (!(MC.level.getBlockState(rail).getBlock() instanceof BaseRailBlock) || cart < 0) {
				finish("the rail could not be placed there.");
				return;
			}
			swap(cart, false);
			InteractionUtils.interactBlock(
					new BlockHitResult(Vec3.atBottomCenterOf(rail).add(0, 0.1, 0), Direction.UP, rail, false),
					InteractionHand.MAIN_HAND);
			step = 3;
		} else if (step == 3) {
			if (bow < 0) {
				finish(null);
				return;
			}
			swap(bow, false);
			aim();
			MC.options.keyUse.setDown(true);
			if (++ticks >= draw.getValue())
				step = 4;
		} else if (step == 4) {
			aim();
			MC.options.keyUse.setDown(false);
			step = 5;
		} else {
			finish(null);
		}
	}
}
