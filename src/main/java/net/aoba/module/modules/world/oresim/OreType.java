package net.aoba.module.modules.world.oresim;

import net.aoba.gui.colors.Color;

/** The ores that can be picked. One entry covers every vein shape of that ore. */
public enum OreType {
	DIAMOND("Diamond", new Color(33, 244, 255), true),
	DEBRIS("Ancient Debris", new Color(209, 27, 245), true),
	EMERALD("Emerald", new Color(27, 209, 45), false),
	GOLD("Gold", new Color(247, 229, 30), false),
	IRON("Iron", new Color(236, 173, 119), false),
	REDSTONE("Redstone", new Color(245, 7, 23), false),
	LAPIS("Lapis", new Color(8, 26, 189), false),
	COPPER("Copper", new Color(239, 151, 0), false),
	COAL("Coal", new Color(47, 44, 54), false),
	QUARTZ("Quartz", new Color(205, 205, 205), false);

	public final String label;
	public final Color color;
	public final boolean selectedByDefault;

	OreType(String label, Color color, boolean selectedByDefault) {
		this.label = label;
		this.color = color;
		this.selectedByDefault = selectedByDefault;
	}
}
