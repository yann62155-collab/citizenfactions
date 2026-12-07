package fr.citizen.factions.ui;

import fr.citizen.factions.core.BondSettings;

import java.util.UUID;

/** Ce dont l'interface a besoin du serveur Minecraft (fourni par la plateforme, simule dans les tests). */
public interface UiEnv {
    record PlayerRef(UUID uuid, String name) { }

    boolean online(UUID player);

    /** Retrouve un joueur (connecte ou deja venu sur le serveur) par son pseudo ; null si inconnu. */
    PlayerRef resolve(String name);

    BondSettings bond();

    /** Message prive a un joueur s'il est connecte. */
    void notify(UUID player, String message);

    /** Etat en direct d'un dragon charge (faim 0..100, vie, distance au joueur ; distance < 0 = autre dimension). */
    record DragonLive(int hunger, float health, float maxHealth, double distance) { }

    /** null si le dragon n'est pas charge (trop loin) ou si l'information est indisponible. */
    default DragonLive dragonLive(UUID player, UUID dragon) { return null; }

    /** Nourrit le dragon avec la nourriture de l'inventaire du joueur. @return message pour le joueur. */
    default String feedDragon(UUID player, UUID dragon, boolean full) { return "Indisponible."; }

    /** Previent les membres connectes d'une faction ayant le droit indique (ex. : nouvelle demande). */
    void notifyFaction(String factionId, fr.citizen.factions.core.FactionPermission perm, String message);
}
