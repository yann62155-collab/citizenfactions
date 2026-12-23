package fr.citizen.factions.platform;

import fr.citizen.factions.CitizenFactions;
import fr.citizen.factions.core.Grade;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Aura automatique selon le grade (Alpha : eclair bleu ciel + bleu fonce ; Primodiau : foudre bleu saphir chez les Dragonniers,
 * foudre rouge chez les Chasseurs), dessinee par Citizen Aura.
 * Liaison par reflexion sur fr.citizen.aura.api.CitizenAuraApi : aucun des deux mods n'est obligatoire pour l'autre.
 */
final class GradeAuras {
    private static final String SOURCE = "citizenfactions";
    private static boolean resolved, migrated;
    /** Anciennes valeurs par defaut remplacees automatiquement dans la config du serveur. */
    private static final Map<String, String> OLD_DEFAULTS = Map.of(
            "dragonnier/primodiau=8FD8FF:eclair", "dragonnier/primodiau=0F52BA:foudre",
            "chasseur/primodiau=E02020:eclair", "chasseur/primodiau=E02020:foudre");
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

    private static void migrate() {
        if (migrated) return;
        migrated = true;
        try {
            List<String> cur = new ArrayList<>(Config.get(Config.GRADE_AURAS).stream().map(String::valueOf).toList());
            boolean changed = false;
            for (int i = 0; i < cur.size(); i++) {
                String rep = OLD_DEFAULTS.get(cur.get(i).strip());
                if (rep != null) { cur.set(i, rep); changed = true; }
            }
            if (changed) {
                Config.GRADE_AURAS.set(cur);
                Config.GRADE_AURAS.save();
                CitizenFactions.LOGGER.info("Citizen Factions : auras des Primodiaux passees en foudre (bleu saphir / rouge).");
            }
        } catch (RuntimeException e) {
            CitizenFactions.LOGGER.debug("Mise a jour des auras de grade impossible : {}", e.toString());
        }
    }

    /** Reapplique l'aura de chaque joueur connecte selon son grade actuel. */
    static void refresh(FactionRuntime rt) {
        if (!ready()) return;
        migrate();
        for (ServerPlayer p : rt.server().getPlayerList().getPlayers()) {
            Grade g = rt.service().gradeOf(p.getUUID());
            String spec = g == null ? null : GradeValues.lookup(rt, p.getUUID(), Config.get(Config.GRADE_AURAS));
            try {
                if (spec == null) { clear.invoke(null, p.getUUID(), SOURCE); continue; }
                String[] colorStyle = spec.split(":", 2);
                String[] cols = colorStyle[0].split("\\+", 2);
                int rgb = Integer.parseInt(cols[0].replace("#", "").strip(), 16);
                String style = colorStyle.length > 1 ? colorStyle[1].strip() : "eclair";
                if (!apply(p, cols, rgb, style) && !"eclair".equals(style)) apply(p, cols, rgb, "eclair");
            } catch (ReflectiveOperationException | RuntimeException e) {
                CitizenFactions.LOGGER.debug("Aura de grade impossible pour {} : {}", p.getGameProfile().getName(), e.toString());
            }
        }
    }

    /** false si Citizen Aura ne connait pas ce style (version trop ancienne). */
    private static boolean apply(ServerPlayer p, String[] cols, int rgb, String style) throws ReflectiveOperationException {
        Object ok;
        if (cols.length > 1 && set2 != null) {
            int rgb2 = Integer.parseInt(cols[1].replace("#", "").strip(), 16);
            ok = set2.invoke(null, p.getUUID(), p.getGameProfile().getName(), SOURCE, rgb, rgb2, style);
        } else {
            ok = set.invoke(null, p.getUUID(), p.getGameProfile().getName(), SOURCE, rgb, style);
        }
        return !Boolean.FALSE.equals(ok);
    }

    static void remove(ServerPlayer p) {
        if (!ready()) return;
        try { clear.invoke(null, p.getUUID(), SOURCE); } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

}
