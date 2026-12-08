package fr.citizen.factions.platform;

import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Qui est un dragon primordial, consultable tres vite (appele a chaque calcul de taille du dragon).
 * Cote serveur : rempli depuis les donnees persistantes du dragon. Cote client : rempli par PrimordialPayload.
 * Aucune classe client ici.
 */
public final class PrimordialState {
    /** UUID du dragon -> identifiant de la faction (cote serveur). */
    static final Map<UUID, String> SERVER = new ConcurrentHashMap<>();
    /** UUID du dragon -> identifiant de la faction (cote client). */
    public static final Map<UUID, String> CLIENT = new ConcurrentHashMap<>();

    private PrimordialState() { }

    public static String kind(Entity e) {
        if (e == null) return null;
        UUID id = e.getUUID();
        if (e.level().isClientSide()) return CLIENT.get(id);

        // Le NBT de l'entite est la source de verite. La map serveur n'est qu'un cache :
        // EntityLeaveLevelEvent peut la vider pendant un transfert ou un rechargement.
        String cached = SERVER.get(id);
        if (cached != null) return cached;
        String persisted = e.getPersistentData()
                .getCompound(BondSystem.NBT_ROOT).getString(Primordial.NBT_KEY);
        if (!persisted.isEmpty()) {
            SERVER.put(id, persisted);
            return persisted;
        }
        return null;
    }

    /** Multiplicateur de taille a appliquer a ce dragon (1 = normal). */
    public static float sizeFactor(Entity e) {
        if (kind(e) == null) return 1F;
        try { return Config.PRIMORDIAL_SIZE.get().floatValue(); }
        catch (IllegalStateException notLoaded) { return 2F; }
    }
}
