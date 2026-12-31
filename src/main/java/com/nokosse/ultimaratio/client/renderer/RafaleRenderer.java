package com.nokosse.ultimaratio.client.renderer;

import com.atsuishio.superbwarfare.client.model.entity.VehicleModelInstance;
import com.atsuishio.superbwarfare.client.renderer.entity.GeoVehicleRenderer;
import com.atsuishio.superbwarfare.data.gun.GunData;
import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile;
import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.atsuishio.superbwarfare.resource.model.ProjectileModelReloadListener;
import com.atsuishio.superbwarfare.resource.model.VehicleModelReloadListener;
import com.google.gson.JsonObject;
import com.github.mcmodderanchor.simplebedrockmodel.v1.client.renderer.BedrockModelRenderTypes;
import com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.baked.BakedBedrockModel;
import com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.runtime.BakedModelInstance;
import com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.runtime.BoneState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nokosse.ultimaratio.client.FighterRadarClient;
import com.nokosse.ultimaratio.client.JetHud;
import com.nokosse.ultimaratio.client.TopoMapClient;
import java.util.function.Function;
import com.nokosse.ultimaratio.entity.Loadout;
import com.nokosse.ultimaratio.entity.RafaleEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class RafaleRenderer extends GeoVehicleRenderer<RafaleEntity> {
    // Cockpit dashboard: separate model + x128 texture so the airframe texture stays small.
    private static final ResourceLocation COMMANDS_MODEL =
            new ResourceLocation("ultimaratio", "models/bedrock/vehicle/rafale_commands.geo.json");
    private static final ResourceLocation COMMANDS_TEXTURE =
            new ResourceLocation("ultimaratio", "textures/bedrock/vehicle/rafale_commands.png");

    private static final String GLASS_BONE = "move_translucent";
    private static final String RADAR_BONE = "move_radar_display";
    /** Gripen only: its second display and its HUD glass. */
    private static final String RWR_BONE = "move_rwr_display";
    private static final String MAP_BONE = "move_map_display";
    private static final String HUD_GLASS_BONE = "move_translucent_hud";
    /** The HUD picture (JetHud) on that glass. */
    private static final String HUD_BONE = "move_hud_display";

    private static final String[] PETALS = petals();

    private BakedBedrockModel commandsBaked;
    private BakedModelInstance commandsInstance;

    public RafaleRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    /** move_reactor_{interior,exterior}_extend_{left,right}{,2..16}: the 16 + 16 petals of each EJ200-style nozzle
     * (Eurofighter, F-35A: single engine, left only). Models without them skip it. */
    private static String[] petals() {
        List<String> names = new ArrayList<>();
        for (String ring : new String[]{"interior", "exterior"}) {
            for (String side : new String[]{"left", "right"}) {
                for (int i = 1; i <= 16; i++) {
                    names.add("move_reactor_" + ring + "_extend_" + side + (i == 1 ? "" : i));
                }
            }
        }
        return names.toArray(String[]::new);
    }

    @Override
    public void transformCustomModelPart(
            RafaleEntity entity,
            VehicleModelInstance instance,
            PoseStack poseStack,
            float entityYaw,
            float partialTicks
    ) {
        super.transformCustomModelPart(entity, instance, poseStack, entityYaw, partialTicks);

        BoneState glass = instance.getBone(GLASS_BONE);
        if (glass != null) {
            glass.visible = false;
        }
        // the F-35A's screen is part of its airframe model: radarScreen draws it, with the radar's texture
        this.hideBone(instance, RADAR_BONE);
        this.hideBone(instance, RWR_BONE);
        this.hideBone(instance, MAP_BONE);
        this.hideBone(instance, HUD_GLASS_BONE);
        this.hideBone(instance, HUD_BONE);
        // Gripen: the Damocles designation pod is only carried along with AGMs
        BoneState damocles = instance.getBone("move_damocles");
        if (damocles != null) {
            damocles.visible = Arrays.asList(Loadout.current(entity)).contains("AGM65");
        }

        if (entity.isWreck()) {
            return;
        }

        // Same flap channels and gains as SBW's A-10 renderer.
        this.flap(instance, "move_wingLR", 1.5F * Mth.lerp(partialTicks, entity.getFlap1LRotO(), entity.getFlap1LRot()));
        this.flap(instance, "move_wingRR", 1.5F * Mth.lerp(partialTicks, entity.getFlap1RRotO(), entity.getFlap1RRot()));
        this.flap(instance, "move_wingLR2", 1.5F * Mth.lerp(partialTicks, entity.getFlap1L2RotO(), entity.getFlap1L2Rot()));
        this.flap(instance, "move_wingRR2", 1.5F * Mth.lerp(partialTicks, entity.getFlap1R2RotO(), entity.getFlap1R2Rot()));
        this.flap(instance, "move_wingLB", Mth.lerp(partialTicks, entity.getFlap2LRotO(), entity.getFlap2LRot()));
        this.flap(instance, "move_wingRB", Mth.lerp(partialTicks, entity.getFlap2RRotO(), entity.getFlap2RRot()));

        float spin = Mth.rotLerp(partialTicks, entity.reactorSpinO, entity.reactorSpin) * Mth.DEG_TO_RAD;
        this.spin(instance, "move_reactor_left_rotation", spin);
        this.spin(instance, "move_reactor_right_rotation", -spin);

        float stage = Mth.lerp(partialTicks, entity.nozzleOpenO, entity.nozzleOpen);
        // at full reheat the inner ring opens first, then the outer one, each back to straight (its own bind tilt:
        // Eurofighter / F-35A 7 and 9 degrees, Rafale 7 and 5)
        float inner = Mth.clamp(stage, 0F, 1F);
        float outer = Mth.clamp(stage - 1F, 0F, 1F);
        for (String name : PETALS) {
            float open = name.contains("interior") ? inner : outer;
            BoneState petal = instance.getBone(name);
            if (petal == null || petal.rotation == null) {
                continue;
            }
            // Each petal's bind tilts it in towards the nozzle axis about its own X or Y (the other is 0), after its Z roll:
            // opening scales that tilt down to straight.
            Vector3f bind = petal.definition().bindEulerRotation();
            petal.rotation.identity().rotateZYX(bind.z, bind.y * (1F - open), bind.x * (1F - open));
        }

        // Rudder keeps its bind tilt (X 57.25) and swings around its own local Z axis.
        BoneState rudder = instance.getBone("move_weiyiL");
        if (rudder != null && rudder.rotation != null) {
            float yaw = Mth.clamp(Mth.lerp(partialTicks, entity.getFlap3RotO(), entity.getFlap3Rot()), -20F, 20F);
            rudder.rotation.set(rudder.definition().bindRotation());
            rudder.rotation.rotateZ(yaw * Mth.DEG_TO_RAD);
        }
    }

    @Override
    public void renderCustomPart(
            RafaleEntity entity,
            VehicleModelInstance instance,
            PoseStack poseStack,
            float entityYaw,
            float partialTicks,
            MultiBufferSource buffer,
            int packedLight
    ) {
        super.renderCustomPart(entity, instance, poseStack, entityYaw, partialTicks, buffer, packedLight);

        BakedBedrockModel baked = this.hasCommands() ? VehicleModelReloadListener.INSTANCE.getModel(this.commandsModel()) : null;
        if (baked != null) {
            if (baked != this.commandsBaked) {
                this.commandsBaked = baked;
                this.commandsInstance = baked.createInstance();
            }
            // Same pose stack as the airframe (vehicle axis + scale), so it sits exactly where it was in the Rafale model.
            this.commandsInstance.resetPose();
            this.hideBone(this.commandsInstance, GLASS_BONE);
            this.hideBone(this.commandsInstance, RADAR_BONE);
            this.hideBone(this.commandsInstance, HUD_BONE);
            this.commandsInstance.renderToBuffer(
                    poseStack,
                    buffer,
                    RenderType.entityTranslucent(this.commandsTexture()),
                    BedrockModelRenderTypes.polyMeshCutout(this.commandsTexture()),
                    packedLight,
                    OverlayTexture.NO_OVERLAY
            );
            this.screen(entity, this.commandsInstance, RADAR_BONE, FighterRadarClient.texture(), poseStack, buffer);
        }

        this.screen(entity, instance, RADAR_BONE, FighterRadarClient.texture(), poseStack, buffer);
        this.screen(entity, instance, RWR_BONE, FighterRadarClient.rwrTexture(), poseStack, buffer);
        this.screen(entity, instance, MAP_BONE, TopoMapClient.texture(), poseStack, buffer);
        this.stores(entity, instance, poseStack, entityYaw, partialTicks, buffer, packedLight);

        // Glass and HUD planes last, in a translucent pass that does not write depth.
        this.glass(instance, GLASS_BONE, this.getTextureLocation(entity), poseStack, buffer, packedLight);
        this.glass(instance, HUD_GLASS_BONE, this.getTextureLocation(entity), poseStack, buffer, packedLight);
        if (this.commandsInstance != null) {
            this.glass(this.commandsInstance, GLASS_BONE, this.commandsTexture(), poseStack, buffer, packedLight);
        }

        // over the glass; same condition as the screen HUD it replaces
        if (JetHud.replacesScreenHud()) {
            this.screen(entity, instance, HUD_BONE, JetHud.TEXTURE, UrRenderTypes.HUD, poseStack, buffer);
            if (this.commandsInstance != null) {
                this.screen(entity, this.commandsInstance, HUD_BONE, JetHud.TEXTURE, UrRenderTypes.HUD, poseStack, buffer);
            }
        }

        float reheat = Mth.lerp(partialTicks, entity.afterburnerO, entity.afterburner);
        // Hot gas shimmers whenever the engine runs: faint at idle, plain at full dry thrust (power gauge 0..1).
        float heat = entity.engineSoundOn() ? 0.35F + 0.65F * Mth.clamp(Math.abs(entity.getPower()), 0F, 1F) : 0F;
        if (!entity.isWreck() && (reheat > 0.01F || heat > 0F)) {
            // Airflow stretches the plume a little at speed: +25% at 900 km/h.
            float speed = 1F + 0.25F * (float) Mth.clamp(entity.getAbsoluteSpeed() * 72 / 900.0, 0, 1);
            float time = (entity.tickCount % 24000) + partialTicks;
            float spin = Mth.rotLerp(partialTicks, entity.reactorSpinO, entity.reactorSpin) * Mth.DEG_TO_RAD;
            // 0..1, the petal animation itself: the plume widens and lengthens exactly as the nozzle opens
            float open = Mth.lerp(partialTicks, entity.nozzleOpenO, entity.nozzleOpen) / 2F;
            this.afterburner(entity.getId() * 2, instance, "move_reactor_left_rotation", poseStack, spin, reheat, heat, open, speed, time);
            this.afterburner(entity.getId() * 2 + 1, instance, "move_reactor_right_rotation", poseStack, -spin, reheat, heat, open, speed, time + 17.3F);
        }
    }

    /** Dashboard model, drawn with rafale_commands.png (the Eurofighter's has the same UV layout). */
    protected ResourceLocation commandsModel() {
        return COMMANDS_MODEL;
    }

    protected ResourceLocation commandsTexture() {
        return COMMANDS_TEXTURE;
    }

    /** A separate dashboard model; the F-35A and the Gripen have it in the airframe. */
    protected boolean hasCommands() {
        return true;
    }

    // M88 nozzle, measured on the geo (bone frame, blocks, +Z = aft): exit plane 8.16 px behind the turbine pivot, inner radius ~5.9 px.
    protected float nozzleZ() {
        return 0.51F;
    }

    protected float nozzleR() {
        return 0.36F;
    }

    /** Records a running nozzle; AfterburnerFx draws it. Stage 0.2 = min reheat (short, blue-violet), 1 = full. */
    private void afterburner(int key, VehicleModelInstance instance, String boneName, PoseStack poseStack,
                             float spin, float reheat, float heat, float open, float speed, float time) {
        BoneState bone = instance.getBone(boneName);
        if (bone == null) {
            return;
        }
        poseStack.pushPose();
        // Same attachment as SBW muzzle flares: bone global transform, then its pivot = turbine centre.
        poseStack.mulPoseMatrix(bone.getGlobalTransform(instance));
        var def = bone.definition();
        poseStack.translate(def.pivotX(), def.pivotY(), def.pivotZ());
        // the bone spins with the turbine: undo it so the turbulence and the nozzle glow do not rotate with it
        Matrix4f m = new Matrix4f(poseStack.last().pose()).rotateZ(-spin);
        float full = Mth.clamp((reheat - 0.2F) / 0.8F, 0F, 1F);
        float length = nozzleR() * (4.5F + 5F * full + 6F * open) * speed;
        // the metal opens less than the jet swells: the glow keeps to the petals
        AfterburnerFx.add(key, m, nozzleZ(), nozzleR() * (0.92F + 0.32F * open), nozzleR() * (1F + 0.12F * open), length, reheat, heat, time);
        poseStack.popPose();
    }

    /** True while a pylon store is drawn: its launch animation must not play (BasicProjectileAnimationMixin). */
    public static boolean drawingStore;

    private final Map<String, Entity> storeModels = new HashMap<>();

    /** The missiles on the pylons (one per round loaded), and the loadout screen's pylon highlight. */
    private void stores(RafaleEntity entity, VehicleModelInstance instance, PoseStack poseStack, float entityYaw,
                        float partialTicks, MultiBufferSource buffer, int packedLight) {
        List<Loadout.Station> stations = Loadout.stations(entity);
        if (stations.isEmpty() || entity.isWreck()) { // a wreck hangs no stores
            return;
        }
        for (var store : Loadout.stores().entrySet()) {
            GunData gun = entity.getGunData(store.getKey());
            if (gun == null) {
                continue;
            }
            List<Vec3> positions = gun.get(GunProp.SHOOT_POS).getPositions();
            int loaded = entity.loadoutPreview ? positions.size() : Math.min(RafaleEntity.ammo(gun, positions.size()), positions.size());
            if (store.getValue().has("Pod")) {
                loaded = 0; // no projectile: the pod itself is drawn like a rack, while one is aboard
                if (!entity.loadoutPreview && entity.jamState() == RafaleEntity.JAM_NONE) {
                    continue;
                }
            }
            this.racks(store.getValue(), store.getKey(), positions, stations, instance, poseStack, buffer, packedLight);
            for (int i = 0; i < loaded; i++) {
                Loadout.Mount mount = Loadout.mount(stations, store.getKey(), positions.get(i));
                BoneState bone = mount == null ? null : instance.getBone(stations.get(mount.station()).dummy()[mount.side()]);
                Entity missile = this.storeModel(entity, gun.get(GunProp.PROJECTILE).getItemId());
                if (bone == null || missile == null) {
                    continue;
                }
                float scale = store.getValue().get("Scale").getAsFloat();
                poseStack.pushPose();
                poseStack.mulPoseMatrix(bone.getGlobalTransform(instance));
                var def = bone.definition();
                poseStack.translate(def.pivotX(), def.pivotY(), def.pivotZ());
                // racks are mirror-symmetric, so x needs no flip; data z is model -z
                poseStack.translate(mount.offset().x, mount.offset().y, -mount.offset().z);
                // [up, aft] so this model's body hangs where the dummy puts a Meteor's
                if (store.getValue().has("Offset")) {
                    var offset = store.getValue().getAsJsonArray("Offset");
                    poseStack.translate(0, offset.get(0).getAsDouble(), offset.get(1).getAsDouble());
                }
                poseStack.scale(scale, scale, scale);
                poseStack.mulPose(Axis.YP.rotationDegrees(180F));
                drawingStore = true;
                Minecraft.getInstance().getEntityRenderDispatcher().render(missile, 0, 0, 0, entityYaw, partialTicks, poseStack, buffer, packedLight);
                drawingStore = false;
                poseStack.popPose();
            }
        }
        if (entity.loadoutPreview) {
            entity.pylonsOnScreen = this.onScreen(instance, stations, poseStack);
        }
        for (int i = 0; i < stations.size(); i++) {
            if (i == entity.highlight || i == entity.selected) {
                // selected: orange; only hovered: cyan
                float[] color = i == entity.selected ? new float[]{1F, 0.55F, 0F} : new float[]{0F, 0.7F, 1F};
                for (String name : stations.get(i).pylon()) {
                    this.glow(entity, instance, name, color, poseStack, buffer);
                }
            }
        }
    }

    private final Map<String, BakedModelInstance> rackModels = new HashMap<>();
    private final Map<String, BakedBedrockModel> rackBaked = new HashMap<>();

    /** The bomb racks: one per station side carrying the store, still there once its bombs are gone. */
    private void racks(JsonObject store, String name, List<Vec3> positions, List<Loadout.Station> stations,
                       VehicleModelInstance instance, PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        if (!store.has("RackModel")) {
            return;
        }
        BakedBedrockModel baked = ProjectileModelReloadListener.INSTANCE.getModel(new ResourceLocation(store.get("RackModel").getAsString()));
        if (baked == null) {
            return;
        }
        // a resource reload bakes new models: the instance must follow
        if (this.rackBaked.put(name, baked) != baked) {
            this.rackModels.put(name, baked.createInstance());
        }
        ResourceLocation texture = new ResourceLocation(store.get("RackTexture").getAsString());
        Set<BoneState> drawn = new HashSet<>();
        for (Vec3 position : positions) {
            Loadout.Mount mount = Loadout.mount(stations, name, position);
            BoneState bone = mount == null ? null : instance.getBone(stations.get(mount.station()).dummy()[mount.side()]);
            if (bone == null || !drawn.add(bone)) {
                continue;
            }
            var offset = store.getAsJsonArray("RackOffset");
            float scale = store.get("Scale").getAsFloat();
            poseStack.pushPose();
            poseStack.mulPoseMatrix(bone.getGlobalTransform(instance));
            var def = bone.definition();
            poseStack.translate(def.pivotX(), def.pivotY(), def.pivotZ());
            poseStack.translate(0, offset.get(0).getAsDouble(), offset.get(1).getAsDouble());
            poseStack.scale(scale, scale, scale);
            this.rackModels.get(name).renderToBuffer(poseStack, buffer, RenderType.entityCutout(texture),
                    BedrockModelRenderTypes.polyMeshCutout(texture), packedLight, OverlayTexture.NO_OVERLAY);
            poseStack.popPose();
        }
    }

    /** Each pylon's axis, taken from its bone, through the very matrices that draw it. */
    private float[][][] onScreen(VehicleModelInstance instance, List<Loadout.Station> stations, PoseStack poseStack) {
        float[][][] result = new float[stations.size()][][];
        for (int i = 0; i < stations.size(); i++) {
            result[i] = new float[stations.get(i).sides()][];
            for (int side = 0; side < stations.get(i).sides(); side++) {
                BoneState bone = instance.getBone(stations.get(i).pylon()[side]);
                if (bone == null) {
                    continue;
                }
                var def = bone.definition();
                Matrix4f matrix = new Matrix4f(poseStack.last().pose()).mul(bone.getGlobalTransform(instance))
                        .translate(def.pivotX(), def.pivotY(), def.pivotZ());
                Vector3f front = matrix.transformPosition(0F, 0F, stations.get(i).front(), new Vector3f());
                Vector3f back = matrix.transformPosition(0F, 0F, stations.get(i).aft(), new Vector3f());
                result[i][side] = new float[]{front.x, front.y, back.x, back.y};
            }
        }
        return result;
    }

    private Entity storeModel(RafaleEntity jet, String id) {
        Entity model = this.storeModels.get(id);
        if (model == null || model.level() != jet.level()) {
            model = EntityType.byString(id).map(type -> type.create(jet.level())).orElse(null);
            if (model != null) {
                model.tickCount = 1;
                if (model instanceof FastThrowableProjectile projectile) {
                    projectile.setSyncedTick(1); // its renderer draws nothing at 0
                }
                this.storeModels.put(id, model);
            }
        }
        return model;
    }

    /** Paints a bone again, additively: the same geometry passes the depth test and only brightens. */
    private void glow(RafaleEntity entity, BakedModelInstance instance, String name, float[] rgb, PoseStack poseStack, MultiBufferSource buffer) {
        BoneState bone = instance.getBone(name);
        if (bone == null) {
            return;
        }
        ResourceLocation texture = this.getTextureLocation(entity);
        instance.renderSingleBonePass(poseStack, instance.getIndex(name), buffer.getBuffer(UrRenderTypes.GLOW.apply(texture)),
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, rgb[0], rgb[1], rgb[2], 1F, true, false);
        instance.renderSingleBonePass(poseStack, instance.getIndex(name), buffer.getBuffer(UrRenderTypes.GLOW_POLY.apply(texture)),
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, rgb[0], rgb[1], rgb[2], 1F, false, false);
    }

    /** A live radar or RWR picture, full bright, only on the jet this client sits in. */
    private void screen(RafaleEntity entity, BakedModelInstance instance, String name, ResourceLocation picture,
                        PoseStack poseStack, MultiBufferSource buffer) {
        this.screen(entity, instance, name, picture, UrRenderTypes.SCREEN, poseStack, buffer);
    }

    private void screen(RafaleEntity entity, BakedModelInstance instance, String name, ResourceLocation picture,
                        Function<ResourceLocation, RenderType> type, PoseStack poseStack, MultiBufferSource buffer) {
        BoneState bone = instance.getBone(name);
        var player = Minecraft.getInstance().player;
        if (bone == null || picture == null || player == null || entity.getFirstPassenger() != player) {
            return;
        }
        bone.visible = true;
        instance.renderSingleBonePass(
                poseStack,
                instance.getIndex(name),
                buffer.getBuffer(type.apply(picture)),
                LightTexture.FULL_BRIGHT,
                OverlayTexture.NO_OVERLAY,
                1F, 1F, 1F, 1F,
                true,
                false
        );
        bone.visible = false;
    }

    private void hideBone(BakedModelInstance instance, String name) {
        BoneState bone = instance.getBone(name);
        if (bone != null) {
            bone.visible = false;
        }
    }

    private void glass(BakedModelInstance instance, String name, ResourceLocation texture, PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        BoneState bone = instance.getBone(name);
        // Thermal paints every quad white, so glass would hide what is behind it: skip it, like a real IR view.
        if (bone == null || ClientEventHandler.activeThermalImaging) {
            return;
        }
        bone.visible = true;
        instance.renderSingleBonePass(
                poseStack,
                instance.getIndex(name),
                buffer.getBuffer(UrRenderTypes.GLASS.apply(texture)),
                packedLight,
                OverlayTexture.NO_OVERLAY,
                1F, 1F, 1F, 1F,
                true,
                false
        );
        // A bone pass draws only one kind: the poly meshes (Gripen canopy) need their own, in triangles.
        instance.renderSingleBonePass(poseStack, instance.getIndex(name), buffer.getBuffer(UrRenderTypes.GLASS_POLY.apply(texture)),
                packedLight, OverlayTexture.NO_OVERLAY, 1F, 1F, 1F, 1F, false, false);
        bone.visible = false;
    }

    private void spin(VehicleModelInstance instance, String name, float radians) {
        BoneState bone = instance.getBone(name);
        if (bone != null && bone.rotation != null) {
            bone.rotation.set(bone.definition().bindRotation());
            bone.rotation.rotateZ(radians);
        }
    }

    protected void flap(VehicleModelInstance instance, String name, float degrees) {
        BoneState bone = instance.getBone(name);
        if (bone != null && bone.rotation != null) {
            bone.rotation.set(bone.definition().bindRotation());
            bone.rotation.rotateX(degrees * Mth.DEG_TO_RAD);
        }
    }
}
