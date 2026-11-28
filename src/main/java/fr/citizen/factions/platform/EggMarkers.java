package fr.citizen.factions.platform;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Oeufs poses au sol : particules qui indiquent la faction de l'oeuf.
 * Corrompu (Chasseurs) : fumee rouge sombre ; Dragonnier : etincelles bleu clair.
 */
final class EggMarkers {
    private static final DustParticleOptions DARK_RED = new DustParticleOptions(new Vector3f(0.45F, 0.02F, 0.02F), 1.2F);
    private static final DustParticleOptions LIGHT_BLUE = new DustParticleOptions(new Vector3f(0.55F, 0.85F, 1.0F), 1.0F);

    private EggMarkers() { }

    static void tick(FactionRuntime rt) {
        Set<Entity> done = new HashSet<>();
        for (ServerPlayer p : rt.server().getPlayerList().getPlayers()) {
            List<Entity> eggs = p.level().getEntities((Entity) null, p.getBoundingBox().inflate(24),
                    e -> "iceandfire:dragon_egg".equals(DragonBridge.typeId(e)));
            for (Entity egg : eggs) {
                if (!done.add(egg)) continue;
                boolean corrupted = corrupted(egg);
                double x = egg.getX(), y = egg.getY() + 0.4, z = egg.getZ();
                if (corrupted) {
                    p.serverLevel().sendParticles(DARK_RED, x, y, z, 6, 0.25, 0.3, 0.25, 0.0);
                    p.serverLevel().sendParticles(ParticleTypes.SMOKE, x, y + 0.2, z, 2, 0.15, 0.1, 0.15, 0.01);
                } else {
                    p.serverLevel().sendParticles(LIGHT_BLUE, x, y, z, 5, 0.25, 0.3, 0.25, 0.0);
                    p.serverLevel().sendParticles(ParticleTypes.END_ROD, x, y + 0.3, z, 1, 0.15, 0.15, 0.15, 0.01);
                }
            }
        }
    }

    private static boolean corrupted(Entity egg) {
        String color;
        try {
            Object t = egg.getClass().getMethod("getEggType").invoke(egg);
            color = String.valueOf(t).toLowerCase(Locale.ROOT);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
        for (String id : Config.get(Config.CORRUPTED_EGGS))
            if (id.toLowerCase(Locale.ROOT).endsWith("dragonegg_" + color)) return true;
        return false;
    }
}
