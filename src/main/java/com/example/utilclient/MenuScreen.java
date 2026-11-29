package com.example.utilclient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Simple on/off menu. Open with Right Shift. */
public class MenuScreen extends Screen {
	private Button freecamBtn, storageBtn, tracerBtn, spawnerBtn, debrisBtn;

	public MenuScreen() {
		super(Component.literal("UtilClient"));
	}

	@Override
	protected void init() {
		int w = 200, h = 20;
		int x = this.width / 2 - w / 2;
		int y = this.height / 2 - 70;

		freecamBtn = addRenderableWidget(Button.builder(label("Freecam", Freecam.enabled), b -> {
			Freecam.toggle(Minecraft.getInstance());
			refresh();
		}).bounds(x, y, w, h).build());

		storageBtn = addRenderableWidget(Button.builder(label("Storage ESP", UtilClient.storageOn()), b -> {
			UtilClient.toggleStorage();
			refresh();
		}).bounds(x, y + 26, w, h).build());

		tracerBtn = addRenderableWidget(Button.builder(label("Chest Tracers", UtilClient.tracersOn()), b -> {
			UtilClient.toggleTracers();
			refresh();
		}).bounds(x, y + 52, w, h).build());

		spawnerBtn = addRenderableWidget(Button.builder(label("Spawner ESP", UtilClient.spawnerOn()), b -> {
			UtilClient.toggleSpawner();
			refresh();
		}).bounds(x, y + 78, w, h).build());

		debrisBtn = addRenderableWidget(Button.builder(label("Ancient Debris ESP", UtilClient.debrisOn()), b -> {
			UtilClient.toggleDebris();
			refresh();
		}).bounds(x, y + 104, w, h).build());

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
				.bounds(x, y + 136, w, h).build());
	}

	private void refresh() {
		freecamBtn.setMessage(label("Freecam", Freecam.enabled));
		storageBtn.setMessage(label("Storage ESP", UtilClient.storageOn()));
		tracerBtn.setMessage(label("Chest Tracers", UtilClient.tracersOn()));
		spawnerBtn.setMessage(label("Spawner ESP", UtilClient.spawnerOn()));
		debrisBtn.setMessage(label("Ancient Debris ESP", UtilClient.debrisOn()));
	}

	private static Component label(String name, boolean on) {
		return Component.literal(name + ": " + (on ? "ON" : "OFF"));
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		graphics.drawCenteredString(this.font, this.title, this.width / 2, this.height / 2 - 95, 0xFFFFFFFF);
	}
}
