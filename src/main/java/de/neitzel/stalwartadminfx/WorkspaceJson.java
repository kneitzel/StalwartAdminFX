package de.neitzel.stalwartadminfx;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;
import de.neitzel.fx.docking.DockAreaId;
import de.neitzel.fx.docking.DockGroupId;
import de.neitzel.fx.docking.DockTarget;
import de.neitzel.fx.docking.DockWindowId;
import de.neitzel.fx.docking.DockableId;
import de.neitzel.fx.docking.LayoutSnapshot;
import de.neitzel.fx.docking.TabPosition;
import javafx.geometry.Rectangle2D;

import java.lang.reflect.Type;
import java.util.Map;
import java.util.function.Function;

/** JSON representation of layout identities, tagged branches and display geometry. */
final class WorkspaceJson {

    /** Provides the shared factory for the workspace layout codec. */
    private WorkspaceJson() { }

    /**
     * Builds the codec used for versioned layout files.
     * @return configured JSON codec
     */
    static Gson create() {
        return new GsonBuilder().setPrettyPrinting().enableComplexMapKeySerialization()
                .registerTypeAdapter(DockableId.class, new Identifier<>(DockableId::value, DockableId::new))
                .registerTypeAdapter(DockAreaId.class, new Identifier<>(DockAreaId::value, DockAreaId::new))
                .registerTypeAdapter(DockGroupId.class, new Identifier<>(DockGroupId::value, DockGroupId::new))
                .registerTypeAdapter(DockWindowId.class, new Identifier<>(DockWindowId::value, DockWindowId::new))
                .registerTypeAdapter(Rectangle2D.class, new Bounds())
                .registerTypeAdapter(LayoutSnapshot.Branch.class, new Tagged<LayoutSnapshot.Branch>(Map.of(
                        "group", LayoutSnapshot.Group.class, "split", LayoutSnapshot.Split.class)))
                .registerTypeAdapter(DockTarget.class, new Tagged<DockTarget>(Map.of(
                        "area", DockTarget.Area.class, "group", DockTarget.Group.class)))
                .registerTypeAdapter(TabPosition.class, new Tagged<TabPosition>(Map.of(
                        "append", TabPosition.Append.class, "before", TabPosition.Before.class, "after", TabPosition.After.class)))
                .create();
    }

    /**
     * String representation for the stable ID of a docking object.
     * @param <T> identifier type
     * @param print extracts the stored ID
     * @param parse reconstructs the typed ID
     */
    private record Identifier<T>(Function<T, String> print, Function<String, T> parse)
            implements JsonSerializer<T>, JsonDeserializer<T> {
        /**
         * Writes the stable identifier as a JSON string.
         * @param value typed docking identifier
         * @param type declared type supplied by Gson
         * @param context Gson context for nested layout values
         * @return JSON string containing the portable ID
         */
        @Override public JsonElement serialize(T value, Type type, JsonSerializationContext context) {
            return new JsonPrimitive(print.apply(value));
        }
        /**
         * Reads a string identifier and checks that the stored value is a JSON string.
         * @param json stored identifier
         * @param type declared type supplied by Gson
         * @param context Gson context for nested layout values
         * @return typed docking identifier
         * @throws JsonParseException if the stored value is not a string
         */
        @Override public T deserialize(JsonElement json, Type type, JsonDeserializationContext context) {
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
                throw new JsonParseException("An identity must be a string");
            }
            return parse.apply(json.getAsString());
        }
    }

    /**
     * Allowlisted variant discriminator for a sealed layout value.
     * @param <T> layout interface
     * @param variants stable JSON tags and their concrete record types
     */
    private record Tagged<T>(Map<String, Class<? extends T>> variants)
            implements JsonSerializer<T>, JsonDeserializer<T> {
        /**
         * Writes the layout value with its registered variant discriminator.
         * @param value concrete dock layout value
         * @param type declared type supplied by Gson
         * @param context Gson context for nested layout values
         * @return object containing the kind and variant fields
         * @throws JsonParseException if the variant has no registered discriminator
         */
        @Override public JsonElement serialize(T value, Type type, JsonSerializationContext context) {
            var variant = variants.entrySet().stream().filter(entry -> entry.getValue() == value.getClass())
                    .findFirst().orElseThrow(() -> new JsonParseException("Unsupported stored layout value"));
            JsonObject object = context.serialize(value, variant.getValue()).getAsJsonObject();
            object.addProperty("kind", variant.getKey());
            return object;
        }
        /**
         * Resolves the stored variant discriminator against the supported layout types.
         * @param json tagged layout object
         * @param type declared type supplied by Gson
         * @param context Gson context for nested layout values
         * @return decoded layout variant
         * @throws JsonParseException if the kind is absent or unrecognized
         */
        @Override public T deserialize(JsonElement json, Type type, JsonDeserializationContext context) {
            JsonObject object = json.getAsJsonObject();
            JsonElement kind = object.get("kind");
            Class<? extends T> variant = kind == null ? null : variants.get(kind.getAsString());
            if (variant == null) throw new JsonParseException("Unknown stored layout kind: " + kind);
            return context.deserialize(json, variant);
        }
    }

    /**
     * Portable geometry representation independent of JavaFX implementation fields.
     */
    private static final class Bounds implements JsonSerializer<Rectangle2D>, JsonDeserializer<Rectangle2D> {
        /** Creates the adapter for persisted window geometry. */
        private Bounds() {}

        /**
         * Writes window geometry as named coordinates and dimensions.
         * @param value window bounds in screen coordinates
         * @param type declared type supplied by Gson
         * @param context Gson context for nested layout values
         * @return object containing x, y, width and height
         */
        @Override public JsonElement serialize(Rectangle2D value, Type type, JsonSerializationContext context) {
            JsonObject object = new JsonObject();
            object.addProperty("x", value.getMinX());
            object.addProperty("y", value.getMinY());
            object.addProperty("width", value.getWidth());
            object.addProperty("height", value.getHeight());
            return object;
        }
        /**
         * Reconstructs the window bounds from stored coordinates and dimensions.
         * @param json stored window geometry
         * @param type declared type supplied by Gson
         * @param context Gson context for nested layout values
         * @return bounds in screen coordinates
         */
        @Override public Rectangle2D deserialize(JsonElement json, Type type, JsonDeserializationContext context) {
            JsonObject object = json.getAsJsonObject();
            return new Rectangle2D(object.get("x").getAsDouble(), object.get("y").getAsDouble(),
                    object.get("width").getAsDouble(), object.get("height").getAsDouble());
        }
    }
}
