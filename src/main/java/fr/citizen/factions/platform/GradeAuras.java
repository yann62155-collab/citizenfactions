package fr.citizen.factions.platform;

import fr.citizen.factions.CitizenFactions;
import fr.citizen.factions.core.Grade;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Aura automatique selon le grade (Alpha : eclair blanc, Primodiau : eclair rouge par defaut), dessinee par Citizen Aura.
 * Liaison par reflexion sur fr.citizen.aura.api.CitizenAuraApi : aucun des deux mods n'est obligatoire pour l'autre.
 */
final class GradeAuras {
    private static final String SOURCE = "citizenfactions";
    private static boolean resolved;
    private static Method set, set2, clear;

    private GradeAuras() { }

    private static boolean ready() {
        if (resolved) return set != null;
        resolved = true;
        if (!ModList.get().isLoaded("citizenaura")) return false;
        try {
            Class<?> api = Class.forName("fr.citizen.aura.api.CitizenAuraApi");
            set = api.getMethod("setAutomatic", UUID.class, String.class, String.class, int.class, String.class);
            try { set2 = api.getMethod("setAutomatic", UUID.class, String.class, String.class, int.class, int.class, String.class); }
            catch (NoSuchMethodException old) { set2 = null; }
            clear = api.getMethod("clearAutomatic", UUID.class, String.class);
            CitizenFactions.LOGGER.info("Citizen Factions : auras de grade activées via Citizen Aura.");
        } catch (ReflectiveOperationException | RuntimeException e) {
            set = null;
            CitizenFactions.LOGGER.warn("Citizen Factions : Citizen Aura trop ancien (1.2.0 minimum requis pour les auras de grade).");
        }
        return set != null;
    }

    /** Reapplique l'aura de chaque joueur connecte selon son grade actuel. */
    static void refresh(FactionRuntime rt) {
        if (!ready()) return;
        for (ServerPlayer p : rt.server().getPlayerList().getPlayers()) {
            Grade g = rt.service().gradeOf(p.getUUID());
            String spec = g == null ? null : GradeValues.lookup(rt, p.getUUID(), Config.get(Config.GRADE_AURAS));
            try {
                if (spec == null) { clear.invoke(null, p.getUUID(), SOURCE); continue; }
                String[] colorStyle = spec.split(":", 2);
                String[] cols = colorStyle[0].split("\\+", 2);
                int rgb = Integer.parseInt(cols[0].replace("#", "").strip(), 16);
                String style = colorStyle.length > 1 ? colorStyle[1].strip() : "eclair";
                if (cols.length > 1 && set2 != null) {
                    int rgb2 = Integer.parseInt(cols[1].replace("#", "").strip(), 16);
                    set2.invoke(null, p.getUUID(), p.getGameProfile().getName(), SOURCE, rgb, rgb2, style);
                } else {
                    set.invoke(null, p.getUUID(), p.getGameProfile().getName(), SOURCE, rgb, style);
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                CitizenFactions.LOGGER.debug("Aura de grade impossible pour {} : {}", p.getGameProfile().getName(), e.toString());
            }
        }
    }

    static void remove(ServerPlayer p) {
        if (!ready()) return;
        try { clear.invoke(null, p.getUUID(), SOURCE); } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

}
