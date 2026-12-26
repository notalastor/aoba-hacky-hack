package net.aobatest;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import io.netty.channel.embedded.EmbeddedChannel;
import net.aoba.Aoba;
import net.aoba.managers.rotation.RotationMode;
import net.aoba.module.Module;
import net.aoba.settings.Setting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class CombatTest implements FabricClientGameTest {
	private ClientGameTestContext context;
	private TestSingleplayerContext world;
	private ServerPlayer dummy;

	private static void log(String s) {
		System.out.println("PROBE " + s);
		System.out.flush();
	}

	private static void vulnerable(net.minecraft.world.entity.Entity e) {
		try {
			var field = net.minecraft.world.entity.Entity.class.getDeclaredField("invulnerableTime");
			field.setAccessible(true);
			field.setInt(e, 0);
		} catch (ReflectiveOperationException x) {
			throw new RuntimeException(x);
		}
	}

	private void cmd(String c) {
		world.getServer().runCommand(c);
	}

	@SuppressWarnings("unchecked")
	private static <T> void set(Module module, String id, T value) {
		for (Setting<?> s : module.getSettings())
			if (s.ID.equals(id) || s.ID.equals(id + "_v2")) {
				((Setting<T>) s).setValue(value);
				return;
			}
		log("NO SETTING " + id);
	}

	private static void enable(Module module, boolean on) {
		module.state.setValue(on);
	}

	private static int count(Minecraft client, net.minecraft.world.item.Item item) {
		int n = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack stack = client.player.getInventory().getItem(i);
			if (stack.is(item))
				n += stack.getCount();
		}
		return n;
	}

	/** Disables everything and rebuilds the arena. Player at x=0.5, facing east. */
	private void reset(float yaw, float pitch) {
		context.runOnClient(client -> {
			var m = Aoba.getInstance().moduleManager;
			for (Module module : new Module[] { m.killaura, m.autocrystal, m.autoanchor, m.triggerbot })
				enable(module, false);
			Aoba.getInstance().rotationManager.setGoal(null);
		});
		cmd("kill @e[type=!player]");
		cmd("fill -10 101 -10 10 108 10 air");
		cmd("fill -10 100 -10 10 100 10 obsidian");
		cmd("tp @a[name=!Dummy] 0.5 101 0.5 " + yaw + " " + pitch);
		cmd("effect give @a instant_health 1 10");
		cmd("effect give @a saturation 1 10");
		cmd("clear @a");
		cmd("effect clear @a");
		cmd("item replace entity @a[name=!Dummy] weapon.offhand with air");
		cmd("tp Dummy 30.5 101 30.5");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(8));
		context.waitTicks(30);
	}

	private void placeDummy(double x, double z) {
		cmd("tp Dummy " + x + " 101 " + z);
		world.getServer().runOnServer(server -> {
			dummy.setHealth(1000);
			vulnerable(dummy);
		});
		context.waitTicks(20);
	}

	private void zombie(double x) {
		cmd("summon zombie " + x + " 101 0.5 {NoAI:1b,PersistenceRequired:1b,attributes:[{id:\"minecraft:max_health\",base:1000}],Health:1000f}");
		context.waitTicks(20);
	}

	private float zombieHealth() {
		return world.getServer().computeOnServer(server -> {
			for (var e : server.overworld().getAllEntities())
				if (e.getType() == EntityTypes.ZOMBIE && e instanceof LivingEntity living && living.getMaxHealth() > 500
					&& living.isAlive())
					return living.getHealth();
			return -1f;
		});
	}

	private void killAura(String name, float yaw, double distance, RotationMode mode, boolean raycast) {
		reset(yaw, 10);
		zombie(0.5 + distance);
		float before = zombieHealth();
		context.runOnClient(client -> {
			Module m = Aoba.getInstance().moduleManager.killaura;
			set(m, "killaura_target_entities", Set.of(EntityTypes.ZOMBIE));
			set(m, "killaura_rotation_mode", mode);
			set(m, "killaura_use_raycast", raycast);
			enable(m, true);
		});
		int swings = 0;
		boolean ready = true;
		for (int i = 0; i < 100; i++) {
			context.waitTicks(1);
			boolean now = context.computeOnClient(client -> client.player.getAttackStrengthScale(0) == 1);
			if (ready && !now)
				swings++;
			ready = now;
		}
		log(name + " dist=" + distance + " mode=" + mode + " raycast=" + raycast + " -> swings=" + swings
				+ " damage=" + (before - zombieHealth()));
	}

	private void crystal(String name, RotationMode mode, boolean raycast, int ticks, boolean nolimit) {
		reset(-90, 30);
		if (nolimit) {
			armor("@a[name=!Dummy]");
			cmd("effect give @a[name=!Dummy] resistance infinite 3");
		}
		cmd("item replace entity @a[name=!Dummy] hotbar.0 with end_crystal 64");
		placeDummy(3.5, 0.5);
		log(name + " start mode=" + mode + " raycast=" + raycast);
		context.runOnClient(client -> {
			Module m = Aoba.getInstance().moduleManager.autocrystal;
			set(m, "autocrystal_rotation_mode", mode);
			set(m, "autocrystal_use_raycast", raycast);
			set(m, "autocrystal_anti_suicide", !nolimit);
			enable(m, true);
		});
		watch(name, ticks, Items.END_CRYSTAL, null);
	}

	private void anchor(String name, RotationMode mode, boolean raycast, int ticks, boolean nolimit) {
		reset(-90, 30);
		if (nolimit) {
			armor("@a[name=!Dummy]");
			cmd("effect give @a[name=!Dummy] resistance infinite 3");
		}
		cmd("item replace entity @a[name=!Dummy] hotbar.0 with respawn_anchor 64");
		cmd("item replace entity @a[name=!Dummy] hotbar.1 with glowstone 64");
		placeDummy(3.5, 0.5);
		log(name + " start mode=" + mode + " raycast=" + raycast);
		context.runOnClient(client -> {
			Module m = Aoba.getInstance().moduleManager.autoanchor;
			set(m, "autoanchor_rotation_mode", mode);
			set(m, "autoanchor_use_raycast", raycast);
			set(m, "autoanchor_anti_suicide", !nolimit);
			enable(m, true);
		});
		watch(name, ticks, Items.RESPAWN_ANCHOR, Items.GLOWSTONE);
	}

	private static String scene(Minecraft client) {
		StringBuilder out = new StringBuilder("player=" + client.player.blockPosition().toShortString() + " look="
				+ (int) client.player.getYRot() + "/" + (int) client.player.getXRot() + " slot="
				+ client.player.getInventory().getSelectedSlot());
		for (var pos : net.minecraft.core.BlockPos.betweenClosed(-6, 101, -6, 8, 104, 6)) {
			var state = client.level.getBlockState(pos);
			if (state.is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR))
				out.append(" anchor[").append(pos.toShortString()).append(" c=")
						.append(state.getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE)).append(']');
			else if (state.is(net.minecraft.world.level.block.Blocks.FIRE))
				out.append(" fire[").append(pos.toShortString()).append(']');
			else if (state.is(net.minecraft.world.level.block.Blocks.GLOWSTONE))
				out.append(" glow[").append(pos.toShortString()).append(']');
		}
		if (client.hitResult instanceof net.minecraft.world.phys.BlockHitResult b)
			out.append(" aim=").append(b.getBlockPos().toShortString()).append('/').append(b.getDirection());
		return out.toString();
	}

	/** Watches the dummy's and the player's health tick by tick, healing the dummy after each hit. */
	private void watch(String name, int ticks, net.minecraft.world.item.Item first, net.minecraft.world.item.Item second) {
		int hits = 0, firstHit = -1;
		float dealt = 0, taken = 0, biggest = 0;
		float self = context.computeOnClient(client -> client.player.getHealth());
		for (int i = 0; i < ticks; i++) {
			context.waitTicks(1);
			float hp = world.getServer().computeOnServer(server -> {
				float h = dummy.getHealth();
				if (h < 1000) {
					dummy.setHealth(1000);
					vulnerable(dummy);
				}
				return h;
			});
			if (hp < 1000) {
				hits++;
				dealt += 1000 - hp;
				biggest = Math.max(biggest, 1000 - hp);
				if (firstHit < 0)
					firstHit = i;
				world.getServer().runCommand("tp Dummy 3.5 101 0.5");
				// Explosions throw us around; go back to the same spot each time.
				if (hits % 1 == 0)
					world.getServer().runCommand("tp @a[name=!Dummy] 0.5 101 0.5");
			}
			// Knockback would slide us out of reach; hold the spot.
			if (context.computeOnClient(client -> Math.abs(client.player.getX() - 0.5) > 0.6
					|| Math.abs(client.player.getZ() - 0.5) > 0.6))
				world.getServer().runCommand("tp @a[name=!Dummy] 0.5 101 0.5");
			float now = context.computeOnClient(client -> client.player.getHealth());
			if (now < self)
				taken += self - now;
			if (now < 12) {
				cmd("effect give @a[name=!Dummy] instant_health 1 10");
				context.waitTicks(1);
				now = context.computeOnClient(client -> client.player.getHealth());
			}
			self = now;
			if (second == null && i % 5 == 4 && i < 90)
				log(name + " t" + i + " " + context.computeOnClient(client -> {
					StringBuilder out = new StringBuilder("player=" + client.player.position() + " look="
							+ (int) client.player.getYRot() + "/" + (int) client.player.getXRot() + " dummy="
							+ client.level.players().stream().filter(p -> p != client.player)
									.map(p -> p.position().toString()).toList());
					for (var e : client.level.entitiesForRendering())
						if (e instanceof net.minecraft.world.entity.boss.enderdragon.EndCrystal)
							out.append(" crystal").append(e.blockPosition().toShortString());
					return out.toString();
				}) + " have=" + context.computeOnClient(client -> count(client, first)));
			if (second != null && i % 20 == 19)
				log(name + " t" + i + " " + context.computeOnClient(CombatTest::scene));
		}
		String used = context.computeOnClient(client -> "used1=" + (64 - count(client, first))
				+ (second == null ? "" : " used2=" + (64 - count(client, second))));
		log(name + " dummy alive=" + world.getServer().computeOnServer(server -> dummy.isAlive()) + " at "
				+ world.getServer().computeOnServer(server -> dummy.position().toString()));
		log(name + " -> ticks=" + ticks + " hits=" + hits + " firstHitTick=" + firstHit + " dealt=" + dealt
				+ " biggest=" + biggest + " selfDamage=" + taken + " " + used);
		context.takeScreenshot(name);
	}

	private void spawnDummy() {
		dummy = world.getServer().computeOnServer(server -> {
			CommonListenerCookie cookie = CommonListenerCookie
					.createInitial(new GameProfile(UUID.randomUUID(), "Dummy"), false);
			ServerPlayer p = new ServerPlayer(server, server.overworld(), cookie.gameProfile(),
					cookie.clientInformation());
			Connection connection = new Connection(PacketFlow.SERVERBOUND);
			new EmbeddedChannel(connection);
			server.getPlayerList().placeNewPlayer(connection, p, cookie);
			for (Method method : p.connection.getClass().getMethods()) {
				Class<?>[] types = method.getParameterTypes();
				if (types.length == 1 && types[0].getSimpleName().contains("PlayerLoaded")) {
					try {
						var make = types[0].getDeclaredConstructors()[0];
						make.setAccessible(true);
						method.invoke(p.connection, make.newInstance(new Object[make.getParameterCount()]));
						log("dummy marked loaded via " + method.getName());
					} catch (ReflectiveOperationException e) {
						log("loaded failed " + e);
					}
				}
			}
			return p;
		});
		context.waitTicks(100);
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		context.getInput().resizeWindow(1280, 720);
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).create()) {
			this.world = world;
			context.waitTicks(100);
			cmd("difficulty normal");
			cmd("time set midnight");
			cmd("gamerule spawn_mobs false");
			cmd("gamerule natural_health_regeneration false");
			cmd("gamemode creative @a");
			cmd("tp @a 0.5 101 0.5");
			cmd("fill -10 100 -10 10 100 10 obsidian");
			context.waitTicks(60);
			cmd("gamemode survival @a");
			spawnDummy();
			cmd("gamemode survival Dummy");
			cmd("attribute Dummy minecraft:max_health base set 1000");
			world.getServer().runOnServer(server -> dummy.setHealth(1000));
			placeDummy(3.5, 0.5);
			cmd("damage Dummy 3");
			context.waitTicks(5);
			log("dummy check health=" + world.getServer().computeOnServer(server -> dummy.getHealth())
					+ " seenByClient=" + context.computeOnClient(client -> client.level.players().size() + " npc="
							+ client.level.players().stream().filter(p -> p != client.player)
									.map(net.aoba.utils.entity.EntityUtils::isNPC).toList()));

			killAura("K1-facing", -90, 2.5, RotationMode.NONE, true);
			killAura("K2-turned-away", 90, 2.5, RotationMode.NONE, true);
			killAura("K3-turned-away-instant", 90, 2.5, RotationMode.INSTANT, true);
			killAura("K4-turned-away-smooth", 90, 2.5, RotationMode.SMOOTH, true);
			killAura("K5-too-far", -90, 4.2, RotationMode.NONE, true);
			killAura("K6-too-far-noraycast", -90, 4.2, RotationMode.NONE, false);

			reset(-90, 0);
			zombie(3.0);
			context.runOnClient(client -> {
				Module m = Aoba.getInstance().moduleManager.triggerbot;
				set(m, "triggerbot_target_entities", Set.of(EntityTypes.ZOMBIE));
				enable(m, true);
			});
			float before = zombieHealth();
			context.waitTicks(100);
			log("T1 triggerbot damage=" + (before - zombieHealth()));

			accuracy("D1-no-armor", false);
			accuracy("D2-protection-netherite", true);
			crystal("C1-instant", RotationMode.INSTANT, true, 100, false);
			crystal("C3-armored-nolimit", RotationMode.INSTANT, true, 200, true);
			crystal("C4-armored-nolimit-noraycast", RotationMode.NONE, false, 200, true);
			anchor("A1-instant", RotationMode.INSTANT, true, 300, false);
			anchor("A2-armored-nolimit", RotationMode.INSTANT, true, 300, true);
			// Two combat modules at once used to clear each other's rotation.
			reset(-90, 30);
			zombie(3.0);
			context.runOnClient(client -> {
				var m = Aoba.getInstance().moduleManager;
				set(m.autocrystal, "autocrystal_rotation_mode", RotationMode.INSTANT);
				set(m.killaura, "killaura_target_entities", Set.of(EntityTypes.ZOMBIE));
				set(m.killaura, "killaura_rotation_mode", RotationMode.INSTANT);
				enable(m.autocrystal, true);
				enable(m.killaura, true);
			});
			float start = zombieHealth();
			context.waitTicks(100);
			log("X3 crystal + killaura together, damage=" + (start - zombieHealth()));
			extra();
			nether();
		}
		log("done");
	}

	private void armor(String who) {
		String[] slots = { "head", "chest", "legs", "feet" };
		String[] items = { "netherite_helmet", "netherite_chestplate", "netherite_leggings", "netherite_boots" };
		for (int i = 0; i < 4; i++)
			cmd("item replace entity " + who + " armor." + slots[i] + " with " + items[i] + "[enchantments={protection:4}]");
		for (int i = 0; i < 3; i++) {
			context.waitTicks(1);
			world.getServer().runOnServer(server -> dummy.doTick());
		}
	}

	/** Predicted crystal damage against what the server really deals. */
	private void accuracy(String name, boolean armored) {
		for (double x : new double[] { 4.5, 6.5, 8.5 }) {
			reset(-90, 0);
			placeDummy(3.5, 0.5);
			if (armored)
				armor("Dummy");
			cmd("tp @a[name=!Dummy] -9.5 101 0.5");
			cmd("summon end_crystal " + x + " 101 0.5");
			context.waitTicks(40);
			double predicted = context.computeOnClient(client -> (double) net.aoba.utils.entity.DamageUtils.crystalDamage(
					client.level.players().stream().filter(p -> p != client.player).findFirst().orElseThrow(),
					new net.minecraft.world.phys.Vec3(x, 101, 0.5)));
			world.getServer().runOnServer(server -> {
				dummy.setHealth(1000);
				vulnerable(dummy);
			});
			cmd("damage @e[type=end_crystal,limit=1] 1");
			context.waitTicks(1);
			float actual = 1000 - world.getServer().computeOnServer(server -> dummy.getHealth());
			log(name + " crystal " + (x - 3.5) + " blocks away: predicted=" + predicted + " actual=" + actual);
		}
		cmd("clear Dummy");
	}

	private void nether() {
		reset(-90, 30);
		cmd("execute in the_nether run forceload add -16 -16 16 16");
		cmd("execute in the_nether run tp @a[name=!Dummy] 0.5 101 0.5 -90 30");
		context.waitTicks(100);
		cmd("execute in the_nether run fill -6 100 -6 6 100 6 obsidian");
		cmd("execute in the_nether run fill -6 101 -6 6 104 6 air");
		cmd("execute in the_nether run tp @a[name=!Dummy] 0.5 101 0.5 -90 30");
		cmd("execute in the_nether run summon zombie 3.5 101 0.5 {NoAI:1b,PersistenceRequired:1b}");
		cmd("item replace entity @a[name=!Dummy] hotbar.0 with respawn_anchor 64");
		cmd("item replace entity @a[name=!Dummy] hotbar.1 with glowstone 64");
		context.waitTicks(40);
		context.runOnClient(client -> {
			Module m = Aoba.getInstance().moduleManager.autoanchor;
			set(m, "autoanchor_target_mobs", true);
			set(m, "autoanchor_anti_suicide", false);
			set(m, "autoanchor_rotation_mode", RotationMode.INSTANT);
			enable(m, true);
		});
		context.waitTicks(100);
		log("N1 nether: anchors used=" + context.computeOnClient(client -> (64 - count(client, Items.RESPAWN_ANCHOR))
				+ " dimension=" + client.level.dimension()));
	}

	private void extra() {
		reset(-90, 30);
		context.runOnClient(client -> {
			try {
				Aoba.getInstance().rotationManager.setGoal(null);
				Aoba.getInstance().rotationManager.getViewVector();
				log("X1 view vector with no goal: ok");
			} catch (NullPointerException e) {
				log("X1 view vector with no goal: NullPointerException");
			}
		});
		// Defaults: rotation NONE, raycast on, looking at the sky.
		reset(-90, -80);
		cmd("item replace entity @a[name=!Dummy] hotbar.0 with end_crystal 64");
		placeDummy(3.5, 0.5);
		log("X2 AutoCrystal with default settings while looking at the sky...");
		context.runOnClient(client -> {
			Module m = Aoba.getInstance().moduleManager.autocrystal;
			set(m, "autocrystal_rotation_mode", RotationMode.NONE);
			set(m, "autocrystal_use_raycast", true);
			set(m, "autocrystal_anti_suicide", true);
			enable(m, true);
		});
		context.waitTicks(100);
		log("X2 survived alive=" + context.computeOnClient(client -> client.player.isAlive()));
	}
}
