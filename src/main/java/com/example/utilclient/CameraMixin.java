package com.example.utilclient.mixin;

import com.example.utilclient.Freecam;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class CameraMixin {
	@Shadow
	protected abstract void setPosition(double x, double y, double z);

	// Move the camera to the freecam position after vanilla sets it up.
	@Inject(method = "setup", at = @At("TAIL"))
	private void utilclient$freecamPos(CallbackInfo ci) {
		if (Freecam.enabled) {
			float pt = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
			Vec3 p = Freecam.getPos(pt);
			setPosition(p.x, p.y, p.z);
		}
	}

	// Makes your real body visible while the camera is detached.
	@Inject(method = "isDetached", at = @At("HEAD"), cancellable = true)
	private void utilclient$showBody(CallbackInfoReturnable<Boolean> cir) {
		if (Freecam.enabled) cir.setReturnValue(true);
	}
}
