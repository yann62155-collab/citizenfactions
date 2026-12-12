package fr.citizen.factions.platform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Apres un deplacement force d'un dragon (appel, retour aupres du maitre, pose a terre), certains clients gardent
 * l'ancienne position et ne voient plus le dragon tant qu'ils ne se reconnectent pas.
 * On refait ici ce que fait une reconnexion : le serveur retire le dragon chez les joueurs qui le voient,
 * puis le renvoie a tous les joueurs a portee. Fait deux fois (juste apres, puis 2 secondes plus tard).
 */
final class ClientResync {
    private static final int[] DELAYS = {3, 40};
    /** dragon -> ticks ecoules depuis la demande */
    private static final Map<UUID, Integer> PENDING = new HashMap<>();

    private ClientResync() { }

    static void later(Entity d) {
        if (d != null) PENDING.put(d.getUUID(), 0);
    }

    /** A chaque tick serveur. */
    static void tick(FactionRuntime rt) {
        if (PENDING.isEmpty()) return;
        Iterator<Map.Entry<UUID, Integer>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> e = it.next();
            int t = e.getValue() + 1;
            e.setValue(t);
            for (int delay : DELAYS) {
                if (t == delay) resend(rt.bonds().find(e.getKey()));
            }
            if (t >= DELAYS[DELAYS.length - 1]) it.remove();
        }
    }

    private static void resend(Entity d) {
        if (d == null || !d.isAlive() || !(d.level() instanceof ServerLevel sl)) return;
        try {
            sl.getChunkSource().removeEntity(d); // « oublier » le dragon chez les clients qui le voient
            sl.getChunkSource().addEntity(d);    // puis le renvoyer a tous les joueurs a portee
        } catch (RuntimeException ex) {
            // ne jamais casser le tick serveur pour un probleme d'affichage
        }
    }

    static void clear() { PENDING.clear(); }
}
