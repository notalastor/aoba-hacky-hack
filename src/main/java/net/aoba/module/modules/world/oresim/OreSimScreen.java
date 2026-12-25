package net.aoba.module.modules.world.oresim;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Tick any number of ores, type the server's seed, start mining. */
final class OreSimScreen extends Screen {
	private static final int WIDTH = 260, HEIGHT = 196;

	private final OreSim module;
	private final Screen parent;

	OreSimScreen(OreSim module, Screen parent) {
		super(Component.literal("OreSim"));
		this.module = module;
		this.parent = parent;
	}

	private int left() {
		return (width - WIDTH) / 2;
	}

	private int top() {
		return (height - HEIGHT) / 2;
	}

	@Override
	protected void init() {
		int x = left() + 10, y = top() + 24, half = (WIDTH - 24) / 2;
		OreType[] types = OreType.values();
		for (int i = 0; i < types.length; i++) {
			OreType type = types[i];
			addRenderableWidget(Button.builder(label(type), button -> {
				module.togglePicked(type);
				button.setMessage(label(type));
			}).bounds(x + (i % 2) * (half + 4), y + (i / 2) * 22, half, 20).build());
		}
		if (minecraft.getSingleplayerServer() == null) {
			EditBox seed = addRenderableWidget(
					new EditBox(font, x, top() + 144, WIDTH - 20, 20, Component.literal("World seed")));
			seed.setMaxLength(64);
			seed.setHint(Component.literal("World seed of this server"));
			seed.setValue(module.typedSeed());
			seed.setResponder(module::typeSeed);
		}
		addRenderableWidget(Button.builder(Component.literal(module.isMining() ? "Stop mining" : "Start mining"),
				button -> {
					boolean start = !module.isMining();
					onClose();
					if (start)
						minecraft.gui.setScreen(null);
					module.toggleMining();
				}).bounds(x, top() + HEIGHT - 26, half, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
				.bounds(x + half + 4, top() + HEIGHT - 26, half, 20).build());
	}

	private Component label(OreType type) {
		return Component.literal((module.isPicked(type) ? "[x] " : "[  ] ") + type.label);
	}

	/** No vanilla blur behind this screen. */
	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		int x = left(), y = top();
		graphics.fill(x - 1, y - 1, x + WIDTH + 1, y + HEIGHT + 1, 0xFFE6B422);
		graphics.fill(x, y, x + WIDTH, y + HEIGHT, 0xF4120508);
		graphics.text(font, "OreSim: pick the ores you want", x + 10, y + 9, 0xFFE6B422, true);
		if (minecraft.getSingleplayerServer() != null)
			graphics.text(font, "World seed: automatic in singleplayer", x + 10, y + 150, 0xFFF4E9DC, true);
		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
