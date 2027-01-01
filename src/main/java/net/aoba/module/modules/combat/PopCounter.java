package net.aoba.module.modules.combat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.aoba.Aoba;
import net.aoba.event.events.ReceivePacketEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.ReceivePacketListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Says in chat (only to you) how many totems each player has used up, and what they eat or drink. */
public class PopCounter extends Module implements TickListener, ReceivePacketListener {
	private final Map<UUID, Integer> pops = new HashMap<>();

	private final BooleanSetting eating = BooleanSetting.builder().id("popcounter_eating")
			.displayName("Eating And Potions")
			.description("Also say when a player finishes a golden apple, chorus fruit or potion.").defaultValue(true)
			.build();
	/** What each player is in the middle of using, and for how many ticks. */
	private final Map<UUID, ItemStack> using = new HashMap<>();
	private final Map<UUID, Integer> usedFor = new HashMap<>();

	public PopCounter() {
		super("PopCounter");
		setCategory(Category.of("Combat"));
		setDescription("Counts the totems nearby players pop and reports what they eat. Only you see it.");
		addSetting(eating);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(ReceivePacketListener.class, this);
		pops.clear();
		using.clear();
		usedFor.clear();
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(ReceivePacketListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onReceivePacket(ReceivePacketEvent event) {
		if (!(event.GetPacket() instanceof ClientboundEntityEventPacket packet)
				|| packet.getEventId() != EntityEvent.PROTECTED_FROM_DEATH)
			return;
		// Packets arrive off the client thread.
		MC.execute(() -> {
			if (MC.level == null || !(packet.getEntity(MC.level) instanceof Player player) || player == MC.player)
				return;
			int count = pops.merge(player.getUUID(), 1, Integer::sum);
			sendChatMessage(player.getName().getString() + " popped " + count + (count == 1 ? " totem." : " totems."));
		});
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.level == null) {
			pops.clear();
			return;
		}
		if (eating.getValue())
			MC.level.players().forEach(this::watch);
		for (Player player : MC.level.players()) {
			Integer count = pops.get(player.getUUID());
			if (count != null && player.isDeadOrDying()) {
				sendChatMessage(player.getName().getString() + " died after " + count
						+ (count == 1 ? " totem." : " totems."));
				pops.remove(player.getUUID());
			}
		}
	}

	private void watch(Player player) {
		if (player == MC.player)
			return;
		UUID id = player.getUUID();
		if (player.isUsingItem()) {
			using.put(id, player.getUseItem().copy());
			usedFor.merge(id, 1, Integer::sum);
			return;
		}
		ItemStack stack = using.remove(id);
		Integer ticks = usedFor.remove(id);
		// Stopping early means nothing was swallowed; allow a little for lag.
		if (stack == null || ticks == null || !player.isAlive() || ticks < stack.getUseDuration(player) - 6)
			return;
		if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE) || stack.is(Items.CHORUS_FRUIT)
				|| stack.is(Items.POTION))
			sendChatMessage(player.getName().getString() + " finished: " + stack.getHoverName().getString() + ".");
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
