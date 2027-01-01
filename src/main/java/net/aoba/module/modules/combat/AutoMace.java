package net.aoba.module.modules.combat;

import net.aoba.Aoba;
import net.aoba.event.events.StartAttackEvent;
import net.aoba.event.listeners.StartAttackListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.FindItemResult;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;

/** A hit made while falling is made with the mace, then your item comes back. */
public class AutoMace extends Module implements StartAttackListener {
	private final FloatSetting minFall = FloatSetting.builder().id("automace_fall").displayName("Min Fall")
			.description("How far you must have fallen, in blocks, for a hit to use the mace.").defaultValue(2f)
			.minValue(1.5f).maxValue(20f).step(0.5f).build();

	public AutoMace() {
		super("AutoMace");
		setCategory(Category.of("Combat"));
		setDescription("Swaps to your mace for hits made while falling.");
		addSetting(minFall);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(StartAttackListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(StartAttackListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onStartAttack(StartAttackEvent event) {
		if (!(event.getTarget() instanceof LivingEntity target) || Friends.is(target))
			return;
		if (MC.player.onGround() || MC.player.isFallFlying() || MC.player.fallDistance < minFall.getValue()
				|| MC.player.getMainHandItem().is(Items.MACE))
			return;
		// A raised shield is the axe's job first.
		if (target.isBlocking() && Aoba.getInstance().moduleManager.shieldBreaker.state.getValue())
			return;
		FindItemResult mace = findInHotbar(Items.MACE);
		if (!mace.found() || !mace.isHotbar() || !swap(mace.slot(), true))
			return;
		event.cancel();
		// Not InteractionUtils.attack: that would fire this event again.
		MC.gameMode.attack(MC.player, target);
		MC.player.swing(InteractionHand.MAIN_HAND, MC.player.getMainHandItem().getAttackAnimation(), false);
		MC.player.connection.send(ServerboundPunchPacket.INSTANCE);
		swapBack();
	}
}
