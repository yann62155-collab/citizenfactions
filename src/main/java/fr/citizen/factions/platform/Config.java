package fr.citizen.factions.platform;

import fr.citizen.factions.core.BondSettings;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;

/** Configuration serveur (fichier world/serverconfig/citizenfactions-server.toml), modifiable a chaud. */
public final class Config {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue ADMIN_LEVEL;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> ADMIN_PLAYERS;

    public static final ModConfigSpec.ConfigValue<List<? extends String>> DRAGON_TYPES;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> CORRUPTED;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> EGG_PREFIXES;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> CORRUPTED_EGGS;
    public static final ModConfigSpec.BooleanValue BLOCK_EGGS;
    public static final ModConfigSpec.BooleanValue BLOCK_INTERACTIONS;
    public static final ModConfigSpec.BooleanValue UNTAME_FACTIONLESS;
    public static final ModConfigSpec.BooleanValue ADMIN_BYPASS;
    public static final ModConfigSpec.BooleanValue IAF_DRAGONS;
    public static final ModConfigSpec.BooleanValue BOD_WILD_LOCK;

    public static final ModConfigSpec.DoubleValue GAIN_PER_MINUTE;
    public static final ModConfigSpec.DoubleValue LOSS_PER_HOUR;
    public static final ModConfigSpec.DoubleValue GRACE_HOURS;
    public static final ModConfigSpec.DoubleValue MAX_REFUSE;
    public static final ModConfigSpec.BooleanValue BEHAVIOUR;
    public static final ModConfigSpec.DoubleValue COMPANION_FACTOR;

    public static final ModConfigSpec.DoubleValue PRIMORDIAL_SIZE;
    public static final ModConfigSpec.DoubleValue PRIMORDIAL_HEALTH;
    public static final ModConfigSpec.DoubleValue PRIMORDIAL_DAMAGE;
    public static final ModConfigSpec.DoubleValue PRIMORDIAL_SPEED;
    public static final ModConfigSpec.DoubleValue PRIMORDIAL_ARMOR;
    public static final ModConfigSpec.IntValue PRIMORDIAL_BURN_SECONDS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> GRADE_AURAS;
    public static final ModConfigSpec.BooleanValue HP_ENABLED;
    public static final ModConfigSpec.BooleanValue DOWNED_ENABLED;
    public static final ModConfigSpec.BooleanValue DOWNED_WILD;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> REVIVE_ITEMS;
    public static final ModConfigSpec.DoubleValue REVIVE_HEALTH;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> PLAYER_HP;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> DRAGON_HP;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("Administration de Citizen Factions").push("admin");
        ADMIN_LEVEL = b.comment("Niveau de permission vanilla (op) donnant accès à l'administration des factions. 4 = opérateurs complets, 5 = personne par ce moyen.")
                .defineInRange("adminPermissionLevel", 4, 0, 5);
        ADMIN_PLAYERS = b.comment("Pseudos ou UUID supplémentaires autorisés à administrer les factions.")
                .defineListAllowEmpty("adminPlayers", List.of(), () -> "", o -> o instanceof String);
        b.pop();

        b.comment("Règles des dragons (Ice and Fire: Dragons, portage non officiel)").push("dragons");
        DRAGON_TYPES = b.comment("Types d'entités considérés comme des dragons (identifiants de registre).")
                .defineListAllowEmpty("dragonEntityTypes",
                        List.of("iceandfire:fire_dragon", "iceandfire:ice_dragon", "iceandfire:lightning_dragon"),
                        () -> "iceandfire:fire_dragon", o -> o instanceof String);
        CORRUPTED = b.comment("Dragons corrompus : « type#variante ». Variantes Ice and Fire :",
                        " feu 0=rouge 1=vert 2=bronze 3=gris ; glace 0=bleu 1=blanc 2=saphir 3=argent ; foudre 0=électrique 1=améthyste 2=cuivre 3=noir.",
                        " Par défaut : Gris (feu #3), Cuivre (foudre #2), Noir (foudre #3).")
                .defineListAllowEmpty("corruptedDragons",
                        List.of("iceandfire:fire_dragon#3", "iceandfire:lightning_dragon#2", "iceandfire:lightning_dragon#3"),
                        () -> "iceandfire:fire_dragon#3", o -> o instanceof String);
        EGG_PREFIXES = b.comment("Objets considérés comme des œufs de dragon (début de l'identifiant).")
                .defineListAllowEmpty("dragonEggItems", List.of("iceandfire:dragonegg_"), () -> "iceandfire:dragonegg_", o -> o instanceof String);
        CORRUPTED_EGGS = b.comment("Œufs donnant un dragon corrompu.")
                .defineListAllowEmpty("corruptedEggItems",
                        List.of("iceandfire:dragonegg_gray", "iceandfire:dragonegg_copper", "iceandfire:dragonegg_black"),
                        () -> "iceandfire:dragonegg_gray", o -> o instanceof String);
        BLOCK_EGGS = b.comment("Empêche de poser un œuf de dragon sans faction, ou un œuf que la faction n'a pas le droit d'élever.")
                .define("blockEggs", true);
        BLOCK_INTERACTIONS = b.comment("Un joueur sans faction ne peut plus interagir avec ses dragons apprivoisés (nourrir, ordres, inventaire).")
                .define("blockFactionlessInteractions", true);
        UNTAME_FACTIONLESS = b.comment("Rend sauvages les dragons dont le propriétaire est connecté mais sans faction (le lien est conservé). Désactivé par défaut.")
                .define("untameDragonsOfFactionlessOwners", false);
        ADMIN_BYPASS = b.comment("Les administrateurs des factions ignorent les règles des dragons (utile pour la modération).")
                .define("adminsBypassRules", true);
        IAF_DRAGONS = b.comment("Dragons d'Ice and Fire autorisés. false : ils n'existent plus (supprimés au chargement, œufs bloqués),",
                        " le mod Ice and Fire ne sert plus que pour ses armures. Les dragons primordiaux sont conservés.",
                        " Les dragons viennent alors de Book of Dragons.")
                .define("iceAndFireDragons", false);
        BOD_WILD_LOCK = b.comment("Book of Dragons : seuls les membres d'une faction dont la règle le permet peuvent apprivoiser un dragon sauvage",
                        " (Dragonniers). Les Chasseurs domptent avec la Selle du Chasseur, donnée par un admin.")
                .define("bookOfDragonsTamingRules", true);
        b.pop();

        b.comment("Lien entre un joueur et son dragon").push("bond");
        GAIN_PER_MINUTE = b.comment("Points de lien (sur 100) gagnés par minute passée à monter son dragon.")
                .defineInRange("gainPerMinute", 0.75, 0.0, 100.0);
        LOSS_PER_HOUR = b.comment("Points de lien perdus par heure d'abandon (temps réel, même serveur éteint).")
                .defineInRange("lossPerHour", 1.0, 0.0, 100.0);
        GRACE_HOURS = b.comment("Heures sans monter son dragon avant que le lien commence à baisser.")
                .defineInRange("abandonGraceHours", 12.0, 0.0, 8760.0);
        MAX_REFUSE = b.comment("Probabilité (0 à 1) qu'un dragon refuse d'être monté avec un lien de 0 % (diminue jusqu'à 0 à 60 % de lien).")
                .defineInRange("maxMountRefuseChance", 0.35, 0.0, 1.0);
        COMPANION_FACTOR = b.comment("Vitesse du lien quand le dragon vous suit ou est sur votre épaule, par rapport à la monte (0.25 = 4 fois plus lent).")
                .defineInRange("companionGainFactor", 0.25, 0.0, 1.0);
        BEHAVIOUR = b.comment("Active les effets du lien sur le dragon (refus, mouvements brusques, désarçonnage, vitesse, régénération).")
                .define("behaviourEffects", true);
        b.pop();

        b.comment("Dragons primordiaux (un par faction, réservés au grade ayant MONTER_PRIMORDIAL, Primodiau par défaut)").push("primordial");
        PRIMORDIAL_SIZE = b.comment("Taille par rapport à un dragon normal du même âge.").defineInRange("sizeMultiplier", 2.0, 1.0, 4.0);
        PRIMORDIAL_HEALTH = b.comment("Points de vie maximum (multiplicateur).").defineInRange("healthMultiplier", 2.0, 1.0, 10.0);
        PRIMORDIAL_DAMAGE = b.comment("Dégâts infligés : morsure, griffes et souffle (multiplicateur).").defineInRange("damageMultiplier", 2.0, 1.0, 10.0);
        PRIMORDIAL_SPEED = b.comment("Vitesse (multiplicateur). Baissez-la si le dragon devient difficile à piloter.").defineInRange("speedMultiplier", 2.0, 1.0, 4.0);
        PRIMORDIAL_ARMOR = b.comment("Armure (multiplicateur).").defineInRange("armorMultiplier", 2.0, 1.0, 10.0);
        PRIMORDIAL_BURN_SECONDS = b.comment("Secondes d'embrasement des cibles touchées par le souffle d'un primordial.").defineInRange("burnSeconds", 8, 0, 60);
        b.pop();

        b.comment("Auras de grade, affichées par le mod Citizen Aura (s'il est installé)").push("auras");
        GRADE_AURAS = b.comment("« grade=RRGGBB:style » pour toutes les factions, ou « faction/grade=RRGGBB:style » pour une seule (prioritaire).",
                        " Deux couleurs qui alternent : RRGGBB+RRGGBB (Citizen Aura 1.3.0 minimum).",
                        " Styles : eclair, foudre, foudre_calme, orbite, spirale, halo (foudre : Citizen Aura 1.4.0 minimum).",
                        " Une aura donnée à la main avec /aura donner reste prioritaire.")
                .defineListAllowEmpty("gradeAuras", List.of("alpha=5AB4FF+1E3A8A:eclair", "dragonnier/primodiau=0F52BA:foudre", "chasseur/primodiau=E02020:foudre"),
                        () -> "alpha=5AB4FF+1E3A8A:eclair", o -> o instanceof String);
        b.pop();

        b.comment("Dragons à terre : au lieu de mourir, un dragon apprivoisé reste au sol (carcasse) jusqu'à ce qu'on le sauve").push("aterre");
        DOWNED_ENABLED = b.comment("Active le système (dragons apprivoisés et primordiaux).").define("enabled", true);
        DOWNED_WILD = b.comment("S'applique aussi aux dragons sauvages (déconseillé : plus de butin de dragon).").define("includeWildDragons", false);
        REVIVE_ITEMS = b.comment("Objets permettant à un Dragonnier ou un Chasseur de dragon de sauver un dragon à terre (consommé).")
                .defineListAllowEmpty("reviveItems", List.of("minecraft:golden_apple", "minecraft:enchanted_golden_apple"),
                        () -> "minecraft:golden_apple", o -> o instanceof String);
        REVIVE_HEALTH = b.comment("Part de la vie rendue au dragon sauvé (0.25 = 25 %).").defineInRange("reviveHealth", 0.25, 0.01, 1.0);
        b.pop();

        b.comment("Points de vie en nombre (les cœurs sont remplacés par un compteur de PV)").push("sante");
        HP_ENABLED = b.comment("Active les PV par grade et le compteur de PV (sinon : cœurs vanilla).").define("enabled", true);
        PLAYER_HP = b.comment("PV des joueurs : « grade=PV » (toutes factions) ou « faction/grade=PV ».",
                        " « aucune » = joueurs sans faction ; « * » = grades non listés.")
                .defineListAllowEmpty("playerHp", List.of("primodiau=5000", "alpha=2500", "confirme=1100", "petit=900", "*=900", "aucune=20"),
                        () -> "petit=900", o -> o instanceof String);
        DRAGON_HP = b.comment("Résistance des dragons selon le grade de leur PROPRIÉTAIRE : « grade=multiplicateur » (ou « faction/grade=... »).",
                        " Se cumule avec healthMultiplier des primordiaux.")
                .defineListAllowEmpty("dragonHpByOwnerGrade", List.of("primodiau=7", "alpha=3"), () -> "alpha=3", o -> o instanceof String);
        b.pop();
        SPEC = b.build();
    }

    private Config() { }

    public static BondSettings bond() {
        try {
            return new BondSettings(GAIN_PER_MINUTE.get(), LOSS_PER_HOUR.get(), GRACE_HOURS.get(), MAX_REFUSE.get());
        } catch (IllegalStateException notLoaded) {
            return BondSettings.DEFAULT;
        }
    }

    /** Lecture tolerante (config pas encore chargee = valeur par defaut). */
    public static <T> T get(ModConfigSpec.ConfigValue<T> v) {
        try { return v.get(); } catch (IllegalStateException e) { return v.getDefault(); }
    }
}
