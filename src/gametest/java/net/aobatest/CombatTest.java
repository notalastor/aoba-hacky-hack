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
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CameraType;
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
				if (e.getType() == EntityTypes.ZOMBIE && e instanceof LivingEntity living)
					return living.getHealth();
			return -1f;
		});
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

	private String floor = "obsidian";

	private void heal() {
		cmd("effect give @a[name=!Dummy] instant_health 1 10");
	}

	/** Damage over a stretch of play, with the game's own immunity between hits left alone. */
	private void race(String name, int ticks, net.minecraft.world.item.Item used) {
		float dealt = 0, taken = 0;
		int hits = 0, first = -1;
		float self = context.computeOnClient(client -> client.player.getHealth());
		for (int i = 0; i < ticks; i++) {
			context.waitTicks(1);
			float hp = world.getServer().computeOnServer(server -> {
				float h = dummy.getHealth();
				if (h < 1000)
					dummy.setHealth(1000);
				// The dummy has no connection ticking it, so count its immunity down as a player's would.
				return h;
			});
			if (hp < 1000) {
				hits++;
				dealt += 1000 - hp;
				if (first < 0)
					first = i;
				cmd("tp Dummy 3.5 101 0.5");
			}
			if (context.computeOnClient(client -> Math.abs(client.player.getX() - 0.5) > 0.6
					|| Math.abs(client.player.getZ() - 0.5) > 0.6 || client.player.getY() < 98))
				cmd("tp @a[name=!Dummy] 0.5 101 0.5");
			float now = context.computeOnClient(client -> client.player.getHealth());
			if (now < self)
				taken += self - now;
			if (now < 12) {
				heal();
				context.waitTicks(1);
				now = context.computeOnClient(client -> client.player.getHealth());
			}
			self = now;
		}
		String count = context.computeOnClient(client -> used == null ? "" : " left=" + count(client, used));
		log(name + " -> ticks=" + ticks + " hits=" + hits + " firstHitTick=" + first + " dealt=" + dealt
				+ " selfDamage=" + taken + count);
	}

	private static String scene(Minecraft client) {
		StringBuilder out = new StringBuilder("player=" + client.player.position() + " look="
				+ (int) client.player.getYRot() + "/" + (int) client.player.getXRot() + " slot="
				+ client.player.getInventory().getSelectedSlot() + " hp=" + client.player.getHealth());
		for (var pos : net.minecraft.core.BlockPos.betweenClosed(-6, 101, -6, 8, 104, 6)) {
			var state = client.level.getBlockState(pos);
			if (state.is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR))
				out.append(" anchor[").append(pos.toShortString()).append(" c=")
						.append(state.getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE)).append(']');
			else if (state.is(net.minecraft.world.level.block.Blocks.GLOWSTONE))
				out.append(" glow[").append(pos.toShortString()).append(']');
			else if (state.is(net.minecraft.world.level.block.Blocks.FIRE))
				out.append(" fire[").append(pos.toShortString()).append(']');
		}
		return out.toString();
	}

	private void arena(float pitch) {
		reset(-90, pitch);
		cmd("fill -10 97 -10 10 100 10 " + floor);
		placeDummy(3.5, 0.5);
	}

	private void tough() {
		armor("@a[name=!Dummy]");
		cmd("effect give @a[name=!Dummy] resistance infinite 3");
	}

	private void crystalOn(boolean nolimit) {
		context.runOnClient(client -> {
			Module m = Aoba.getInstance().moduleManager.autocrystal;
			set(m, "autocrystal_rotation_mode", RotationMode.INSTANT);
			if (nolimit)
				set(m, "autocrystal_anti_suicide", false);
			else
				set(m, "autocrystal_anti_suicide", true);
			enable(m, true);
		});
	}

	private void anchorOn(boolean nolimit) {
		context.runOnClient(client -> {
			Module m = Aoba.getInstance().moduleManager.autoanchor;
			set(m, "autoanchor_rotation_mode", RotationMode.INSTANT);
			set(m, "autoanchor_anti_suicide", !nolimit);
			enable(m, true);
		});
	}

	private void item(int slot, String what) {
		cmd("item replace entity @a[name=!Dummy] hotbar." + slot + " with " + what);
	}

	private String hands() {
		return context.computeOnClient(client -> "slot=" + client.player.getInventory().getSelectedSlot() + " held="
				+ client.player.getMainHandItem() + " using=" + client.player.isUsingItem());
	}

	/** Holds right click on golden apples while both modules have a target and everything they need. */
	private void eating() {
		arena(30);
		tough();
		item(0, "golden_apple 8");
		item(1, "end_crystal 64");
		item(2, "respawn_anchor 64");
		item(3, "glowstone 64");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(3);
		crystalOn(true);
		anchorOn(true);
		context.waitTicks(80);
		log("V1 eating with auras on: apples=" + context.computeOnClient(client -> count(client, Items.GOLDEN_APPLE))
				+ " of 8 " + hands() + " crystalsLeft="
				+ context.computeOnClient(client -> count(client, Items.END_CRYSTAL)));
		context.getInput().releaseKey(options -> options.keyUse);
	}

	/** Which slot is held once the target is gone. */
	private void handsBack() {
		arena(30);
		tough();
		item(0, "end_crystal 64");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(5));
		context.waitTicks(10);
		crystalOn(true);
		context.waitTicks(40);
		cmd("tp Dummy 30.5 101 30.5");
		context.waitTicks(40);
		log("V2 after target leaves, started on slot 5: " + hands());
	}

	/** Estimate against the real blast with a soft block in the way. */
	private void cover() {
		for (double x : new double[] { 6.5, 8.5 }) {
			arena(0);
			cmd("setblock 4 101 0 glowstone");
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
			log("D3 behind glowstone, " + (x - 3.5) + " blocks: predicted=" + predicted + " actual=" + actual);
		}
	}

	private void aura(String name, double distance) {
		reset(-90, 10);
		zombie(0.5 + distance);
		item(3, "netherite_sword");
		context.runOnClient(client -> {
			Module m = Aoba.getInstance().moduleManager.killaura;
			set(m, "killaura_target_entities", Set.of(EntityTypes.ZOMBIE));
			set(m, "killaura_rotation_mode", RotationMode.INSTANT);
			enable(m, true);
		});
		float before = zombieHealth();
		context.waitTicks(100);
		log(name + " dist=" + distance + " damage=" + (before - zombieHealth()) + " " + hands());
	}

	/** Explosions can't push us, so this measures only how fast the modules cycle. */
	private void speed() {
		arena(30);
		tough();
		cmd("attribute @a[name=!Dummy,limit=1] minecraft:explosion_knockback_resistance base set 1");
		item(0, "end_crystal 64");
		crystalOn(true);
		race("R1 crystal, no knockback", 200, Items.END_CRYSTAL);

		arena(30);
		tough();
		item(0, "respawn_anchor 64");
		item(1, "glowstone 64");
		anchorOn(true);
		race("R2 anchor, no knockback", 200, Items.RESPAWN_ANCHOR);
		cmd("attribute @a[name=!Dummy,limit=1] minecraft:explosion_knockback_resistance base set 0");
	}

	private int hits;
	private float total;

	private void show(String text) {
		cmd("title @a[name=!Dummy] actionbar \"" + text + "\"");
	}

	/** One picture per step; the game time of each is logged so the clip can play at real speed. */
	private void frame(String scene, int i) {
		context.runOnClient(client -> {
			// Explosion smoke otherwise fills the whole picture.
			try {
				var field = Minecraft.class.getDeclaredField("particleEngine");
				field.setAccessible(true);
				Object engine = field.get(client);
				var clear = engine.getClass().getDeclaredMethod("clearParticles");
				clear.setAccessible(true);
				clear.invoke(engine);
			} catch (ReflectiveOperationException e) {
				if (i == 0)
					log("particles " + e);
			}
		});
		context.takeScreenshot(TestScreenshotOptions.of(String.format("%s_%04d", scene, i)).withSize(1280, 720));
		long time = world.getServer().computeOnServer(server -> server.overworld().getGameTime());
		log("T " + scene + " " + i + " " + time);
	}

	private void fight(String scene, int frames) {
		hits = 0;
		total = 0;
		show("Hits: 0");
		for (int i = 0; i < frames; i++) {
			context.waitTicks(1);
			float hp = world.getServer().computeOnServer(server -> {
				float h = dummy.getHealth();
				if (h < 1000)
					dummy.setHealth(1000);
				return h;
			});
			if (hp < 1000) {
				hits++;
				total += 1000 - hp;
				cmd("tp Dummy 3.5 101 0.5 90 0");
				show("Hits: " + hits + "   Damage: " + Math.round(total));
			}
			if (context.computeOnClient(client -> Math.abs(client.player.getX() - 0.5) > 0.6
					|| Math.abs(client.player.getZ() - 0.5) > 0.6 || client.player.getY() < 98))
				cmd("tp @a[name=!Dummy] 0.5 101 0.5");
			if (context.computeOnClient(client -> client.player.getHealth()) < 10)
				heal();
			frame(scene, i);
			if (scene.equals("s3") && i % 20 == 0)
				log("S3 " + i + " " + context.computeOnClient(client -> scene(client) + " fire=" + client.player.isOnFire()));
		}
		log(scene + " hits=" + hits + " damage=" + total);
	}

	private void camera(CameraType type) {
		context.runOnClient(client -> client.options.setCameraType(type));
	}

	/** A fresh arena, both sides in netherite, the player holding nothing in slot 9. */
	private void kit(String... items) {
		context.runOnClient(client -> enable(Aoba.getInstance().moduleManager.autocpvp, false));
		arena(10);
		armor("Dummy");
		armor("@a[name=!Dummy]");
		for (int i = 0; i < items.length; i++)
			item(i, items[i]);
		context.waitTicks(30);
	}

	private void look(float yaw, float pitch) {
		cmd("tp @a[name=!Dummy] 0.5 101 0.5 " + yaw + " " + pitch);
		context.waitTicks(5);
	}

	/**
	 * Plays on and logs every hit. A dummy has no client to move it, so after a sword hit it is
	 * walked along the arc a knocked-back player in netherite would fly.
	 */
	private void play(String name, int ticks) {
		int swords = 0, crystals = 0, anchors = 0, flying = 0;
		float dealt = 0, taken = 0;
		double x = 3.5, y = 101, vx = 0, vy = 0;
		float self = context.computeOnClient(client -> client.player.getHealth());
		float yaw0 = context.computeOnClient(client -> client.player.getYRot());
		float moved = 0;
		StringBuilder line = new StringBuilder();
		for (int i = 0; i < ticks; i++) {
			context.waitTicks(1);
			String hit = world.getServer().computeOnServer(server -> {
				float h = dummy.getHealth();
				if (h >= 1000)
					return "";
				dummy.setHealth(1000);
				var source = dummy.getLastDamageSource();
				return (1000 - h) + " " + (source == null ? "?" : source.getMsgId());
			});
			if (!hit.isEmpty()) {
				float damage = Float.parseFloat(hit.split(" ")[0]);
				String kind = hit.split(" ")[1];
				dealt += damage;
				char tag;
				if (kind.equals("player")) {
					swords++;
					tag = 'S';
					flying = 1;
					vx = 0.35;
					vy = 0.36;
				} else if (kind.contains("badRespawn") || kind.contains("bad_respawn")) {
					anchors++;
					tag = 'A';
				} else {
					crystals++;
					tag = 'C';
				}
				line.append(tag).append(Math.round(damage)).append("@").append(i).append(flying > 0 ? "^ " : " ");
				if (flying == 0)
					cmd("tp Dummy 3.5 101 0.5");
			}
			if (flying > 0) {
				x += vx;
				y += vy;
				vx *= 0.91;
				vy = (vy - 0.08) * 0.98;
				if (y <= 101) {
					x = 3.5;
					y = 101;
					flying = 0;
				}
				cmd("tp Dummy " + x + " " + y + " 0.5");
			}
			if (context.computeOnClient(client -> Math.abs(client.player.getX() - 0.5) > 0.6
					|| Math.abs(client.player.getZ() - 0.5) > 0.6 || client.player.getY() < 98))
				cmd("tp @a[name=!Dummy] 0.5 101 0.5");
			float yaw = context.computeOnClient(client -> client.player.getYRot());
			moved = Math.max(moved, Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - yaw0)));
			float now = context.computeOnClient(client -> client.player.getHealth());
			if (now < self)
				taken += self - now;
			if (now < 12) {
				heal();
				context.waitTicks(1);
				now = context.computeOnClient(client -> client.player.getHealth());
			}
			self = now;
		}
		log(name + " -> ticks=" + ticks + " sword=" + swords + " crystal=" + crystals + " anchor=" + anchors + " dealt="
				+ Math.round(dealt) + " self=" + Math.round(taken) + " cameraTurned=" + Math.round(moved) + " " + hands());
		log(name + " seq " + line);
	}

	/** Counts smashes on a dummy that stays put, without holding the player in place. */
	private void mace(String name, int ticks) {
		log(name + " start hp=" + context.computeOnClient(client -> client.player.getHealth() + " screen=" + client.gui.screen()));
		StringBuilder line = new StringBuilder();
		float dealt = 0, taken = 0, self = 20;
		int hits = 0;
		double top = 0;
		for (int i = 0; i < ticks; i++) {
			context.waitTicks(1);
			float damage = world.getServer().computeOnServer(server -> {
				float h = dummy.getHealth();
				dummy.setHealth(1000);
				return 1000 - h;
			});
			if (damage > 0) {
				hits++;
				dealt += damage;
				line.append(Math.round(damage)).append("@").append(i).append(" ");
				cmd("tp Dummy 3.5 101 0.5");
			}
			float now = context.computeOnClient(client -> client.player.getHealth());
			if (now < self)
				taken += self - now;
			if (now < 12) {
				heal();
				now = 20;
			}
			self = now;
			top = Math.max(top, context.computeOnClient(client -> client.player.getY()) - 101);
		}
		log(name + " -> ticks=" + ticks + " hits=" + hits + " dealt=" + Math.round(dealt) + " self=" + Math.round(taken)
				+ " highest=" + Math.round(top) + " " + context.computeOnClient(client -> "pos=" + client.player.blockPosition().toShortString()) + " " + hands());
		log(name + " seq " + line);
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		context.getInput().resizeWindow(1280, 720);
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).create()) {
			this.world = world;
			context.waitTicks(100);
			cmd("gamerule send_command_feedback false");
			cmd("gamerule log_admin_commands false");
			cmd("gamerule show_advancement_messages false");
			cmd("difficulty normal");
			cmd("time set noon");
			cmd("weather clear");
			cmd("gamerule advance_time false");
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
			// Get the pop-ups for these items over with before filming.
			cmd("recipe give @a[name=!Dummy] *");
			cmd("advancement grant @a[name=!Dummy] only minecraft:story/obtain_armor");
			cmd("advancement grant @a[name=!Dummy] only minecraft:nether/netherite_armor");
			cmd("advancement grant @a[name=!Dummy] only minecraft:story/mine_stone");
			context.waitTicks(200);

			for (String cfg : new String[] { "wind bare f3 h15", "plain bare f3 h15" }) {
				// The test player sometimes loads in dead.
				context.runOnClient(client -> {
					if (client.player.getHealth() <= 0) {
						client.player.respawn();
						client.gui.setScreen(null);
					}
				});
				cmd("effect give @a instant_health 1 10");
				context.waitTicks(60);
				context.runOnClient(client -> enable(Aoba.getInstance().moduleManager.autoelytramace, false));
				kit(cfg.startsWith("wind") ? "mace[enchantments={wind_burst:1}]" : "mace", "firework_rocket[fireworks={flight_duration:" + (cfg.contains("f3") ? 3 : 1) + "}] 64", "netherite_chestplate");
				cmd("item replace entity @a[name=!Dummy] armor.chest with elytra");
				if (cfg.contains("bare")) {
					for (String slot : new String[] { "head", "chest", "legs", "feet" })
						cmd("item replace entity Dummy armor." + slot + " with air");
					world.getServer().runOnServer(server -> dummy.doTick());
				}
				look(-90, 10);
				cmd("effect give @a instant_health 1 10");
				context.runOnClient(client -> {
					var module = Aoba.getInstance().moduleManager.autoelytramace;
					set(module, "autoelytramace_lightning", true);
					set(module, "autoelytramace_smash_height_v3", cfg.endsWith("h15") ? 1.5f : 2f);
					enable(module, true);
				});
				context.waitTicks(5);
				look(-90, 10);
				context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_G);
				mace("MACE " + cfg, 200);
				log("MACE " + cfg + " rocketsUsed=" + context.computeOnClient(client -> 64 - client.player.getInventory().countItem(net.minecraft.world.item.Items.FIREWORK_ROCKET)));
				context.runOnClient(client -> enable(Aoba.getInstance().moduleManager.autoelytramace, false));
			}
		}
		log("done");
	}
}
