package com.tankarena;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/** Small strict wire schema. User strings are serialized as data, never HTML. */
final class WebJson {
    static final Gson GSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private WebJson() { }
    static String encode(Object value) { return GSON.toJson(value); }
    static JsonObject parse(String text) {
        if (text == null || text.length() > 2048) throw new IllegalArgumentException();
        // Bound nesting before the JSON parser allocates a tree. Strings may contain brackets.
        int depth = 0; boolean string = false, escape = false;
        for (char c : text.toCharArray()) {
            if (string) {
                if (escape) escape = false;
                else if (c == '\\') escape = true;
                else if (c == '"') string = false;
            } else if (c == '"') string = true;
            else if ((c == '{' || c == '[') && ++depth > 8) throw new IllegalArgumentException();
            else if (c == '}' || c == ']') depth--;
        }
        final JsonElement element;
        try { element = GSON.fromJson(text, JsonElement.class); }
        catch (JsonParseException malformed) { throw new IllegalArgumentException("Invalid JSON"); }
        if (element == null || !element.isJsonObject()) throw new IllegalArgumentException();
        return element.getAsJsonObject();
    }
    static void fields(JsonObject object, String... fields) {
        Set<String> allowed = Arrays.stream(fields).collect(Collectors.toSet());
        if (!allowed.containsAll(object.keySet())) throw new IllegalArgumentException();
    }
    static String string(JsonObject o, String key, int max) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new IllegalArgumentException();
        String value = e.getAsString();
        if (value.length() > max) throw new IllegalArgumentException();
        return value;
    }
    static boolean bool(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException();
        return e.getAsBoolean();
    }
    static double number(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException();
        double value = e.getAsDouble();
        if (!Double.isFinite(value) || Math.abs(value) > 9_007_199_254_740_991d) throw new IllegalArgumentException();
        return value;
    }
    static long integer(JsonObject o, String key) {
        double n = number(o, key);
        if (n != Math.rint(n)) throw new IllegalArgumentException();
        return (long)n;
    }
}
