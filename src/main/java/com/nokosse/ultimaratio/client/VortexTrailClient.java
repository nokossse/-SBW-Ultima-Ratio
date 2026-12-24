package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nokosse.ultimaratio.UltimaRatio;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector4d;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Condensation in hard turns, War Thunder style: a thin white vortex off each wingtip and a sheet of vapor over the wings.
 * Purely client-side and driven by how fast the nose turns, so it shows on every jet in sight.
 */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public final class VortexTrailClient {
    /**
     * Per airplane, in blocks in the vehicle's frame (x = out to the right, z = forward), read off the models: the right
     * wingtip the vortex leaves from, and the upper surface the vapor lies on.
     */
    private record Wing(Vec3 tip, Vec3 rootFront, Vec3 rootBack, Vec3 outFront, Vec3 outBack) {
        static Wing of(Vec3 tip, double rootX, double rootLead, double rootTrail, double rootY,
                       double outX, double outLead, double outTrail, double outY) {
            return new Wing(tip, new Vec3(rootX, rootY, rootLead), new Vec3(rootX, rootY, rootTrail),
                    new Vec3(outX, outY, outLead), new Vec3(outX, outY, outTrail));
        }
    }

    private static final Map<String, Wing> WINGS = Map.of(
            "ultimaratio:rafale_c", Wing.of(new Vec3(5.4, 1.75, -3.1), 1.45, 1.1, -4.4, 1.95, 5.2, -2.5, -4.1, 1.85),
            "ultimaratio:eurofighter", Wing.of(new Vec3(5.75, 1.6, -4.0), 1.2, 2.3, -4.3, 1.75, 5.2, -2.9, -4.1, 1.75),
            "ultimaratio:f35a", Wing.of(new Vec3(5.4, 2.1, -2.65), 1.7, 0.6, -3.4, 2.35, 5.3, -1.9, -3.1, 2.15),
            "ultimaratio:jas39e", Wing.of(new Vec3(5.0, 1.9, -4.2), 1.4, 0.4, -5.5, 2.2, 4.85, -3.5, -5.5, 2.2),
            "ultimaratio:a400m", Wing.of(new Vec3(25.2, 7.0, -2.0), 3.2, 4.6, -4.2, 8.05, 24.5, -2.7, -5.7, 7.9),
            "ultimaratio:mq9_reaper", Wing.of(new Vec3(12.8, 2.8, -0.85), 0.75, 0.25, -1.8, 2.8, 12.7, -0.25, -1.35, 2.9),
            "superbwarfare:a_10a", Wing.of(new Vec3(6.6, 1.8, -0.4), 1.0, 0.75, -1.33, 1.95, 6.6, 0.55, -1.3, 1.9),
            "superbwarfare:j_16", Wing.of(new Vec3(7.4, 2.35, -3.5), 2.0, 0.4, -4.9, 2.45, 7.1, -4.1, -6.0, 2.45));

    /** Made by tools/vapor_texture.py. */
    private static final ResourceLocation VAPOR = new ResourceLocation(UltimaRatio.MODID, "textures/effect/vapor.png");

    /** Turn rate of the nose, degrees per second: vapor appears at MIN and is at its thickest at FULL. */
    private static final float MIN_TURN = 14F;
    private static final float FULL_TURN = 32F;
    /** The wing sheet only comes with a hard pull (nose moving towards the canopy), in degrees per second. */
    private static final float MIN_PULL = 24F;
    private static final float FULL_PULL = 40F;
    /** Below this airspeed (km/h) the wing cannot pull enough to condense anything. */
    private static final float MIN_KMH = 180F;
    /** Ticks a trail point lasts. */
    private static final int LIFE = 30;

    private record Point(Vec3 right, Vec3 left, float strength, long born) {
    }

    private static final class Jet {
        final VehicleEntity vehicle;
        final Wing wing;
        /** Where the two vortices start. */
        final Vec3 right, left;
        final ArrayDeque<Point> points = new ArrayDeque<>();
        Vec3 nose;
        float strength, strengthO;
        /** Same for the wing sheet, fed by pulling up only. */
        float lift, liftO;

        Jet(VehicleEntity vehicle, Wing wing, Vec3[] tips) {
            this.vehicle = vehicle;
            this.wing = wing;
            this.right = tips[0];
            this.left = tips[1];
        }
    }

    private static final Map<VehicleEntity, Jet> JETS = new HashMap<>();
    private static final Map<ResourceLocation, Vec3[]> TIP_CACHE = new HashMap<>();
    private static Level lastLevel;
    private static long ticks;

    private VortexTrailClient() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        var mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.isPaused()) {
            return;
        }
        if (mc.level != lastLevel) {
            JETS.clear();
            TIP_CACHE.clear();
            lastLevel = mc.level;
        }
        if (mc.level == null) {
            return;
        }
        ticks++;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof VehicleEntity vehicle && !JETS.containsKey(vehicle)) {
                ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(vehicle.getType());
                Wing wing = WINGS.get(String.valueOf(id));
                if (wing != null) {
                    JETS.put(vehicle, new Jet(vehicle, wing, TIP_CACHE.computeIfAbsent(id, key -> tips(key, wing))));
                }
            }
        }
        JETS.values().removeIf(jet -> {
            tick(jet);
            return jet.vehicle.isRemoved() && jet.points.isEmpty();
        });
    }

    /** Bones whose pivot, set in Blockbench, is where a vortex starts: {right, left}. */
    private static final String[][] TIP_BONES = {
            {"wing_right_edge", "wing_left_edge"}, // Rafale
            {"move_pylon_tip_r", "move_pylon_tip_l"}}; // Gripen's wing_edge_right / left, renamed by jas39_geo.py

    /** {right, left} vortex starts, from the model's wingtip bones when it has them, else the wing's own point. */
    private static Vec3[] tips(ResourceLocation id, Wing wing) {
        ResourceLocation geo = new ResourceLocation(id.getNamespace(), "models/bedrock/vehicle/" + id.getPath() + ".geo.json");
        Map<String, Vec3> pivots = new HashMap<>();
        try (var reader = Minecraft.getInstance().getResourceManager().openAsReader(geo)) {
            var bones = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("minecraft:geometry")
                    .get(0).getAsJsonObject().getAsJsonArray("bones");
            for (var element : bones) {
                var bone = element.getAsJsonObject();
                if (bone.has("pivot")) {
                    var p = bone.getAsJsonArray("pivot");
                    // model pixels to the vehicle's frame
                    pivots.put(bone.get("name").getAsString(), new Vec3(p.get(0).getAsDouble() / 16,
                            p.get(1).getAsDouble() / 16, -p.get(2).getAsDouble() / 16));
                }
            }
        } catch (IOException ignored) {
            // no readable model: the fixed points below
        }
        for (String[] names : TIP_BONES) {
            if (pivots.containsKey(names[0]) && pivots.containsKey(names[1])) {
                return new Vec3[]{pivots.get(names[0]), pivots.get(names[1])};
            }
        }
        return new Vec3[]{wing.tip, new Vec3(-wing.tip.x, wing.tip.y, wing.tip.z)};
    }

    private static void tick(Jet jet) {
        while (!jet.points.isEmpty() && ticks - jet.points.peekFirst().born >= LIFE) {
            jet.points.removeFirst();
        }
        VehicleEntity v = jet.vehicle;
        if (v.isRemoved()) {
            return;
        }
        Matrix4d transform = v.getTransformFromString("Default", 1F);
        Vec3 nose = local(v, transform, 0, 0, 1).subtract(local(v, transform, 0, 0, 0)).normalize();
        double kmh = Math.sqrt(v.distanceToSqr(v.xo, v.yo, v.zo)) * 72;
        float target = 0F, liftTarget = 0F;
        if (jet.nose != null && !v.onGround() && !v.isWreck() && kmh > MIN_KMH) {
            double turn = Math.toDegrees(Math.acos(Mth.clamp(nose.dot(jet.nose), -1, 1))) * 20;
            target = (float) Mth.clamp((turn - MIN_TURN) / (FULL_TURN - MIN_TURN), 0, 1);
            // the part of the nose's movement that goes up through the canopy: negative when pushing the nose down
            Vec3 up = local(v, transform, 0, 1, 0).subtract(local(v, transform, 0, 0, 0)).normalize();
            double pull = Math.toDegrees(nose.subtract(jet.nose).dot(up)) * 20;
            liftTarget = (float) Mth.clamp((pull - MIN_PULL) / (FULL_PULL - MIN_PULL), 0, 1);
        }
        jet.nose = nose;
        jet.strengthO = jet.strength;
        // forms fast, lingers a little: a mouse-flown jet's turn rate jitters from tick to tick
        jet.strength += (target - jet.strength) * (target > jet.strength ? 0.4F : 0.15F);
        if (jet.strength < 0.02F) {
            jet.strength = 0F;
        }
        jet.liftO = jet.lift;
        // gone quickly once the stick is released or pushed
        jet.lift += (liftTarget - jet.lift) * (liftTarget > jet.lift ? 0.25F : 0.35F);
        if (jet.lift < 0.02F) {
            jet.lift = 0F;
        }
        // points are kept while a trail is alive, strength 0 ones making the gap between two turns
        if (jet.strength > 0F || !jet.points.isEmpty()) {
            jet.points.addLast(new Point(local(v, transform, jet.right), local(v, transform, jet.left), jet.strength, ticks));
        }
    }

    private static Vec3 local(VehicleEntity v, Matrix4d transform, double x, double y, double z) {
        Vector4d w = v.transformPosition(transform, x, y, z);
        return new Vec3(w.x, w.y, w.z);
    }

    private static Vec3 local(VehicleEntity v, Matrix4d transform, Vec3 p) {
        return local(v, transform, p.x, p.y, p.z);
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || JETS.isEmpty()) {
            return;
        }
        var mc = Minecraft.getInstance();
        float partial = event.getPartialTick();
        Vec3 cam = event.getCamera().getPosition();
        TextureAtlas atlas = (TextureAtlas) mc.getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        TextureAtlasSprite sprite = atlas.getSprite(new ResourceLocation("minecraft", "generic_7"));
        RenderType type = RenderType.entityTranslucent(TextureAtlas.LOCATION_PARTICLES);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Draw draw = new Draw(buffers.getBuffer(type), event.getPoseStack().last().pose(), cam, sprite);

        for (Jet jet : JETS.values()) {
            // the newest point is ahead of the jet as drawn this frame: the ribbon ends on the live wingtip instead
            int stored = jet.points.size() - (jet.vehicle.isRemoved() ? 0 : 1);
            Point previous = null;
            int i = 0;
            for (Point point : jet.points) {
                if (i++ >= stored) {
                    break;
                }
                if (previous != null) {
                    draw.segment(previous.right, point.right, previous, point, partial);
                    draw.segment(previous.left, point.left, previous, point, partial);
                }
                previous = point;
            }
            if (jet.vehicle.isRemoved()) {
                continue;
            }
            float strength = Mth.lerp(partial, jet.strengthO, jet.strength);
            Matrix4d transform = jet.vehicle.getTransformFromString("Default", partial);
            if (previous != null) {
                Point live = new Point(local(jet.vehicle, transform, jet.right), local(jet.vehicle, transform, jet.left),
                        strength, ticks);
                draw.segment(previous.right, live.right, previous, live, partial);
                draw.segment(previous.left, live.left, previous, live, partial);
            }
        }
        buffers.endBatch(type);

        // entityNoOutline: translucent without the alpha cut-off of the entity shaders (no hard edges) or depth writes
        RenderType sheetType = RenderType.entityNoOutline(VAPOR);
        Draw sheet = new Draw(buffers.getBuffer(sheetType), draw.matrix, cam, sprite);
        float time = (ticks % 24000) + partial;
        for (Jet jet : JETS.values()) {
            float strength = Mth.lerp(partial, jet.liftO, jet.lift);
            if (strength > 0F && !jet.vehicle.isRemoved()) {
                Matrix4d transform = jet.vehicle.getTransformFromString("Default", partial);
                // two layers sliding at different speeds: the wisps keep changing shape instead of just scrolling
                wingVapor(sheet, jet, transform, strength, time, 0.05, 0.55F, 3.1, 0.45F);
                wingVapor(sheet, jet, transform, strength, time, 0.16, 0.35F, 4.7, 0.7F);
            }
        }
        buffers.endBatch(sheetType);
    }

    private static final int SPAN_STEPS = 10, CHORD_STEPS = 10;
    /** The sheet trails off this far behind the wing, in chords. */
    private static final double OVERHANG = 1.3;

    /** A sheet of condensation hugging the top of each wing, its texture streaming aft. */
    private static void wingVapor(Draw draw, Jet jet, Matrix4d transform, float strength, float time,
                                  double height, float opacity, double tile, float speed) {
        Wing w = jet.wing;
        double chord = w.rootFront.z - w.rootBack.z;
        int light = draw.light(jet.vehicle.position().add(0, 3, 0));
        float scroll = (time * speed) % 1F;
        Vec3[][] pos = new Vec3[SPAN_STEPS + 1][CHORD_STEPS + 1];
        float[][] alpha = new float[SPAN_STEPS + 1][CHORD_STEPS + 1];
        float[][] us = new float[SPAN_STEPS + 1][CHORD_STEPS + 1];
        float[][] vs = new float[SPAN_STEPS + 1][CHORD_STEPS + 1];
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i <= SPAN_STEPS; i++) {
                double span = (double) i / SPAN_STEPS;
                Vec3 front = w.rootFront.lerp(w.outFront, span), back = w.rootBack.lerp(w.outBack, span);
                for (int j = 0; j <= CHORD_STEPS; j++) {
                    double aft = OVERHANG * j / CHORD_STEPS;
                    Vec3 p = front.add(back.subtract(front).scale(aft));
                    // lifts off the skin going aft, rippling
                    double swell = Math.sin(Math.PI * Math.min(1, aft / OVERHANG * 1.15));
                    double ripple = 1 + 0.35 * Math.sin(time * 2.6 + i * 1.3 - j * 1.9 + side);
                    pos[i][j] = local(jet.vehicle, transform, side * p.x, p.y + height * (0.3 + swell * ripple * chord * 0.6), p.z);
                    alpha[i][j] = strength * opacity * (float) (smooth(aft / 0.18) * smooth((OVERHANG - aft) / 0.75)
                            * smooth(0.35 + span / 0.2) * smooth((1 - span) / 0.3));
                    us[i][j] = (float) (p.x / tile) + (side > 0 ? 0F : 0.37F);
                    vs[i][j] = (float) (p.z / (tile * 1.6)) + scroll;
                }
            }
            for (int i = 0; i < SPAN_STEPS; i++) {
                for (int j = 0; j < CHORD_STEPS; j++) {
                    draw.uv(pos[i][j], alpha[i][j], us[i][j], vs[i][j], light);
                    draw.uv(pos[i + 1][j], alpha[i + 1][j], us[i + 1][j], vs[i + 1][j], light);
                    draw.uv(pos[i + 1][j + 1], alpha[i + 1][j + 1], us[i + 1][j + 1], vs[i + 1][j + 1], light);
                    draw.uv(pos[i][j + 1], alpha[i][j + 1], us[i][j + 1], vs[i][j + 1], light);
                }
            }
        }
    }

    /** 0 below 0, 1 above 1, eased in between. */
    private static double smooth(double x) {
        double t = Mth.clamp(x, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private record Draw(VertexConsumer vc, Matrix4f matrix, Vec3 cam, TextureAtlasSprite sprite) {
        /** A camera-facing ribbon piece, opaque in the middle and fading out to both edges. */
        void segment(Vec3 from, Vec3 to, Point a, Point b, float partial) {
            float ageA = age(a, partial), ageB = age(b, partial);
            float alphaA = 0.7F * a.strength * (1F - ageA), alphaB = 0.7F * b.strength * (1F - ageB);
            if (alphaA <= 0F && alphaB <= 0F) {
                return;
            }
            Vec3 side = to.subtract(from).cross(from.subtract(cam)).normalize();
            Vec3 wideA = side.scale(0.12 + 0.45 * ageA), wideB = side.scale(0.12 + 0.45 * ageB);
            int light = light(to);
            for (int s = -1; s <= 1; s += 2) {
                vertex(from, alphaA, 0.5F, light);
                vertex(to, alphaB, 0.5F, light);
                vertex(to.add(wideB.scale(s)), 0F, 0.5F, light);
                vertex(from.add(wideA.scale(s)), 0F, 0.5F, light);
            }
        }

        private float age(Point p, float partial) {
            return Mth.clamp((ticks - p.born + partial) / LIFE, 0F, 1F);
        }

        private int light(Vec3 pos) {
            return LevelRenderer.getLightColor(Minecraft.getInstance().level, BlockPos.containing(pos));
        }

        /** Ribbon vertex: all on the sprite's solid centre, the softness comes from the alpha. */
        private void vertex(Vec3 pos, float alpha, float uv, int light) {
            uv(pos, alpha, Mth.lerp(uv, sprite.getU0(), sprite.getU1()), Mth.lerp(uv, sprite.getV0(), sprite.getV1()), light);
        }

        private void uv(Vec3 pos, float alpha, float u, float v, int light) {
            vc.vertex(matrix, (float) (pos.x - cam.x), (float) (pos.y - cam.y), (float) (pos.z - cam.z))
                    .color(1F, 1F, 1F, alpha).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                    .normal(0F, 1F, 0F).endVertex();
        }
    }
}
