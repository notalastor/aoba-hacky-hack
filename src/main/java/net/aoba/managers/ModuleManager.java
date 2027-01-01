/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.managers;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.InputConstants.Key;
import com.mojang.logging.LogUtils;

import net.aoba.Aoba;
import net.aoba.api.IAddon;
import net.aoba.event.events.KeyDownEvent;
import net.aoba.event.events.KeyUpEvent;
import net.aoba.event.listeners.KeyDownListener;
import net.aoba.event.listeners.KeyUpListener;
import net.aoba.gui.GuiManager;
import net.aoba.module.AntiCheat;
import net.aoba.module.Module;
import net.aoba.module.modules.combat.AutoCart;
import net.aoba.module.modules.combat.WindJump;
import net.aoba.module.modules.combat.PearlCatch;
import net.aoba.module.modules.combat.AutoChase;
import net.aoba.module.modules.combat.MaceBomber;
import net.aoba.module.modules.combat.AnchorHunter;
import net.aoba.module.modules.combat.CrystalDodge;
import net.aoba.module.modules.combat.CrystalOptimizer;
import net.aoba.module.modules.movement.ElytraPilot;
import net.aoba.module.modules.movement.ElytraFinder;
import net.aoba.module.modules.movement.LandingSpot;
import net.aoba.module.modules.render.BaseAlert;
import net.aoba.module.modules.render.AntiVanish;
import net.aoba.module.modules.render.HitEffects;
import net.aoba.module.modules.render.Crosshair;
import net.aoba.module.modules.render.Privacy;
import net.aoba.module.modules.combat.Aimbot;
import net.aoba.module.modules.combat.AntiInvis;
import net.aoba.module.modules.combat.AntiKnockback;
import net.aoba.module.modules.combat.AutoCooldown;
import net.aoba.module.modules.combat.AutoAnchor;
import net.aoba.module.modules.combat.AutoCPvP;
import net.aoba.module.modules.combat.AutoRespawn;
import net.aoba.module.modules.combat.AutoTotem;
import net.aoba.module.modules.combat.BowAimbot;
import net.aoba.module.modules.combat.Criticals;
import net.aoba.module.modules.combat.AutoCrystal;
import net.aoba.module.modules.combat.ElytraTarget;
import net.aoba.module.modules.combat.KillAura;
import net.aoba.module.modules.combat.KnockbackDisplacer;
import net.aoba.module.modules.combat.Nametags;
import net.aoba.module.modules.combat.NoMissDelay;
import net.aoba.module.modules.combat.Reach;
import net.aoba.module.modules.combat.ShieldBreaker;
import net.aoba.module.modules.combat.TriggerBot;
import net.aoba.module.modules.misc.*;
import net.aoba.module.modules.movement.ClickTP;
import net.aoba.module.modules.movement.ElytraFly;
import net.aoba.module.modules.movement.FastLadder;
import net.aoba.module.modules.movement.Fly;
import net.aoba.module.modules.movement.Freecam;
import net.aoba.module.modules.movement.Glide;
import net.aoba.module.modules.movement.GuiMove;
import net.aoba.module.modules.movement.HighJump;
import net.aoba.module.modules.movement.Jesus;
import net.aoba.module.modules.movement.Jetpack;
import net.aoba.module.modules.movement.NetherTravel;
import net.aoba.module.modules.movement.NoFall;
import net.aoba.module.modules.movement.NoJumpDelay;
import net.aoba.module.modules.movement.NoSlowdown;
import net.aoba.module.modules.movement.ReverseStep;
import net.aoba.module.modules.movement.Safewalk;
import net.aoba.module.modules.movement.Sneak;
import net.aoba.module.modules.movement.Speed;
import net.aoba.module.modules.movement.Spider;
import net.aoba.module.modules.movement.Sprint;
import net.aoba.module.modules.movement.Step;
import net.aoba.module.modules.movement.Strafe;
import net.aoba.module.modules.render.Breadcrumbs;
import net.aoba.module.modules.render.ChestESP;
import net.aoba.module.modules.render.EntityESP;
import net.aoba.module.modules.render.FocusFps;
import net.aoba.module.modules.render.Fullbright;
import net.aoba.module.modules.render.ItemESP;
import net.aoba.module.modules.render.LogoutSpots;
import net.aoba.module.modules.render.NoRender;
import net.aoba.module.modules.render.POV;
import net.aoba.module.modules.render.BlockESP;
import net.aoba.module.modules.render.Tooltips;
import net.aoba.module.modules.render.Tracer;
import net.aoba.module.modules.render.WorldMap;
import net.aoba.module.modules.misc.BaritoneMenu;
import net.aoba.module.modules.movement.Pitch40;
import net.aoba.module.modules.combat.AutoElytraMace;
import net.aoba.module.modules.combat.SwordPvP;
import net.aoba.module.modules.world.AutoWither;
import net.aoba.module.modules.world.Lavacast;
import net.aoba.module.modules.world.LecternRoller;
import net.aoba.module.modules.world.oresim.OreSim;
import net.aoba.module.modules.world.AutoExtinguish;
import net.aoba.module.modules.misc.AutoLog;
import net.aoba.module.modules.misc.AutoReconnect;
import net.aoba.module.modules.render.LavaWarning;
import net.aoba.module.modules.world.BonemealAura;
import net.aoba.module.modules.render.SpawnerESP;
import net.aoba.module.modules.render.ChunkBorders;
import net.aoba.module.modules.render.ChunkTrails;
import net.aoba.module.modules.render.Trajectory;
import net.aoba.module.modules.render.XRay;
import net.aoba.module.modules.render.Zoom;
import net.aoba.module.modules.world.*;
import net.aoba.settings.Setting;
import net.aoba.settings.types.EnumSetting;
import net.aoba.settings.types.KeybindSetting;
import net.aoba.utils.input.Keybind;
import net.minecraft.client.Minecraft;

public class ModuleManager implements KeyDownListener, KeyUpListener {
	private static final Minecraft MC = Minecraft.getInstance();

	public ArrayList<Module> modules = new ArrayList<Module>();

	// Modules
	public Aimbot aimbot = new Aimbot();
	public AirPlace airplace = new AirPlace();
	public AntiCactus anticactus = new AntiCactus();
	public AntiInvis antiinvis = new AntiInvis();
	public AntiKnockback antiknockback = new AntiKnockback();
	public AutoBreed autobreed = new AutoBreed();
	public AutoCooldown autocooldown = new AutoCooldown();
	public AutoAnchor autoanchor = new AutoAnchor();
	public AutoCrystal autocrystal = new AutoCrystal();
	public AutoCPvP autocpvp = new AutoCPvP();
	public AutoEat autoeat = new AutoEat();
	public AutoFarm autofarm = new AutoFarm();
	public AutoFish autofish = new AutoFish();
	public AntiHunger antihunger = new AntiHunger();
	public AutoOminousBottle autoOminousBottle = new AutoOminousBottle();
	public AutoShear autoShear = new AutoShear();
	public AutoSign autosign = new AutoSign();
	public net.aoba.module.modules.combat.AutoArmor autoArmor = new net.aoba.module.modules.combat.AutoArmor();
	public net.aoba.module.modules.combat.AutoPot autoPot = new net.aoba.module.modules.combat.AutoPot();
	public net.aoba.module.modules.combat.AutoTrap autoTrap = new net.aoba.module.modules.combat.AutoTrap();
	public net.aoba.module.modules.combat.AutoWeb autoWeb = new net.aoba.module.modules.combat.AutoWeb();
	public net.aoba.module.modules.combat.HoleFill holeFill = new net.aoba.module.modules.combat.HoleFill();
	public net.aoba.module.modules.combat.KeyPearl keyPearl = new net.aoba.module.modules.combat.KeyPearl();
	public net.aoba.module.modules.combat.PopCounter popCounter = new net.aoba.module.modules.combat.PopCounter();
	public net.aoba.module.modules.combat.Friends friends = new net.aoba.module.modules.combat.Friends();
	public net.aoba.module.modules.combat.AutoMace autoMace = new net.aoba.module.modules.combat.AutoMace();
	public AutoTotem autoTotem = new AutoTotem();
	public net.aoba.module.modules.world.AutoBuild autobuild = new net.aoba.module.modules.world.AutoBuild();
	public net.aoba.module.modules.world.AutoMine automine = new net.aoba.module.modules.world.AutoMine();
	public AutoTool autotool = new AutoTool();
	public AutoRespawn autorespawn = new AutoRespawn();
	public AutoWalk autowalk = new AutoWalk();
	public BlockESP blockesp = new BlockESP();
	public BowAimbot bowaimbot = new BowAimbot();
	public Breadcrumbs breadcrumbs = new Breadcrumbs();
	public ChestESP chestesp = new ChestESP();
	public Criticals criticals = new Criticals();
	public ClickTP clickTP = new ClickTP();
	public ElytraFly elytraFly = new ElytraFly(); 
	public ElytraTarget elytraTarget = new ElytraTarget();
	public EntityESP entityesp = new EntityESP();
	public EXPThrower expthrower = new EXPThrower();
	public FakePlayer fakeplayer = new FakePlayer();
	public FastLadder fastladder = new FastLadder();
	public FastPlace fastplace = new FastPlace();
	public FastBreak fastbreak = new FastBreak();
	public Fly fly = new Fly();
	public Freecam freecam = new Freecam();
	public Fullbright fullbright = new Fullbright();
	public ItemESP itemesp = new ItemESP();
	public NoRender norender = new NoRender();
	public AutoCart autocart = new AutoCart();
	public WindJump windjump = new WindJump();
	public PearlCatch pearlcatch = new PearlCatch();
	public AutoChase autochase = new AutoChase();
	public MaceBomber macebomber = new MaceBomber();
	public AnchorHunter anchorhunter = new AnchorHunter();
	public CrystalDodge crystaldodge = new CrystalDodge();
	public CrystalOptimizer crystaloptimizer = new CrystalOptimizer();
	public AreaMiner areaminer = new AreaMiner();
	public FluidSafety fluidsafety = new FluidSafety();
	public EnderStash enderstash = new EnderStash();
	public HotbarKit hotbarkit = new HotbarKit();
	public InventoryCleaner inventorycleaner = new InventoryCleaner();
	public AutoClicker autoclicker = new AutoClicker();
	public ElytraPilot elytrapilot = new ElytraPilot();
	public ElytraFinder elytrafinder = new ElytraFinder();
	public LandingSpot landingspot = new LandingSpot();
	public BaseAlert basealert = new BaseAlert();
	public AntiVanish antivanish = new AntiVanish();
	public HitEffects hiteffects = new HitEffects();
	public Crosshair crosshair = new Crosshair();
	public Privacy privacy = new Privacy();
	public FocusFps focusfps = new FocusFps();
	public Glide glide = new Glide();
	public GuiMove guimove = new GuiMove();
	public HighJump higherjump = new HighJump();
	public Jesus jesus = new Jesus();
	public Jetpack jetpack = new Jetpack();
	public KnockbackDisplacer knockbackDisplacer = new KnockbackDisplacer();
	public KillAura killaura = new KillAura();
	public Nametags nametags = new Nametags();
	public NoFall nofall = new NoFall();
	public NoJumpDelay nojumpdelay = new NoJumpDelay();
	public NoMissDelay nomissdelay = new NoMissDelay();
	public NoSlowdown noslowdown = new NoSlowdown();
	public POV pov = new POV();
	public RandomPlace randomplace = new RandomPlace();
	public Reach reach = new Reach();
	public ReverseStep reverseStep = new ReverseStep();
	public Safewalk safewalk = new Safewalk();
	public Scaffold scaffold = new Scaffold();
	public ShieldBreaker shieldBreaker = new ShieldBreaker();
	public Sneak sneak = new Sneak();
	public Speed speed = new Speed();
	public Spider spider = new Spider();
	public Sprint sprint = new Sprint();
	public Step step = new Step();
	public Strafe strafe = new Strafe();
	public Surround surround = new Surround();
	public TileBreaker tilebreaker = new TileBreaker();
	public Timer timer = new Timer();
	public Tooltips tooltips = new Tooltips();
	public Tracer tracer = new Tracer();
	public WorldMap worldmap = new WorldMap();
	public BaritoneMenu baritonemenu = new BaritoneMenu();
	public AutoExtinguish autoextinguish = new AutoExtinguish();
	public AutoLog autolog = new AutoLog();
	public AutoReconnect autoreconnect = new AutoReconnect();
	public LavaWarning lavawarning = new LavaWarning();
	public BonemealAura bonemealaura = new BonemealAura();
	public SpawnerESP spawneresp = new SpawnerESP();
	public ChunkBorders chunkborders = new ChunkBorders();
	public ChunkTrails chunktrails = new ChunkTrails();
	public LogoutSpots logoutspots = new LogoutSpots();
	public NetherTravel nethertravel = new NetherTravel();
	public AutoWither autowither = new AutoWither();
	public Lavacast lavacast = new Lavacast();
	public LecternRoller lecternroller = new LecternRoller();
	public OreSim oresim = new OreSim();
	public Pitch40 pitch40 = new Pitch40();
	public AutoElytraMace autoelytramace = new AutoElytraMace();
	public SwordPvP swordpvp = new SwordPvP();
	public Trajectory trajectory = new Trajectory();
	public TriggerBot triggerbot = new TriggerBot();
	public XCarry xCarry = new XCarry();
	public XRay xray = new XRay();
	public Zoom zoom = new Zoom();

	public EnumSetting<AntiCheat> antiCheat = EnumSetting.<AntiCheat>builder().id("aoba_anticheat")
			.displayName("Current AntiCheat")
			.description(
					"This setting will disable any modules or features that are known to be detected by a specific anticheat. ")
			.defaultValue(AntiCheat.Vanilla).onUpdate(s -> {
				for (Module module : modules) {
					if (module.isDetectable(s))
						module.state.setValue(false);
				}
			}).build();

	public ModuleManager(List<IAddon> addons) {
		try {
			// Attempts to find each field of type Module and add it to the module list.
			for (Field field : ModuleManager.class.getDeclaredFields()) {
				if (!Module.class.isAssignableFrom(field.getType()))
					continue;
				Module module = (Module) field.get(this);
				addModule(module);
			}

			// Gets each Addon and adds their modules to the client.
			addons.stream().filter(Objects::nonNull).forEach(addon -> {
				addon.modules().forEach(module -> {
					addModule(module);
				});
			});
		} catch (Exception e) {
			LogUtils.getLogger().error("Error initializing Aoba modules: " + e.getMessage());
		}

		// Registers all Module settings to the settings manager.
		for (Module module : modules) {
			for (Setting<?> setting : module.getSettings()) {
				SettingManager.registerSetting(setting);
			}
		}

		Aoba.getInstance().eventManager.AddListener(KeyDownListener.class, this);
		Aoba.getInstance().eventManager.AddListener(KeyUpListener.class, this);
		Aoba.getInstance().eventManager.AddListener(net.aoba.event.listeners.TickListener.class,
				new net.aoba.map.BaritonePause());
	}

	public void addModule(Module module) {
		modules.add(module);
	}

	public void disableAll() {
		for (Module module : modules) {
			module.state.setValue(false);
		}
	}

	public Module getModuleByName(String string) {
		for (Module module : modules) {
			if (module.getName().equalsIgnoreCase(string)) {
				return module;
			}
		}
		return null;
	}

	@Override
	public void onKeyDown(KeyDownEvent event) {
		if (GuiManager.isKeyboardInputActive())
			return;
		if (event.GetKey() == InputConstants.UNKNOWN.getValue())
			return;

		if (MC.gui.screen() == null) {
			for (Module module : modules) {
				if (module.isDetectable(antiCheat.getValue()))
					continue;
				
				KeybindSetting setting = module.getBind();
				Keybind binding = setting.getValue();
				int keyCode = binding.getKeyCode();
				
				if (keyCode == InputConstants.UNKNOWN.getValue())
					continue;
				
				
				if (keyCode == event.GetKey()) {
					if(binding.getIsMomentary())
						module.enable();
					else
						module.toggle();
				}
			}
		}
	}

	@Override
	public void onKeyUp(KeyUpEvent event) {
		if (GuiManager.isKeyboardInputActive())
			return;
		if (event.GetKey() == InputConstants.UNKNOWN.getValue())
			return;

		if (MC.gui.screen() == null) {
			for (Module module : modules) {
				KeybindSetting setting = module.getBind();
				Keybind binding = setting.getValue();
				int keyCode = binding.getKeyCode();
				if (keyCode == InputConstants.UNKNOWN.getValue())
					continue;
				
				if (binding.getIsMomentary() && keyCode == event.GetKey()) {
					module.disable();
				}
			}
		}
	}
}
