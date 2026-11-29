package com.example.utilclient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public class Freecam {
	public static boolean enabled = false;
	public static double speed = 0.9; // blocks per tick

	private static Vec3 pos = Vec3.ZERO;
	private static Vec3 prevPos = Vec3.ZERO;
	private static ClientInput savedInput;

	public static void toggle(Minecraft mc) {
		if (mc.player == null) return;
		if (!enabled) {
			enabled = true;
			pos = mc.player.getEyePosition();
			prevPos = pos;
			// Swap in an empty input so your real player stands still while the camera flies.
			savedInput = mc.player.input;
			mc.player.input = new ClientInput() {};
		} else {
			disable(mc);
		}
	}

	public static void disable(Minecraft mc) {
		if (enabled && mc.player != null && savedInput != null) {
			mc.player.input = savedInput;
		}
		savedInput = null;
		enabled = false;
	}

	public static void tick(Minecraft mc) {
		if (!enabled || mc.player == null) return;
		prevPos = pos;

		float yaw = mc.player.getYRot();
		float pitch = mc.player.getXRot();
		Vec3 forward = Vec3.directionFromRotation(pitch, yaw);
		Vec3 right = Vec3.directionFromRotation(0, yaw + 90);

		Vec3 move = Vec3.ZERO;
		if (mc.options.keyUp.isDown()) move = move.add(forward);
		if (mc.options.keyDown.isDown()) move = move.subtract(forward);
		if (mc.options.keyRight.isDown()) move = move.add(right);
		if (mc.options.keyLeft.isDown()) move = move.subtract(right);
		if (mc.options.keyJump.isDown()) move = move.add(0, 1, 0);
		if (mc.options.keyShift.isDown()) move = move.subtract(0, 1, 0);

		if (move.lengthSqr() > 0) pos = pos.add(move.normalize().scale(speed));
	}

	public static Vec3 getPos(float partialTick) {
		return new Vec3(
				Mth.lerp(partialTick, prevPos.x, pos.x),
				Mth.lerp(partialTick, prevPos.y, pos.y),
				Mth.lerp(partialTick, prevPos.z, pos.z));
	}
}
