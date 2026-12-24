package net.aoba.map;

import static net.aoba.AobaClient.MC;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.aoba.mixin.interfaces.IModelPart;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

/** Flat face icons cut from each mob's own model and texture. */
public final class MobHeads {
	/** Front faces, back to front. Positions are centred and fill -0.5..0.5 both ways. */
	private record Icon(Identifier texture, float[] verts, float[] uvs) {
	}

	private record Face(float depth, float[] xy, float[] uv) {
	}

	private static final Map<EntityType<?>, Icon> ICONS = new HashMap<>();
	private static final Map<EntityType<?>, Boolean> FAILED = new HashMap<>();

	private MobHeads() {
	}

	/** @return false if this mob has no icon, so the caller can draw a dot. */
	public static boolean draw(Renderer2D renderer, LivingEntity entity, float x, float y, float size,
			Shader shader) {
		Icon icon = ICONS.get(entity.getType());
		// Babies use other models, so the icon is only ever built from an adult.
		if (icon == null && !entity.isBaby() && !FAILED.containsKey(entity.getType())) {
			try {
				icon = build(entity);
			} catch (RuntimeException e) {
				icon = null;
			}
			if (icon == null)
				FAILED.put(entity.getType(), true);
			else
				ICONS.put(entity.getType(), icon);
		}
		if (icon == null)
			return false;
		float[] verts = new float[icon.verts.length];
		for (int i = 0; i < verts.length; i += 2) {
			verts[i] = x + icon.verts[i] * size;
			verts[i + 1] = y + icon.verts[i + 1] * size;
		}
		renderer.drawTexturedTriangles(icon.texture, verts, icon.uvs, shader);
		return true;
	}

	/** Models and textures can change with resource packs. */
	public static void clear() {
		ICONS.clear();
		FAILED.clear();
	}

	@SuppressWarnings("unchecked")
	private static Icon build(LivingEntity entity) {
		EntityRenderer<?, ?> any = MC.getEntityRenderDispatcher().getRenderer(entity);
		if (!(any instanceof LivingEntityRenderer))
			return null;
		LivingEntityRenderer<LivingEntity, LivingEntityRenderState, EntityModel<LivingEntityRenderState>> renderer = (LivingEntityRenderer<LivingEntity, LivingEntityRenderState, EntityModel<LivingEntityRenderState>>) any;
		LivingEntityRenderState state = renderer.createRenderState(entity, 1f);
		Identifier texture = renderer.getTextureLocation(state);
		ModelPart root = renderer.getModel().root();

		ModelPart head = null;
		for (String name : new String[] { "head", "cube", "body" }) {
			head = find(root, name);
			if (head != null)
				break;
		}
		if (head == null)
			return null;

		List<Face> faces = new ArrayList<>();
		collect(head, 0, 0, 0, faces);
		if (faces.isEmpty())
			return null;
		// The first cube is the skull itself. Every icon is cropped to it and stretched to the same
		// square, so horns, ears and hats don't make one mob's face smaller than another's.
		Face skull = faces.get(0);
		float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
		for (int i = 0; i < 8; i += 2) {
			minX = Math.min(minX, skull.xy[i]);
			maxX = Math.max(maxX, skull.xy[i]);
			minY = Math.min(minY, skull.xy[i + 1]);
			maxY = Math.max(maxY, skull.xy[i + 1]);
		}
		if (maxX <= minX || maxY <= minY)
			return null;
		faces.sort(Comparator.comparingDouble((Face f) -> f.depth).reversed());

		int[] order = { 0, 1, 2, 0, 2, 3 };
		float[] verts = new float[faces.size() * 12], uvs = new float[faces.size() * 12];
		int at = 0;
		for (Face face : faces) {
			Face cut = crop(face, minX, minY, maxX, maxY);
			if (cut == null)
				continue;
			for (int corner : order) {
				verts[at] = (cut.xy[corner * 2] - (minX + maxX) / 2) / (maxX - minX);
				verts[at + 1] = (cut.xy[corner * 2 + 1] - (minY + maxY) / 2) / (maxY - minY);
				uvs[at] = cut.uv[corner * 2];
				uvs[at + 1] = cut.uv[corner * 2 + 1];
				at += 2;
			}
		}
		return new Icon(texture, Arrays.copyOf(verts, at), Arrays.copyOf(uvs, at));
	}

	/** Cuts a face down to the rectangle, moving its texture coordinates with it. Null if none is left. */
	private static Face crop(Face face, float minX, float minY, float maxX, float maxY) {
		float[] xy = face.xy, uv = face.uv;
		float ax = xy[2] - xy[0], ay = xy[3] - xy[1], bx = xy[6] - xy[0], by = xy[7] - xy[1];
		float a2 = ax * ax + ay * ay, b2 = bx * bx + by * by;
		if (a2 <= 0 || b2 <= 0)
			return null;
		float[] outXy = new float[8], outUv = new float[8];
		float left = Float.MAX_VALUE, right = -Float.MAX_VALUE, top = Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
		for (int i = 0; i < 8; i += 2) {
			float x = Math.max(minX, Math.min(maxX, xy[i])), y = Math.max(minY, Math.min(maxY, xy[i + 1]));
			float a = ((x - xy[0]) * ax + (y - xy[1]) * ay) / a2;
			float b = ((x - xy[0]) * bx + (y - xy[1]) * by) / b2;
			outXy[i] = x;
			outXy[i + 1] = y;
			outUv[i] = uv[0] + a * (uv[2] - uv[0]) + b * (uv[6] - uv[0]);
			outUv[i + 1] = uv[1] + a * (uv[3] - uv[1]) + b * (uv[7] - uv[1]);
			left = Math.min(left, x);
			right = Math.max(right, x);
			top = Math.min(top, y);
			bottom = Math.max(bottom, y);
		}
		return right - left > 1e-4f && bottom - top > 1e-4f ? new Face(face.depth, outXy, outUv) : null;
	}

	private static ModelPart find(ModelPart part, String name) {
		Map<String, ModelPart> children = ((IModelPart) (Object) part).getChildren();
		ModelPart direct = children.get(name);
		if (direct != null)
			return direct;
		for (ModelPart child : children.values()) {
			ModelPart found = find(child, name);
			if (found != null)
				return found;
		}
		return null;
	}

	/** Gathers the faces that point forward (-Z). Part rotations are ignored. */
	private static void collect(ModelPart part, float ox, float oy, float oz, List<Face> faces) {
		for (ModelPart.Cube cube : ((IModelPart) (Object) part).getCuboids()) {
			float front = Float.MAX_VALUE;
			for (ModelPart.Polygon polygon : cube.polygons)
				for (ModelPart.Vertex vertex : polygon.vertices())
					front = Math.min(front, vertex.worldZ());
			for (ModelPart.Polygon polygon : cube.polygons) {
				ModelPart.Vertex[] v = polygon.vertices();
				if (v.length != 4)
					continue;
				boolean facing = true;
				for (ModelPart.Vertex vertex : v)
					facing &= Math.abs(vertex.worldZ() - front) < 1e-4f;
				if (!facing)
					continue;
				float[] xy = new float[8], uv = new float[8];
				for (int i = 0; i < 4; i++) {
					xy[i * 2] = v[i].worldX() + ox;
					xy[i * 2 + 1] = v[i].worldY() + oy;
					uv[i * 2] = v[i].u();
					uv[i * 2 + 1] = v[i].v();
				}
				faces.add(new Face(front + oz, xy, uv));
			}
		}
		for (ModelPart child : ((IModelPart) (Object) part).getChildren().values())
			collect(child, ox + child.x / 16f, oy + child.y / 16f, oz + child.z / 16f, faces);
	}
}
