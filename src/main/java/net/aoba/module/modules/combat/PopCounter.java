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
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.player.Player;

/** Says in chat (only to you) how many totems each player has used up. */
public class PopCounter extends Module implements TickListener, ReceivePacketListener {
	private final Map<UUID, Integer> pops = new HashMap<>();

	public PopCounter() {
		super("PopCounter");
		setCategory(Category.of("Combat"));
		setDescription("Counts the totems nearby players pop. Only you see the messages.");
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(ReceivePacketListener.class, this);
		pops.clear();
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
		for (Player player : MC.level.players()) {
			Integer count = pops.get(player.getUUID());
			if (count != null && player.isDeadOrDying()) {
				sendChatMessage(player.getName().getString() + " died after " + count
						+ (count == 1 ? " totem." : " totems."));
				pops.remove(player.getUUID());
			}
		}
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
