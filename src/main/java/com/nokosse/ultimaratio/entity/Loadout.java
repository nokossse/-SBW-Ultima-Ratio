package com.nokosse.ultimaratio.entity;

import com.atsuishio.superbwarfare.data.DataLoader;
import com.atsuishio.superbwarfare.data.gun.GunData;
import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.data.vehicle.VehicleData;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nokosse.ultimaratio.init.ModEntities;
import net.minecraft.world.phys.Vec3;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pylon loadouts. Stations are mirrored pairs or a single centre pylon; the stores they can carry are the weapon definitions in
 * data/ultimaratio/loadout/stores.json. A loadout is written into SBW's per-vehicle "Override" (synced and saved by SBW):
 * one weapon per store carried, its ShootPos being the stations it hangs from. Nothing else is stored.
 */
public final class Loadout {
    /** The one weapon whose magazine a loadout change leaves alone. */
    private static final String CANNON = "Cannon";

    /**
     * pos is where the left store hangs (+x), in vehicle data coordinates; dummy and pylon are {left, right} model bones; the
     * pylon runs from front to aft, in blocks from its bone's pivot (what the mouse picks); stores are the ids it accepts.
     */
    public record Station(String id, Vec3 pos, String[] dummy, String[] pylon, float front, float aft, List<String> stores) {
        /** 2 for a pair, 1 for a centre pylon. */
        public int sides() {
            return dummy.length;
        }

        public Vec3 pos(int side) {
            return side == 0 ? pos : new Vec3(-pos.x, pos.y, pos.z);
        }
    }

    /** Where one round hangs: its station, side, and offset from the station's anchor (racks). */
    public record Mount(int station, int side, Vec3 offset) {
    }

    // Gripen: slot 1 (wingtip) to slot 5 (centre), in the order of the bottom bar.
    private static final List<Station> JAS39E = List.of(
            station("tip", new Vec3(5.188, 1.876, -6.0), 1, -1.3F, 2.0F, "IRIS-T"),
            station("outer", new Vec3(3.913, 1.439, -4.688), 2, -2.5F, 0.75F, "IRIS-T", "Meteor", "AGM65", "Mk82"),
            station("inner", new Vec3(2.725, 1.439, -4.062), 3, -2.6F, 1.25F, "IRIS-T", "Meteor", "AGM65", "Mk82", "Mk84"),
            station("belly", new Vec3(0.731, 0.814, -2.625), 4, -0.7F, 2.6F, "IRIS-T", "Meteor", "Mk82", "Mk84"),
            new Station("centre", new Vec3(0, 0.814, -2.625), new String[]{"dummy_0_5_1"}, new String[]{"move_pylon_centre"},
                    -2.3F, 1.0F, List.of("IRIS-T", "Meteor", "JAM")));

    // Eurofighter: slot 1 (outer wing) to 3 (inner wing), 4 and 5 (front and rear belly).
    private static final List<Station> EUROFIGHTER = List.of(
            station("outer", new Vec3(4.117, 0.979, -4.352), 1, -1.25F, 1.19F, "IRIS-T"),
            station("middle", new Vec3(2.99, 0.96, -2.783), 2, -1.25F, 1.19F, "IRIS-T", "Meteor", "AGM65", "Mk82"),
            station("inner", new Vec3(1.742, 0.916, -1.158), 3, -1.25F, 1.19F, "IRIS-T", "Meteor", "HARM", "Mk82", "Mk84"),
            station("front", new Vec3(0.906, 0.808, -0.25), 4, -1.13F, 0.06F, "IRIS-T", "Meteor"),
            station("rear", new Vec3(0.9, 0.808, -4.125), 5, -0.59F, 0.59F, "IRIS-T", "Meteor"));

    /** One-click loadouts, stations 1 to 5 (null = empty), in the order of PRESETS. */
    public static final List<String> PRESETS = List.of("air", "ground", "versatile");
    private static final String[][] JAS39E_PRESETS = {
            {"IRIS-T", "IRIS-T", "Meteor", "Meteor", "JAM"},
            {null, "Mk82", "Mk82", "Mk84", "JAM"},
            {"IRIS-T", "Meteor", "AGM65", "Mk82", "JAM"}};
    private static final String[][] EUROFIGHTER_PRESETS = {
            {"IRIS-T", "IRIS-T", "IRIS-T", "Meteor", "Meteor"},
            {"IRIS-T", "Mk82", "HARM", null, null},
            {"IRIS-T", "Mk82", "HARM", "Meteor", "IRIS-T"}};

    public static String[] preset(List<Station> stations, int index) {
        return (stations == EUROFIGHTER ? EUROFIGHTER_PRESETS : JAS39E_PRESETS)[index].clone();
    }

    /** dummy_0_<slot>_1 / _2 (left, right) are the model's store anchors; move_pylon_<id>_l / _r its pylons. */
    private static Station station(String id, Vec3 pos, int slot, float front, float aft, String... stores) {
        return new Station(id, pos, new String[]{"dummy_0_" + slot + "_1", "dummy_0_" + slot + "_2"},
                new String[]{"move_pylon_" + id + "_l", "move_pylon_" + id + "_r"}, front, aft, List.of(stores));
    }

    /** Rounds one side of a station carries: 3 for a triple rack. */
    public static int rounds(String store) {
        JsonArray rack = stores().get(store).getAsJsonArray("Rack");
        return rack == null ? 1 : rack.size();
    }

    private static Vec3 offset(String store, int round, int side) {
        JsonArray rack = stores().get(store).getAsJsonArray("Rack");
        if (rack == null) {
            return Vec3.ZERO;
        }
        JsonArray v = rack.get(round).getAsJsonArray();
        double x = v.get(0).getAsDouble();
        return new Vec3(side == 0 ? x : -x, v.get(1).getAsDouble(), v.get(2).getAsDouble());
    }

    /** The station a fire position of this store belongs to, or null. */
    public static Mount mount(List<Station> stations, String store, Vec3 position) {
        for (int i = 0; i < stations.size(); i++) {
            for (int side = 0; side < stations.get(i).sides(); side++) {
                for (int round = 0; round < rounds(store); round++) {
                    Vec3 offset = offset(store, round, side);
                    if (stations.get(i).pos(side).add(offset).distanceToSqr(position) < 0.001) {
                        return new Mount(i, side, offset);
                    }
                }
            }
        }
        return null;
    }

    private static Map<String, JsonObject> stores;

    private Loadout() {
    }

    /** The jet's pylons, empty for a vehicle without loadouts. */
    public static List<Station> stations(VehicleEntity vehicle) {
        return vehicle.getType() == ModEntities.JAS39E.get() ? JAS39E
                : vehicle.getType() == ModEntities.EUROFIGHTER.get() ? EUROFIGHTER : List.of();
    }

    /** Store id -> {"Scale", "Weapon"}. */
    public static Map<String, JsonObject> stores() {
        if (stores == null) {
            try (var reader = new InputStreamReader(
                    Loadout.class.getResourceAsStream("/data/ultimaratio/loadout/stores.json"), StandardCharsets.UTF_8)) {
                Map<String, JsonObject> map = new LinkedHashMap<>();
                JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(e -> map.put(e.getKey(), e.getValue().getAsJsonObject()));
                stores = map;
            } catch (Exception e) {
                throw new IllegalStateException("loadout/stores.json", e);
            }
        }
        return stores;
    }

    /** The Typhoon's heaviest setup, stations 1 to 5: it reads 100 %. */
    private static final String[] EUROFIGHTER_FULL = {"IRIS-T", "Mk82", "Mk84", "Meteor", "Meteor"};

    /** "Load" percents that make 100 % on the jet with these stations. */
    private static double capacity(List<Station> stations) {
        return stations == EUROFIGHTER ? percents(stations, EUROFIGHTER_FULL) : 100;
    }

    private static double percents(List<Station> stations, String[] carried) {
        double percent = 0;
        for (int i = 0; i < carried.length; i++) {
            if (carried[i] != null) {
                percent += stores().get(carried[i]).get("Load").getAsDouble() * rounds(carried[i]) * stations.get(i).sides();
            }
        }
        return percent;
    }

    /** Share of the heaviest setup hanging right now (1 = full): every round left counts its "Load" percent. */
    public static double load(VehicleEntity vehicle) {
        List<Station> stations = stations(vehicle);
        double percent = 0;
        for (var entry : stores().entrySet()) {
            GunData gun = vehicle.getGunData(entry.getKey());
            // a built-in weapon no station accepts (the Typhoon's jammer) weighs nothing
            if (gun != null && entry.getValue().has("Load")
                    && stations.stream().anyMatch(s -> s.stores().contains(entry.getKey()))) {
                // the pod's ammo is its charge: it weighs the same flat or full
                int rounds = entry.getValue().has("Pod") ? 1 : RafaleEntity.ammo(gun, 0);
                percent += rounds * entry.getValue().get("Load").getAsDouble();
            }
        }
        return percent / capacity(stations);
    }

    /** Same for a loadout as chosen on the screen, every station full. */
    public static double load(List<Station> stations, String[] carried) {
        return percents(stations, carried) / capacity(stations);
    }

    /** On the ground and not moving. */
    public static boolean parked(VehicleEntity vehicle) {
        double dx = vehicle.getX() - vehicle.xo;
        double dz = vehicle.getZ() - vehicle.zo;
        return vehicle.onGround() && !vehicle.isWreck() && dx * dx + dz * dz < 0.001;
    }

    /** What hangs on each station (null = empty), read back from the weapons' fire positions. */
    public static String[] current(VehicleEntity vehicle) {
        List<Station> stations = stations(vehicle);
        String[] result = new String[stations.size()];
        for (String store : stores().keySet()) {
            GunData gun = vehicle.getGunData(store);
            if (gun == null) {
                continue;
            }
            for (Vec3 pos : gun.get(GunProp.SHOOT_POS).getPositions()) {
                Mount mount = mount(stations, store, pos);
                if (mount != null) {
                    result[mount.station()] = store;
                }
            }
        }
        return result;
    }

    /** Server: hang a store (null = empty) on a station, giving the loaded missiles back first. */
    public static void apply(VehicleEntity vehicle, int station, String store) {
        List<Station> stations = stations(vehicle);
        if (station < 0 || station >= stations.size() || (store != null && !stations.get(station).stores().contains(store))) {
            return;
        }
        String[] choice = current(vehicle);
        choice[station] = store;
        String override = override(vehicle, choice);

        // Every magazine goes back into the hold: none of them keeps its size for sure.
        for (String name : new ArrayList<>(vehicle.getGunDataMap().keySet())) {
            if (!CANNON.equals(name)) {
                vehicle.modifyGunData(name, gun -> gun.withdrawAmmo(vehicle.getAmmoSupplier()));
            }
        }
        vehicle.setWeaponIndex(0, 0);
        vehicle.setOverride(override);
    }

    /** The vehicle "Override" carrying this choice of stores (one per station, null = empty). */
    public static String override(VehicleEntity vehicle, String[] choice) {
        List<Station> stations = stations(vehicle);
        JsonObject defaults = DataLoader.GSON.toJsonTree(VehicleData.getDefault(vehicle)).getAsJsonObject();
        JsonObject weapons = new JsonObject();
        JsonArray names = new JsonArray();
        // the built-in weapons: the cannon, and the Typhoon's jammer
        for (var entry : defaults.getAsJsonObject("Weapons").entrySet()) {
            weapons.add(entry.getKey(), entry.getValue());
            names.add(entry.getKey());
        }
        for (var entry : stores().entrySet()) {
            JsonArray positions = new JsonArray();
            for (int i = 0; i < choice.length; i++) {
                if (entry.getKey().equals(choice[i])) {
                    for (int side = 0; side < stations.get(i).sides(); side++) {
                        for (int round = 0; round < rounds(entry.getKey()); round++) {
                            positions.add(vec(stations.get(i).pos(side).add(offset(entry.getKey(), round, side))));
                        }
                    }
                }
            }
            if (positions.isEmpty()) {
                continue;
            }
            JsonObject weapon = entry.getValue().getAsJsonObject("Weapon").deepCopy();
            // the jamming pod's "magazine" is its charge in percent
            if (!entry.getValue().has("Pod")) {
                weapon.addProperty("Magazine", positions.size());
            }
            weapon.getAsJsonObject("ShootPos").add("Positions", positions);
            weapons.add(entry.getKey(), weapon);
            names.add(entry.getKey());
        }

        JsonElement seats = defaults.get("Seats").deepCopy();
        JsonObject pilot = seats.isJsonArray() ? seats.getAsJsonArray().get(0).getAsJsonObject() : seats.getAsJsonObject();
        pilot.add("Weapons", names);

        JsonObject override = new JsonObject();
        override.add("Seats", seats);
        override.add("Weapons", weapons);
        return override.toString();
    }

    private static JsonArray vec(Vec3 v) {
        JsonArray array = new JsonArray();
        array.add(v.x);
        array.add(v.y);
        array.add(v.z);
        return array;
    }
}
