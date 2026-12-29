package cobblecrown.client;

import cobblecrown.CobbleCrown;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/** A monster, warden or keeper, read from assets/cobblecrown/creature. It moves by the names of its parts. */
public final class CreatureModel<T extends LivingEntity> extends HierarchicalModel<T> {
    private static final float DEGREE = (float) Math.PI / 180;
    private static final Map<String, JsonObject> FILES = new HashMap<>();

    /** One part that moves. */
    private record Moving(ModelPart part, String kind, int number, int side) {}

    private final ModelPart root;
    private final List<Moving> moving = new ArrayList<>();
    private final boolean floats, crawls;

    public CreatureModel(ModelPart root, String key) {
        this.root = root;
        floats = file(key).get("floats").getAsBoolean();
        Map<String, ModelPart> parts = new HashMap<>();
        parts.put("root", root.getChild("root"));
        for (JsonElement one : file(key).getAsJsonArray("parts")) {
            JsonObject o = one.getAsJsonObject();
            String name = o.get("name").getAsString();
            if (!o.has("parent")) continue;
            ModelPart part = parts.get(o.get("parent").getAsString()).getChild(name);
            parts.put(name, part);
            int cut = name.indexOf('_');
            String kind = cut < 0 ? name : name.substring(0, cut),
                    rest = cut < 0 ? "" : name.substring(cut + 1),
                    digits = rest.replaceAll("\\D", "");
            // Leaning boxes are called after the part they sit on, and stay as they are.
            if (rest.contains("x")
                    || !List.of(
                                    "head", "jaw", "leg", "arm", "wing", "tipwing", "tail", "seg", "sting", "cloth",
                                    "flame", "orbit", "spin")
                            .contains(kind)) continue;
            moving.add(new Moving(
                    part,
                    kind,
                    digits.isEmpty() ? 0 : Integer.parseInt(digits),
                    rest.startsWith("r") ? -1 : rest.startsWith("l") ? 1 : 0));
        }
        crawls = parts.containsKey("leg_4");
    }

    public static ModelLayerLocation layer(String key) {
        return new ModelLayerLocation(CobbleCrown.id("creature/" + key), "main");
    }

    static boolean exists(String key) {
        return CreatureModel.class.getResource("/assets/cobblecrown/creature/" + key + ".json") != null;
    }

    private static synchronized JsonObject file(String key) {
        return FILES.computeIfAbsent(key, k -> {
            try (var in = CreatureModel.class.getResourceAsStream("/assets/cobblecrown/creature/" + k + ".json");
                    var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /** The file counts up from the ground. The game counts down from 24, so heights and two of the turns are the other way round. */
    static LayerDefinition create(String key) {
        MeshDefinition mesh = new MeshDefinition();
        Map<String, PartDefinition> parts = new HashMap<>();
        Map<String, JsonArray> pivots = new HashMap<>();
        for (JsonElement one : file(key).getAsJsonArray("parts")) {
            JsonObject o = one.getAsJsonObject();
            String name = o.get("name").getAsString();
            JsonArray p = o.getAsJsonArray("pivot"), r = o.getAsJsonArray("rot");
            pivots.put(name, p);
            CubeListBuilder cubes = CubeListBuilder.create();
            for (JsonElement box : o.getAsJsonArray("boxes")) {
                JsonArray at = box.getAsJsonObject().getAsJsonArray("at"),
                        size = box.getAsJsonObject().getAsJsonArray("size"),
                        uv = box.getAsJsonObject().getAsJsonArray("uv");
                cubes.texOffs(uv.get(0).getAsInt(), uv.get(1).getAsInt())
                        .addBox(
                                f(at, 0) - f(p, 0),
                                f(p, 1) - f(at, 1) - f(size, 1),
                                f(at, 2) - f(p, 2),
                                f(size, 0),
                                f(size, 1),
                                f(size, 2),
                                new CubeDeformation(
                                        box.getAsJsonObject().has("grow")
                                                ? box.getAsJsonObject()
                                                        .get("grow")
                                                        .getAsFloat()
                                                : 0));
            }
            if (!o.has("parent")) {
                parts.put(name, mesh.getRoot().addOrReplaceChild(name, cubes, PartPose.offset(0, 24, 0)));
                continue;
            }
            JsonArray from = pivots.get(o.get("parent").getAsString());
            parts.put(
                    name,
                    parts.get(o.get("parent").getAsString())
                            .addOrReplaceChild(
                                    name,
                                    cubes,
                                    PartPose.offsetAndRotation(
                                            f(p, 0) - f(from, 0),
                                            f(from, 1) - f(p, 1),
                                            f(p, 2) - f(from, 2),
                                            -f(r, 0) * DEGREE,
                                            f(r, 1) * DEGREE,
                                            -f(r, 2) * DEGREE)));
        }
        JsonArray size = file(key).getAsJsonArray("texture");
        return LayerDefinition.create(mesh, size.get(0).getAsInt(), size.get(1).getAsInt());
    }

    private static float f(JsonArray a, int i) {
        return a.get(i).getAsFloat();
    }

    @Override
    public ModelPart root() {
        return root;
    }

    @Override
    public void setupAnim(T entity, float walk, float speed, float age, float yaw, float pitch) {
        root.getAllParts().forEach(ModelPart::resetPose);
        if (floats) root.y += Mth.sin(age * 0.09F) * 1.4F - 1.5F;
        float hit = Mth.sin(attackTime * (float) Math.PI);
        for (Moving m : moving) {
            ModelPart p = m.part;
            int n = m.number;
            switch (m.kind) {
                case "head" -> {
                    p.yRot += Mth.clamp(yaw, -60, 60) * DEGREE;
                    p.xRot += Mth.clamp(pitch, -40, 40) * DEGREE + Mth.sin(age * 0.06F) * 0.02F;
                }
                case "jaw" -> p.xRot += 0.08F + Mth.sin(age * 0.11F) * 0.06F + hit * 0.5F;
                case "leg" -> {
                    float step = walk * (crawls ? 1.4F : 0.75F) + ((n % 2 + n / 2) % 2) * (float) Math.PI;
                    if (crawls) {
                        p.yRot += Mth.cos(step) * 0.45F * speed;
                        p.zRot += Math.max(0, Mth.sin(step)) * 0.35F * speed * (n % 2 == 0 ? 1 : -1);
                    } else p.xRot += Mth.cos(step) * 1.1F * speed;
                }
                case "arm" -> {
                    p.xRot +=
                            Mth.cos(walk * 0.75F + (m.side < 0 ? (float) Math.PI : 0) + n) * 0.6F * speed - hit * 1.7F;
                    p.zRot += Mth.sin(age * 0.07F + n) * 0.04F * m.side * -1;
                }
                case "wing" -> flap(p, m, age, 0.55F);
                case "tipwing" -> flap(p, m, age - 2, 0.45F);
                case "tail" ->
                    p.yRot += Mth.sin(age * 0.1F - n * 0.8F) * 0.16F + Mth.cos(walk * 0.7F - n) * 0.15F * speed;
                case "seg" -> {
                    if (n > 0) p.yRot += Mth.sin(age * 0.08F + walk * 0.6F - n * 0.9F) * (0.1F + 0.22F * speed);
                    else p.zRot += Mth.sin(age * 0.06F) * 0.04F;
                }
                case "sting" -> p.xRot += Mth.sin(age * 0.08F + n) * 0.05F + hit * 0.3F;
                case "cloth" -> p.xRot += Mth.sin(age * 0.12F + n * 1.3F) * 0.16F + speed * 0.4F;
                case "flame" -> {
                    p.yScale = 1 + Mth.sin(age * 0.45F + n * 1.9F) * 0.22F;
                    p.zRot += Mth.sin(age * 0.3F + n * 2.3F) * 0.1F;
                }
                case "orbit" -> p.yRot += age * (n % 2 == 0 ? 0.035F : -0.025F);
                case "spin" -> p.yRot += age * (n % 2 == 0 ? 0.05F : -0.07F);
                default -> {}
            }
        }
    }

    private void flap(ModelPart p, Moving m, float age, float far) {
        // Those that hang in the air beat faster than those that only carry their wings.
        p.zRot += (floats ? Mth.sin(age * 0.5F) * far : Mth.sin(age * 0.09F) * 0.12F) * m.side * -1;
    }
}
