package com.dmzdamagedclothes.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Em que ORDEM os pixels trocam entre duas fases. Para cada pixel que muda (fase k diferente da k+1) calcula um limiar 0..1;
 * o pixel troca quando o desgaste passa dele. Os limiares dos pixels que mudam sao espalhados igualmente (ranking), entao o
 * progresso e linear: a metade do passo = metade dos pixels trocados.
 *
 * <p>Modos (por roupa e por transicao, em {@code textures/damaged/<item>/order.json}):</p>
 * <ul>
 *   <li>{@code center_out} (padrao): do centro da area que muda para fora, como um rasgo que abre;</li>
 *   <li>{@code edge_in}: das bordas da area que muda para o centro;</li>
 *   <li>{@code top_down}, {@code bottom_up}: de cima para baixo / de baixo para cima;</li>
 *   <li>{@code left_right}, {@code right_left}: do lado esquerdo para o direito do JOGADOR / ao contrario;</li>
 *   <li>{@code front_back}, {@code back_front}: da frente para as costas / ao contrario;</li>
 *   <li>{@code random}: espalhado, sem ordem.</li>
 * </ul>
 * {@code bias} (0..1, padrao 0.85): quanto a ordem manda; o resto e ruido para nao ficar uma linha reta.
 * {@code origin} (opcional, so center_out/edge_in): [lateral, altura, frente] em pixels do corpo, no lugar do centro automatico.
 *
 * <pre>
 * { "default": {"mode": "center_out", "bias": 0.85},
 *   "transitions": { "3": {"mode": "top_down"}, "7": {"mode": "left_right", "bias": 0.6} } }
 * </pre>
 * {@code "3"} = a transicao da fase 03 para a 04.
 */
final class PixelOrder {

    private static final int SIZE = 64;

    private PixelOrder() {
    }

    record Settings(String mode, float bias, float[] origin) {
    }

    static Settings settings(String itemId, int stage) {
        String mode = "center_out";
        float bias = 0.85F;
        float[] origin = null;
        JsonObject root = read(itemId);
        if (root != null) {
            JsonObject def = object(root, "default");
            if (def != null) {
                mode = str(def, "mode", mode);
                bias = num(def, "bias", bias);
                origin = origin(def, origin);
            }
            JsonObject tr = object(root, "transitions");
            JsonObject own = tr == null ? null : object(tr, Integer.toString(stage));
            if (own != null) {
                mode = str(own, "mode", mode);
                bias = num(own, "bias", bias);
                origin = origin(own, origin);
            }
        }
        return new Settings(mode.toLowerCase(Locale.ROOT), Math.max(0.0F, Math.min(1.0F, bias)), origin);
    }

    /** Limiar por pixel (64x64) para a transicao {@code a -> b}. Pixels que nao mudam ficam com 2 (nunca trocam). */
    static float[] thresholds(Settings s, int[] a, int[] b) {
        float[] out = new float[SIZE * SIZE];
        Arrays.fill(out, 2.0F);
        List<Integer> changed = new ArrayList<>();
        for (int i = 0; i < out.length; i++) {
            if (a[i] != b[i]) changed.add(i);
        }
        int n = changed.size();
        if (n == 0) return out;

        float[][] pos = new float[n][];
        float cx = 0, cy = 0, cz = 0;
        int mapped = 0;
        for (int k = 0; k < n; k++) {
            int i = changed.get(k);
            float[] p = PixelMapper.map(i % SIZE, i / SIZE);
            pos[k] = p;
            if (p != null) {
                cx += p[0];
                cy += p[1];
                cz += p[2];
                mapped++;
            }
        }
        float[] origin = s.origin();
        if (origin == null && mapped > 0) origin = new float[]{cx / mapped, cy / mapped, cz / mapped};

        // valor "bruto" de cada pixel segundo o modo (menor = troca primeiro)
        float[] raw = new float[n];
        boolean[] has = new boolean[n];
        for (int k = 0; k < n; k++) {
            float[] p = pos[k];
            if (p == null || s.mode().equals("random")) continue;
            float v;
            switch (s.mode()) {
                case "top_down" -> v = -p[1];
                case "bottom_up" -> v = p[1];
                case "left_right" -> v = -p[0];       // lateral + = direita do jogador
                case "right_left" -> v = p[0];
                case "front_back" -> v = -p[2];       // frente + = para onde olha
                case "back_front" -> v = p[2];
                case "edge_in" -> v = -dist(p, origin);
                default -> v = dist(p, origin);       // center_out
            }
            raw[k] = v;
            has[k] = true;
        }
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (int k = 0; k < n; k++) {
            if (!has[k]) continue;
            min = Math.min(min, raw[k]);
            max = Math.max(max, raw[k]);
        }
        float span = max - min;

        float[] value = new float[n];
        for (int k = 0; k < n; k++) {
            int i = changed.get(k);
            float noise = noise(i % SIZE, i / SIZE);
            float ordered = has[k] && span > 1.0e-4F ? (raw[k] - min) / span : noise;
            value[k] = s.bias() * ordered + (1.0F - s.bias()) * noise;
        }
        // ranking: espalha uniformemente em (0,1) para o progresso ser linear
        Integer[] rank = new Integer[n];
        for (int k = 0; k < n; k++) rank[k] = k;
        Arrays.sort(rank, (x, y) -> Float.compare(value[x], value[y]));
        for (int r = 0; r < n; r++) {
            out[changed.get(rank[r])] = (r + 0.5F) / n;
        }
        return out;
    }

    private static float dist(float[] p, float[] o) {
        if (o == null) return 0.0F;
        float dx = p[0] - o[0], dy = p[1] - o[1], dz = p[2] - o[2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Ruido fixo (0..1) por pixel. */
    static float noise(int x, int y) {
        int h = x * 0x1F123BB5 + y * 0x5F356495;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        h *= 0x297A2D39;
        h ^= h >>> 15;
        return (h >>> 8) / (float) (1 << 24);
    }

    private static JsonObject read(String itemId) {
        ResourceLocation location = new ResourceLocation("dmz_damaged_clothes", "textures/damaged/" + itemId + "/order.json");
        try {
            if (Minecraft.getInstance().getResourceManager().getResource(location).isEmpty()) return null;
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(location);
                 InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                JsonElement e = JsonParser.parseReader(reader);
                return e.isJsonObject() ? e.getAsJsonObject() : null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static JsonObject object(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : null;
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static float num(JsonObject o, String key, float fallback) {
        try {
            return o.has(key) ? o.get(key).getAsFloat() : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static float[] origin(JsonObject o, float[] fallback) {
        if (!o.has("origin") || !o.get("origin").isJsonArray() || o.getAsJsonArray("origin").size() < 3) return fallback;
        try {
            return new float[]{o.getAsJsonArray("origin").get(0).getAsFloat(), o.getAsJsonArray("origin").get(1).getAsFloat(),
                    o.getAsJsonArray("origin").get(2).getAsFloat()};
        } catch (Exception e) {
            return fallback;
        }
    }
}
