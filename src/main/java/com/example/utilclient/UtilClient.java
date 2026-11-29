package com.example.utilclient;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;

/**
 * UtilClient for Minecraft 1.21.11 (Fabric, Mojang mappings).
 *  RShift = Menu | G = Freecam | J = Storage ESP | K = Spawner ESP | N = Ancient Debris ESP
 * Render pipeline code is based on the Fabric docs "Rendering in the World" example.
 */
public class UtilClient implements ClientModInitializer {
	public static final String MOD_ID = "utilclient";

	private static boolean storageEsp = true;
	private static boolean spawnerEsp = true;
	private static boolean debrisEsp = true;

	private record Target(BlockPos pos, float r, float g, float b, float a) {}

	private static volatile List<Target> targets = new ArrayList<>();
	private static int tickCounter = 0;
	private static boolean rescanNow = false;

	private static final RenderPipeline FILLED_THROUGH_WALLS = RenderPipelines.register(
			RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
					.withLocation(Identifier.fromNamespaceAndPath(MOD_ID, "pipeline/esp_filled_through_walls"))
					.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
					.build());

	private static final ByteBufferBuilder allocator = new ByteBufferBuilder(RenderType.SMALL_BUFFER_SIZE);
	private BufferBuilder buffer;

	private static final Vector4f COLOR_MODULATOR = new Vector4f(1f, 1f, 1f, 1f);
	private static final Vector3f MODEL_OFFSET = new Vector3f();
	private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();
	private MappableRingBuffer vertexBuffer;

	@Override
	public void onInitializeClient() {
		KeyMapping.Category category = KeyMapping.Category.register(
				Identifier.fromNamespaceAndPath(MOD_ID, "main"));

		KeyMapping freecamKey = key("key.utilclient.freecam", InputConstants.KEY_G, category);
		KeyMapping storageKey = key("key.utilclient.storage", InputConstants.KEY_J, category);
		KeyMapping spawnerKey = key("key.utilclient.spawner", InputConstants.KEY_K, category);
		KeyMapping debrisKey = key("key.utilclient.debris", InputConstants.KEY_N, category);
		KeyMapping menuKey = key("key.utilclient.menu", InputConstants.KEY_RSHIFT, category);

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (mc.player == null || mc.level == null) {
				Freecam.disable(mc);
				targets = new ArrayList<>();
				return;
			}

			while (freecamKey.consumeClick()) {
				Freecam.toggle(mc);
				msg(mc, "Freecam", Freecam.enabled);
			}
			while (storageKey.consumeClick()) { storageEsp = !storageEsp; rescanNow = true; msg(mc, "Storage ESP", storageEsp); }
			while (spawnerKey.consumeClick()) { spawnerEsp = !spawnerEsp; rescanNow = true; msg(mc, "Spawner ESP", spawnerEsp); }
			while (debrisKey.consumeClick()) { debrisEsp = !debrisEsp; rescanNow = true; msg(mc, "Ancient Debris ESP", debrisEsp); }

			while (menuKey.consumeClick()) { mc.setScreen(new MenuScreen()); }

			Freecam.tick(mc);

			if (rescanNow || tickCounter++ % 20 == 0) {
				rescanNow = false;
				scan(mc);
			}
		});

		WorldRenderEvents.BEFORE_TRANSLUCENT.register(this::onWorldRender);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> close());
	}

	public static boolean storageOn() { return storageEsp; }
	public static boolean spawnerOn() { return spawnerEsp; }
	public static boolean debrisOn() { return debrisEsp; }
	public static void toggleStorage() { storageEsp = !storageEsp; rescanNow = true; }
	public static void toggleSpawner() { spawnerEsp = !spawnerEsp; rescanNow = true; }
	public static void toggleDebris() { debrisEsp = !debrisEsp; rescanNow = true; }

	private static KeyMapping key(String name, int code, KeyMapping.Category category) {
		return KeyBindingHelper.registerKeyBinding(new KeyMapping(name, InputConstants.Type.KEYSYM, code, category));
	}

	private static void msg(Minecraft mc, String name, boolean on) {
		mc.player.displayClientMessage(Component.literal(name + ": " + (on ? "ON" : "OFF")), true);
	}

	// ------------------------------------------------------------------
	// Scanning (runs once per second)
	// ------------------------------------------------------------------

	private static void scan(Minecraft mc) {
		ClientLevel level = mc.level;
		List<Target> result = new ArrayList<>();
		if (!storageEsp && !spawnerEsp && !debrisEsp) { targets = result; return; }

		int radius = mc.options.renderDistance().get();
		int pcx = mc.player.blockPosition().getX() >> 4;
		int pcz = mc.player.blockPosition().getZ() >> 4;
		int minY = level.getMinY();

		for (int cx = pcx - radius; cx <= pcx + radius; cx++) {
			for (int cz = pcz - radius; cz <= pcz + radius; cz++) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
				if (chunk == null) continue;

				// Block entities: spawners and storage
				if (storageEsp || spawnerEsp) {
					for (BlockEntity be : chunk.getBlockEntities().values()) {
						Target t = targetFor(be);
						if (t != null) result.add(t);
					}
				}

				// Ancient debris: only search sections that actually contain it
				if (debrisEsp) {
					LevelChunkSection[] sections = chunk.getSections();
					for (int i = 0; i < sections.length; i++) {
						LevelChunkSection s = sections[i];
						if (s == null || s.hasOnlyAir()) continue;
						if (!s.maybeHas(state -> state.is(Blocks.ANCIENT_DEBRIS))) continue;

						int baseY = minY + i * 16;
						for (int x = 0; x < 16; x++)
							for (int y = 0; y < 16; y++)
								for (int z = 0; z < 16; z++)
									if (s.getBlockState(x, y, z).is(Blocks.ANCIENT_DEBRIS))
										result.add(new Target(new BlockPos(cx * 16 + x, baseY + y, cz * 16 + z),
												1.0f, 0.55f, 0.1f, 0.5f));
					}
				}
			}
		}
		targets = result;
	}

	private static Target targetFor(BlockEntity be) {
		BlockPos p = be.getBlockPos();
		if (spawnerEsp && be instanceof SpawnerBlockEntity) return new Target(p, 0.7f, 0.1f, 1.0f, 0.45f);
		if (!storageEsp) return null;
		if (be instanceof TrappedChestBlockEntity) return new Target(p, 1.0f, 0.25f, 0.25f, 0.35f); // before ChestBlockEntity
		if (be instanceof ChestBlockEntity) return new Target(p, 1.0f, 0.67f, 0.0f, 0.35f);
		if (be instanceof EnderChestBlockEntity) return new Target(p, 0.67f, 0.25f, 1.0f, 0.35f);
		if (be instanceof BarrelBlockEntity) return new Target(p, 0.55f, 0.35f, 0.16f, 0.4f);
		if (be instanceof ShulkerBoxBlockEntity) return new Target(p, 1.0f, 0.47f, 0.8f, 0.35f);
		return null;
	}

	// ------------------------------------------------------------------
	// Extraction: write boxes
	// ------------------------------------------------------------------

	private void onWorldRender(WorldRenderContext context) {
		List<Target> list = targets;
		if (list.isEmpty()) return;

		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) return;

		PoseStack matrices = context.matrices();
		Vec3 cam = context.worldState().cameraRenderState.pos;

		matrices.pushPose();
		matrices.translate(-cam.x, -cam.y, -cam.z);

		for (Target t : list) {
			if (buffer == null) {
				buffer = new BufferBuilder(allocator,
						FILLED_THROUGH_WALLS.getVertexFormatMode(),
						FILLED_THROUGH_WALLS.getVertexFormat());
			}
			BlockPos p = t.pos();
			float e = 0.002f;
			addFilledBox(matrices.last().pose(), buffer,
					p.getX() - e, p.getY() - e, p.getZ() - e,
					p.getX() + 1 + e, p.getY() + 1 + e, p.getZ() + 1 + e,
					t.r(), t.g(), t.b(), t.a());
		}

		matrices.popPose();

		if (buffer != null) {
			drawThroughWalls(mc, FILLED_THROUGH_WALLS);
		}
	}

	private static void addFilledBox(Matrix4fc m, BufferBuilder b,
									 float minX, float minY, float minZ,
									 float maxX, float maxY, float maxZ,
									 float r, float g, float bl, float a) {
		// Front
		b.addVertex(m, minX, minY, maxZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, minY, maxZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, maxY, maxZ).setColor(r, g, bl, a);
		b.addVertex(m, minX, maxY, maxZ).setColor(r, g, bl, a);
		// Back
		b.addVertex(m, maxX, minY, minZ).setColor(r, g, bl, a);
		b.addVertex(m, minX, minY, minZ).setColor(r, g, bl, a);
		b.addVertex(m, minX, maxY, minZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, maxY, minZ).setColor(r, g, bl, a);
		// Left
		b.addVertex(m, minX, minY, minZ).setColor(r, g, bl, a);
		b.addVertex(m, minX, minY, maxZ).setColor(r, g, bl, a);
		b.addVertex(m, minX, maxY, maxZ).setColor(r, g, bl, a);
		b.addVertex(m, minX, maxY, minZ).setColor(r, g, bl, a);
		// Right
		b.addVertex(m, maxX, minY, maxZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, minY, minZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, maxY, minZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, maxY, maxZ).setColor(r, g, bl, a);
		// Top
		b.addVertex(m, minX, maxY, maxZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, maxY, maxZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, maxY, minZ).setColor(r, g, bl, a);
		b.addVertex(m, minX, maxY, minZ).setColor(r, g, bl, a);
		// Bottom
		b.addVertex(m, minX, minY, minZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, minY, minZ).setColor(r, g, bl, a);
		b.addVertex(m, maxX, minY, maxZ).setColor(r, g, bl, a);
		b.addVertex(m, minX, minY, maxZ).setColor(r, g, bl, a);
	}

	// ------------------------------------------------------------------
	// Drawing phase
	// ------------------------------------------------------------------

	private void drawThroughWalls(Minecraft client, RenderPipeline pipeline) {
		MeshData builtBuffer = buffer.buildOrThrow();
		MeshData.DrawState drawParameters = builtBuffer.drawState();
		VertexFormat format = drawParameters.format();

		GpuBuffer vertices = upload(drawParameters, format, builtBuffer);
		draw(client, pipeline, builtBuffer, drawParameters, vertices, format);

		vertexBuffer.rotate();
		buffer = null;
	}

	private GpuBuffer upload(MeshData.DrawState drawParameters, VertexFormat format, MeshData builtBuffer) {
		int vertexBufferSize = drawParameters.vertexCount() * format.getVertexSize();

		if (vertexBuffer == null || vertexBuffer.size() < vertexBufferSize) {
			if (vertexBuffer != null) {
				vertexBuffer.close();
			}
			vertexBuffer = new MappableRingBuffer(
					() -> MOD_ID + " esp vertex buffer",
					GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_MAP_WRITE,
					vertexBufferSize);
		}

		CommandEncoder commandEncoder = RenderSystem.getDevice().createCommandEncoder();

		try (GpuBuffer.MappedView mappedView = commandEncoder.mapBuffer(
				vertexBuffer.currentBuffer().slice(0, builtBuffer.vertexBuffer().remaining()), false, true)) {
			MemoryUtil.memCopy(builtBuffer.vertexBuffer(), mappedView.data());
		}

		return vertexBuffer.currentBuffer();
	}

	private static void draw(Minecraft client, RenderPipeline pipeline, MeshData builtBuffer,
							 MeshData.DrawState drawParameters, GpuBuffer vertices, VertexFormat format) {
		GpuBuffer indices;
		VertexFormat.IndexType indexType;

		if (pipeline.getVertexFormatMode() == VertexFormat.Mode.QUADS) {
			builtBuffer.sortQuads(allocator, RenderSystem.getProjectionType().vertexSorting());
			indices = pipeline.getVertexFormat().uploadImmediateIndexBuffer(builtBuffer.indexBuffer());
			indexType = builtBuffer.drawState().indexType();
		} else {
			RenderSystem.AutoStorageIndexBuffer shapeIndexBuffer =
					RenderSystem.getSequentialBuffer(pipeline.getVertexFormatMode());
			indices = shapeIndexBuffer.getBuffer(drawParameters.indexCount());
			indexType = shapeIndexBuffer.type();
		}

		GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms()
				.writeTransform(RenderSystem.getModelViewMatrix(), COLOR_MODULATOR, MODEL_OFFSET, TEXTURE_MATRIX);

		try (RenderPass renderPass = RenderSystem.getDevice()
				.createCommandEncoder()
				.createRenderPass(
						() -> MOD_ID + " esp render pass",
						client.getMainRenderTarget().getColorTextureView(),
						OptionalInt.empty(),
						client.getMainRenderTarget().getDepthTextureView(),
						OptionalDouble.empty())) {
			renderPass.setPipeline(pipeline);

			RenderSystem.bindDefaultUniforms(renderPass);
			renderPass.setUniform("DynamicTransforms", dynamicTransforms);

			renderPass.setVertexBuffer(0, vertices);
			renderPass.setIndexBuffer(indices, indexType);

			renderPass.drawIndexed(0, 0, drawParameters.indexCount(), 1);
		}

		builtBuffer.close();
	}

	private void close() {
		allocator.close();
		if (vertexBuffer != null) {
			vertexBuffer.close();
			vertexBuffer = null;
		}
	}
}
