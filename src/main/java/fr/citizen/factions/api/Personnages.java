package fr.citizen.factions.api;

import fr.citizen.factions.CitizenFactions;
import fr.citizen.factions.platform.FactionRuntime;

import java.util.UUID;

/**
 * Plusieurs personnages par compte (mod Citizen Personnage) : chaque personnage a sa propre faction,
 * son grade et ses liens avec les dragons. Le personnage joue utilise l'UUID du compte, les autres
 * sont ranges sous leur propre identifiant. A appeler sur le thread serveur.
 */
public final class Personnages {
    private Personnages() { }

    /** Range les donnees du compte sous « ancien » et reprend celles de « nouveau ». */
    public static boolean changer(UUID compte, UUID ancien, UUID nouveau) {
        FactionRuntime rt = FactionRuntime.current();
        if (rt == null) return false;
        rt.service().swapPlayers(compte, ancien);
        rt.service().swapPlayers(compte, nouveau);
        rt.saveNow();
        CitizenFactions.LOGGER.info("Changement de personnage pour {} : {} -> {}", compte, ancien, nouveau);
        return true;
    }
}
