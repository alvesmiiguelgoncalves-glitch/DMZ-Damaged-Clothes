package com.dmzdamagedclothes.client;

import com.dmzdamagedclothes.DamagedConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

/** Solta as particulas (1 a 3 pixels, caem como folha) dos pixels da roupa que acabaram de rasgar. */
final class PixelParticles {

    private static final RandomSource RANDOM = RandomSource.create();

    private PixelParticles() {
    }

    /**
     * @param before pixels (ABGR) antes da mudanca; {@code after} depois. So pixels que existiam e mudaram soltam particula,
     *               com a cor que tinham antes.
     * @param slot   a layer 1 e a mesma para peito e botas: cada peca so solta o pedaco que cobre
     */
    static void burst(Player player, EquipmentSlot slot, int[] before, int[] after) {
        if (!DamagedConfig.PARTICLES.get()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;

        List<Integer> changed = new ArrayList<>();
        List<float[]> where = new ArrayList<>();
        for (int i = 0; i < before.length; i++) {
            if (((before[i] >>> 24) & 0xFF) == 0 || before[i] == after[i]) continue;
            float[] p = PixelMapper.map(i % 64, i / 64);
            if (p == null) continue;
            if (slot == EquipmentSlot.CHEST && p[1] < 12.0F) continue;   // peito: tronco e bracos
            if (slot == EquipmentSlot.FEET && p[1] >= 6.0F) continue;    // botas: so a parte de baixo das pernas
            changed.add(i);
            where.add(p);
        }
        int limit = DamagedConfig.MAX_PARTICLES.get();
        while (changed.size() > limit) {
            int k = RANDOM.nextInt(changed.size());
            changed.remove(k);
            where.remove(k);
        }

        float pixel = player.getBbHeight() / 1.8F / 16.0F;
        // o pedaco nunca fica maior que o de um jogador normal (modelos grandes soltavam quadrados enormes)
        float size = Math.min(pixel, 1.15F / 16.0F);
        double yaw = Math.toRadians(player.yBodyRot);
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        // frente = (-sin, cos); direita do jogador = (-cos, -sin)
        for (int n = 0; n < changed.size(); n++) {
            float[] p = where.get(n);
            double lat = p[0] * pixel;
            double front = p[2] * pixel;
            double x = player.getX() + (-cos) * lat + (-sin) * front;
            double z = player.getZ() + (-sin) * lat + cos * front;
            double y = player.getY() + p[1] * pixel;
            int c = before[changed.get(n)];
            int rgb = ((c & 0xFF) << 16) | (c & 0xFF00) | ((c >>> 16) & 0xFF);   // ABGR -> 0xRRGGBB
            // um empurraozinho para fora do corpo (a particula balanca e cai devagar)
            double vx = (x - player.getX()) * 0.1 + (RANDOM.nextDouble() - 0.5) * 0.02;
            double vz = (z - player.getZ()) * 0.1 + (RANDOM.nextDouble() - 0.5) * 0.02;
            double vy = 0.01 + RANDOM.nextDouble() * 0.03;
            Minecraft.getInstance().particleEngine.add(new PixelParticle(level, x, y, z, vx, vy, vz, rgb, size, RANDOM));
        }
    }
}
