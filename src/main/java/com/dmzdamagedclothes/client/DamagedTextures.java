package com.dmzdamagedclothes.client;

import com.dmzdamagedclothes.DamagedConfig;
import com.dmzdamagedclothes.DmzDamagedClothes;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Roupa que rasga conforme a durabilidade, pixel a pixel.
 *
 * <p>As fases ficam em {@code dmz_damaged_clothes:textures/damaged/<item>/00.png, 01.png, ...} (00 = roupa inteira,
 * a ultima = mais destruida), cada uma num unico PNG 64x64 com as layers 1 e 2 do DMZ juntas. A layer certa e separada
 * com as mascaras das texturas originais do DMZ ({@code <item>_layer1.png} / {@code _layer2.png}).</p>
 *
 * <p>A armadura do DMZ e desenhada em "cutout": cada pixel aparece inteiro ou some. Entre a fase k e a k+1 cada pixel que
 * muda tem um limiar (ver {@link PixelOrder}: do centro para fora, de cima para baixo etc.); quando o desgaste passa do
 * limiar, o pixel troca de uma vez para o da fase k+1. As texturas dos passos intermediarios sao geradas na primeira vez
 * que aparecem.</p>
 */
public final class DamagedTextures {

    /** Passos entre duas fases (alem das proprias fases). */
    public static final int STEPS = 8;
    private static final String DMZ_NAMESPACE = "dragonminez";
    private static final int SIZE = 64;
    /** Se a peca ficou mais de tanto tempo sem ser desenhada (desequipada, outro mundo...), o estado antigo nao vale mais. */
    private static final long FORGET_AFTER_TICKS = 10L;

    private static final Map<String, Integer> COUNTS = new HashMap<>();
    private static final Map<ResourceLocation, int[]> PIXELS = new HashMap<>();
    private static final Map<String, boolean[]> MASKS = new HashMap<>();
    private static final Map<String, float[]> ORDERS = new HashMap<>();
    private static final Map<String, ResourceLocation> GENERATED = new HashMap<>();
    private static final Set<ResourceLocation> DYNAMIC = new HashSet<>();
    private static final Set<String> FAILED = new HashSet<>();

    /** Ultimo estado desenhado de cada peca de cada jogador; serve para saber quando soltar particulas. */
    private static final class State {
        Item item;
        int stage;
        int step;
        long tick;
    }

    private static final Map<Integer, State> LAST = new HashMap<>();

    private DamagedTextures() {
    }

    public static ResourceLocation apply(String modId, String itemId, EquipmentSlot slot, ItemStack stack, ResourceLocation original) {
        if (!DMZ_NAMESPACE.equals(modId) || stack == null || stack.isEmpty()) return original;
        if (!DMZ_NAMESPACE.equals(original.getNamespace())) return original;
        int max = stack.getMaxDamage();
        if (max <= 0) return original;
        int count = stageCount(itemId);
        if (count < 2) return original;
        if (!RenderSystem.isOnRenderThread()) return original;

        float wear = Math.max(0f, Math.min(1f, stack.getDamageValue() / (float) max));
        float position = wear * (count - 1);
        int stage = (int) Math.floor(position);
        int step = Math.round((position - stage) * STEPS);
        if (stage >= count - 1) {
            stage = count - 1;
            step = 0;
        } else if (step >= STEPS) {
            stage++;
            step = 0;
        }

        int layer = slot == EquipmentSlot.LEGS ? 2 : 1;
        Player wearer = findWearer(stack, slot);
        if (wearer != null) track(wearer, slot, stack.getItem(), itemId, layer, stage, step);

        String key = itemId + "|" + layer + "|" + stage + "|" + step;
        ResourceLocation cached = GENERATED.get(key);
        if (cached != null) return cached;
        if (FAILED.contains(key)) return original;

        ResourceLocation made = create(itemId, layer, stage, step, key);
        if (made == null) {
            FAILED.add(key);
            return original;
        }
        GENERATED.put(key, made);
        return made;
    }

    /** Chamado quando os resource packs recarregam. */
    public static void clear() {
        Minecraft mc = Minecraft.getInstance();
        for (ResourceLocation location : DYNAMIC) {
            mc.getTextureManager().release(location);
        }
        DYNAMIC.clear();
        GENERATED.clear();
        COUNTS.clear();
        PIXELS.clear();
        MASKS.clear();
        ORDERS.clear();
        FAILED.clear();
        LAST.clear();
    }

    /** Jogador (cliente) que esta vestindo exatamente esse stack nesse slot; {@code null} se nao achar (GUI, armor stand...). */
    private static Player findWearer(ItemStack stack, EquipmentSlot slot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        for (Player p : mc.level.players()) {
            if (p.getItemBySlot(slot) == stack) return p;
        }
        return null;
    }

    /**
     * Acompanha a fase de cada peca. So solta particulas quando a MESMA peca, que estava sendo desenhada continuamente,
     * piora de uma fase/passo para outro. Equipar uma peca (ou trocar por outra) so registra o estado, sem particulas.
     */
    private static void track(Player player, EquipmentSlot slot, Item item, String itemId, int layer, int stage, int step) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = mc.level.getGameTime();
        int id = player.getId() * 16 + slot.ordinal();
        State s = LAST.get(id);
        if (s == null || s.item != item || now - s.tick > FORGET_AFTER_TICKS) {
            if (s == null) {
                s = new State();
                LAST.put(id, s);
            }
            s.item = item;
            s.stage = stage;
            s.step = step;
            s.tick = now;
            return;
        }
        s.tick = now;
        if (s.stage == stage && s.step == step) return;

        int prevStage = s.stage;
        int prevStep = s.step;
        s.stage = stage;
        s.step = step;
        boolean worse = stage * STEPS + step > prevStage * STEPS + prevStep;
        if (!worse || !DamagedConfig.PARTICLES.get()) return;
        try {
            int[] before = compose(itemId, layer, prevStage, prevStep);
            int[] after = compose(itemId, layer, stage, step);
            PixelParticles.burst(player, slot, before, after);
        } catch (Exception e) {
            DmzDamagedClothes.LOGGER.debug("Sem particulas para {}: {}", itemId, e.toString());
        }
    }

    private static int stageCount(String itemId) {
        Integer cached = COUNTS.get(itemId);
        if (cached != null) return cached;
        int n = 0;
        while (n < 99 && Minecraft.getInstance().getResourceManager().getResource(stageLocation(itemId, n)).isPresent()) n++;
        COUNTS.put(itemId, n);
        return n;
    }

    private static ResourceLocation stageLocation(String itemId, int stage) {
        return new ResourceLocation(DmzDamagedClothes.MOD_ID, "textures/damaged/" + itemId + "/" + (stage < 10 ? "0" : "") + stage + ".png");
    }

    private static ResourceLocation create(String itemId, int layer, int stage, int step, String key) {
        NativeImage output = null;
        try {
            int[] composed = compose(itemId, layer, stage, step);
            output = new NativeImage(NativeImage.Format.RGBA, SIZE, SIZE, false);
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    output.setPixelRGBA(x, y, composed[y * SIZE + x]);
                }
            }
            // O nome e lido pelo DMZ-Better-Visual-Forms (item, layer, fase, passo): nao mudar o formato.
            ResourceLocation location = new ResourceLocation(DmzDamagedClothes.MOD_ID,
                    "dynamic/" + itemId + "_l" + layer + "_" + stage + "_" + step);
            Minecraft.getInstance().getTextureManager().register(location, new DynamicTexture(output));
            output = null;
            DYNAMIC.add(location);
            return location;
        } catch (Exception e) {
            DmzDamagedClothes.LOGGER.warn("Nao foi possivel gerar a textura {} da roupa danificada; usando a do DMZ.", key, e);
            return null;
        } finally {
            if (output != null) output.close();
        }
    }

    /** Pixels finais (ABGR, 64x64) de uma peca: mistura entre duas fases. */
    private static int[] compose(String itemId, int layer, int stage, int step) throws Exception {
        int[] a = pixels(stageLocation(itemId, stage));
        int[] b = step == 0 ? a : pixels(stageLocation(itemId, stage + 1));
        boolean[] mask = mask(itemId, layer);
        float[] order = step == 0 ? null : order(itemId, stage, a, b);
        float t = step / (float) STEPS;
        int[] out = new int[SIZE * SIZE];
        for (int i = 0; i < out.length; i++) {
            if (!mask[i]) continue;
            out[i] = order != null && order[i] < t ? b[i] : a[i];
        }
        return out;
    }

    private static float[] order(String itemId, int stage, int[] a, int[] b) {
        String key = itemId + "|" + stage;
        float[] cached = ORDERS.get(key);
        if (cached != null) return cached;
        float[] made = PixelOrder.thresholds(PixelOrder.settings(itemId, stage), a, b);
        ORDERS.put(key, made);
        return made;
    }

    /** Pixels ABGR (como o NativeImage guarda) de uma fase, em 64x64. */
    private static int[] pixels(ResourceLocation location) throws Exception {
        int[] cached = PIXELS.get(location);
        if (cached != null) return cached;
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(location);
             NativeImage image = NativeImage.read(in)) {
            int[] out = new int[SIZE * SIZE];
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    out[y * SIZE + x] = image.getPixelRGBA(x * image.getWidth() / SIZE, y * image.getHeight() / SIZE);
                }
            }
            PIXELS.put(location, out);
            return out;
        }
    }

    /** Pixels opacos da layer original (inteira) do DMZ: onde a roupa existe nessa layer. */
    private static boolean[] mask(String itemId, int layer) throws Exception {
        String key = itemId + "|" + layer;
        boolean[] cached = MASKS.get(key);
        if (cached != null) return cached;
        ResourceLocation location = new ResourceLocation(DMZ_NAMESPACE, "textures/armor/" + itemId + "_layer" + layer + ".png");
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(location);
             NativeImage image = NativeImage.read(in)) {
            boolean[] out = new boolean[SIZE * SIZE];
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    out[y * SIZE + x] = ((image.getPixelRGBA(x * image.getWidth() / SIZE, y * image.getHeight() / SIZE) >>> 24) & 0xFF) != 0;
                }
            }
            MASKS.put(key, out);
            return out;
        }
    }
}
