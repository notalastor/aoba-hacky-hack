package net.aoba.module;

import java.util.function.Predicate;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.StringSetting;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

/** A module that works once a tick, with the usual settings and item helpers. */
public abstract class TickModule extends Module implements TickListener {
	protected TickModule(String name, String category, String description) {
		super(name);
		setCategory(Category.of(category));
		setDescription(description);
	}

	protected abstract void tick();

	protected void start() {
	}

	protected void stop() {
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		start();
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		stop();
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player != null && MC.level != null && MC.gameMode != null)
			tick();
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}

	/** Says why and turns off. */
	protected void finish(String why) {
		if (why != null)
			sendChatMessage(getName() + ": " + why);
		state.setValue(false);
	}

	protected FloatSetting number(String key, String label, float value, float min, float max, float step) {
		FloatSetting setting = FloatSetting.builder().id(getName().toLowerCase() + "_" + key).displayName(label)
				.defaultValue(value).minValue(min).maxValue(max).step(step).build();
		addSetting(setting);
		return setting;
	}

	protected BooleanSetting flag(String key, String label, boolean value) {
		BooleanSetting setting = BooleanSetting.builder().id(getName().toLowerCase() + "_" + key).displayName(label)
				.defaultValue(value).build();
		addSetting(setting);
		return setting;
	}

	protected StringSetting text(String key, String label, String value) {
		StringSetting setting = StringSetting.builder().id(getName().toLowerCase() + "_" + key).displayName(label)
				.defaultValue(value).build();
		addSetting(setting);
		return setting;
	}

	/** The first hotbar slot that matches, or -1. */
	protected static int hotbar(Predicate<ItemStack> wanted) {
		for (int i = 0; i < 9; i++)
			if (wanted.test(MC.player.getInventory().getItem(i)))
				return i;
		return -1;
	}

	protected static void useHeld() {
		ItemStack stack = MC.player.getMainHandItem();
		var swing = stack.getInteractAnimation();
		if (MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND) instanceof InteractionResult.Success success
				&& success.swingSource() == InteractionResult.SwingSource.PREDICTED)
			MC.player.swing(InteractionHand.MAIN_HAND, swing, false);
	}
}
