# Citizen Factions

Mod de factions RP du serveur **Citizen** : Dragonniers et Chasseurs de dragon, grades, emblèmes,
règles de monte des dragons **Ice and Fire** et lien progressif joueur / dragon.

| | |
|---|---|
| Minecraft | Java 1.21.1 |
| Modloader | NeoForge **21.1.215** (exactement) |
| Java | 21 |
| Mod ID | `citizenfactions` |
| Compatibilité | Book of Dragons — modId `bookofdragons` (dragons) ; Ice and Fire — modId `iceandfire` (armures, dragons primordiaux) |

## Installation

1. Placez `citizenfactions-1.3.0.jar` dans `mods/` **du serveur et des joueurs** (l'interface et la barre de lien sont côté client).
   Avec Citizen Updater, déposez simplement le jar dans le pack.
2. Ice and Fire doit être installé (sinon le mod démarre mais ne reconnaît aucun dragon ; un avertissement apparaît dans les logs).
3. Au premier démarrage, les factions **Dragonnier** et **Chasseur de dragon** sont créées avec leurs grades et emblèmes.

Données : `world/citizenfactions/factions.json` (+ `factions.json.bak`, copie de secours automatique).
Configuration : `world/serverconfig/citizenfactions-server.toml` (serveur) et `config/citizenfactions-client.toml` (position de la barre).


## Book of Dragons (depuis 1.9.0)

Les dragons du royaume viennent de **Book of Dragons**. Les dragons d'Ice and Fire n'existent plus
(`iceAndFireDragons = false`) : ils sont retirés au chargement, leurs œufs ne peuvent plus éclore et ils disparaissent
de « Mes dragons ». Le mod Ice and Fire reste installé pour ses armures. Les dragons primordiaux sont conservés.

- Un dragon Book of Dragons est reconnu par sa classe (`DragonBase`), jamais par son nom.
- Sans faction : impossible d'apprivoiser, de monter ou de garder un dragon.
- **Dragonniers** : apprivoisent les dragons sauvages normalement (rituel de Book of Dragons).
- **Chasseurs de dragon** : ne peuvent pas apprivoiser normalement. Ils domptent un dragon sauvage d'un clic droit avec la
  **Selle du Chasseur** (donnée par un admin : `/give <joueur> citizenfactions:selle_chasseur`, consommée à l'usage).
  Le dragon est dompté sur-le-champ, sellé, et devient un dragon de Chasseur : seuls les Chasseurs peuvent le monter.
- Les dragons Ice and Fire sont bloqués à l'apparition, retirés au chargement de leur zone et balayés toutes les 10 s.
  `/factions admin retirericeandfire` retire immédiatement tous ceux des zones chargées.
- `/factions admin lien <joueur> <0-100> [numéro|tous]` fixe le lien d'un joueur avec ses dragons (numéros : voir `supprimerdragon <joueur>`).
- Filet de sécurité : un dragon apprivoisé par un joueur qui n'en a pas le droit redevient sauvage.
- Lien, `/dragon`, rappel et dragon à terre fonctionnent comme avant.

## Règles

- **Sans faction, pas de dragon** : impossible de monter un dragon, d'interagir avec ses dragons apprivoisés
  (nourrir, ordres, inventaire) ou de poser un œuf de dragon.
- **Dragonniers** : tous les dragons sauf les corrompus. **Chasseurs de dragon** : uniquement les corrompus.
- Dragons corrompus : **Noir** (foudre, variante 3), **Gris** (feu, variante 3), **Cuivre** (foudre, variante 2).
  La vérification utilise le **type d'entité** Ice and Fire et sa **variante interne** (jamais le nom affiché).
  Liste modifiable dans la config (`corruptedDragons`).
- Toute tentative refusée affiche un message explicatif.
- Option `untameDragonsOfFactionlessOwners` (désactivée par défaut) : rend sauvages les dragons d'un joueur connecté sans faction.
- Les administrateurs ignorent ces règles (`adminsBypassRules = true`, modifiable).

## Lien avec les dragons

- Barre « Lien » au-dessus de la barre d'inventaire pendant la monte.
- +0,75 point par minute de monte (≈ 2 h 15 pour 100 %), plafonné à 100 %.
- Abandon : après 12 h sans monter le dragon, −1 point par heure (temps réel, même serveur éteint).
- Stocké **dans les données du dragon** (survit à la mort du joueur, aux déconnexions et aux redémarrages), un lien par joueur.
- Lien faible : refus de monte (jusqu'à 35 % à 0), mouvements brusques (< 50 %), désarçonnage possible (< 10 %), dragon plus lent (−25 % à 0).
- Lien élevé : plus aucun refus, vitesse jusqu'à +10 %, régénération du dragon pendant la monte (≥ 80 %).
- Tous les réglages sont dans la section `[bond]` de la config.

## Dragons primordiaux

Un par faction, réservés au grade ayant la permission `MONTER_PRIMORDIAL` **de leur faction** (Primodiau par défaut ;
les sauvegardes existantes reçoivent ce droit automatiquement pour le grade le plus haut).

| | Dragonnier | Chasseur de dragon |
|---|---|---|
| Base Ice and Fire | dragon de glace **Blanc** | dragon de foudre **Noir** |
| Souffle | accompagné de **flammes bleues**, embrase les cibles | accompagné de **flammes rouges**, embrase les cibles |
| Taille, vie, dégâts, vitesse, armure | ×2 | ×2 |
| Lien | toujours 100 % | toujours 100 % |

Tous les multiplicateurs sont réglables dans la section `[primordial]` de la config.
La taille passe par un mixin sur `EntityDragonBase.getRenderSize/getScale` (Ice and Fire calcule lui-même la taille de ses dragons) ;
s'il ne trouve pas ces méthodes dans le portage, il ne fait rien (le dragon garde sa taille normale, le reste fonctionne).

```
/factions admin primordial creer dragonnier|chasseur [propriétaire]   invoque le primordial adulte devant vous
/factions admin primordial marquer dragonnier|chasseur                transforme le dragon regardé (bonne espèce requise)
/factions admin primordial retirer                                    le dragon regardé redevient ordinaire
/factions admin primordial liste
```

Le Primodiau de la faction dirige son primordial :

```
/primordial appeler    le dragon arrive en volant (depuis n'importe où dans la dimension) et se pose près de vous
/primordial promener   il décolle, s'éloigne puis vole librement
```

## Auras de grade (avec Citizen Aura 1.2.0+, foudre : 1.4.0+)

Alpha : **éclair bleu ciel + bleu foncé** ; Primodiau Dragonnier : **foudre bleu saphir** ; Primodiau Chasseur : **foudre rouge**. Mis à jour toutes les 2 secondes
(changement de grade, exclusion…). Réglable dans `[auras] gradeAuras`. Une aura donnée à la main avec `/aura donner` reste prioritaire.

## Points de vie (compteur au lieu des cœurs)

| Grade | PV |
|---|---|
| Primodiau | 5000 |
| Alpha | 2500 |
| Confirmé | 1100 |
| Petit (et grades non listés) | 900 |
| Sans faction | 20 |

Les cœurs sont remplacés par un compteur « ❤ PV / max ». La vie réelle reste celle de Minecraft (l'attribut vanilla
est plafonné à 1024) : les dégâts reçus sont divisés par (PV du grade ÷ vie max), régénération et potions restent proportionnelles.
Dragons : résistance ×7 si le propriétaire est Primodiau, ×3 s'il est Alpha (×2 de plus pour un primordial). Section `[sante]`.

## Dragons à terre

Un dragon apprivoisé (ou primordial) ne meurt plus : il reste au sol dans la pose de carcasse d'Ice and Fire, immobile et
invulnérable, jusqu'à ce qu'un **Dragonnier ou un Chasseur de dragon** le sauve (clic droit avec une **pomme dorée**,
consommée ; il revient avec 25 % de vie). Propriétaire, couleur, statut primordial et **lien** sont conservés. Section `[aterre]`.

## Œufs par faction

- Infobulle : « ☠ Corrompu — Réservé aux Chasseurs de dragon » (gris, cuivre, noir) ou « ✦ Dragonnier — Réservé aux Dragonniers ».
- Œufs posés : fumée rouge sombre (corrompus) ou étincelles bleu clair (Dragonniers).
- Liste des œufs corrompus : `corruptedEggItems` dans la config.

## Soins des dragons

- **`/dragon`** : menu « Mes dragons » avec la faim (0 à 100), la vie, la distance et le lien de chaque dragon,
  et les boutons **Nourrir** (1 morceau) et **Rassasier** (jusqu'à 100). Prend la meilleure viande de l'inventaire
  (poisson accepté pour les dragons de glace), mêmes valeurs qu'Ice and Fire. Dragon à moins de 96 blocs.
- **Appeler** (dans `/dragon`, quand le dragon est à plus de 24 blocs ou dans une zone non chargée) : le dragon revient
  même de très loin. Il arrive en volant ; les jeunes dragons et ceux d'une autre dimension sont ramenés directement.
- Ordres depuis `/dragon` : **Poser à terre** (le dragon descend de l'épaule et vous suit), **Sur l'épaule** (stade 1 seulement,
  12 blocs maximum), **Me suivre**, **Rester ici**. Un dragon qui vous suit ou qui est sur votre épaule (16 blocs) fait aussi
  grandir le lien, 4 fois plus lentement qu'en le montant (`companionGainFactor`).
- **Jeunes dragons (stades 1 et 2)** : ils ne se perdent jamais. À plus de 40 blocs de leur maître, ou dans une autre
  dimension, ils le rejoignent automatiquement (même depuis une zone non chargée), sauf s'ils ont l'ordre de rester assis.

## Interface

Touche **U** (modifiable : Options > Commandes > Citizen Factions) ou `/factions`.
Faction et emblème, grade, membres en ligne / hors ligne avec pagination et filtres, fiche de chaque membre
(grade, droits, dragons liés et niveau de lien), demandes d'adhésion, administration complète (factions, grades
et permissions, emblèmes avec aperçu), bouton « Actualiser » partout.

### Permissions de grade

`VOIR_MEMBRES`, `VOIR_DRAGONS`, `GERER_DEMANDES`, `PROMOUVOIR` (grades inférieurs au sien), `EXCLURE` (membres inférieurs).
Par défaut : Primodiau = tout ; Alpha = voir, demandes, promouvoir ; Confirmé = voir membres et dragons ; Petit = voir membres.

## Commandes

Joueurs : `/factions` (alias `/faction`), `/factions liste`, `/factions membres`, `/factions dragons`.

Administrateurs (op niveau 4 par défaut, ou `adminPlayers` dans la config) :

```
/factions admin                                   ouvre l'administration
/factions admin creer <id> <nom>
/factions admin supprimer <faction>
/factions admin modifier <faction> nom|description <texte>
/factions admin modifier <faction> regle NON_CORROMPUS|CORROMPUS|TOUS|AUCUN
/factions admin modifier <faction> embleme <embleme|aucun>
/factions admin ajouter <faction> <joueur> [grade]
/factions admin retirer <joueur>
/factions admin transferer <joueur> <faction>
/factions admin grade <joueur> <grade>
/factions admin liste | membres <faction> | joueur <joueur>
/factions admin supprimerdragon <joueur> [numéro|tous]   liste les dragons du joueur, puis supprime celui choisi (ou tous)
/factions admin dragon [uuid]                     dragon regardé / monté, ou par UUID : espèce, couleur, lien
/factions admin grades <faction> [creer <nom> | renommer <grade> <nom> | supprimer <grade> | monter <grade> | descendre <grade> | permission <grade> <PERM> <true|false>]
/factions admin emblemes [creer <id> <nom> | couleurs <id> <#RRGGBB> <#RRGGBB> | forme <id> ECU|ROND|LOSANGE|BANNIERE | motif <id> UNI|BANDE|CROIX|CHEVRON|MOITIE | symbole <id> <car> | supprimer <id>]
/factions admin sauvegarder
```

Les joueurs hors ligne sont gérés (ils doivent s'être connectés au moins une fois).

## Compilation

`./gradlew build` → `build/libs/citizenfactions-1.3.0.jar`. GitHub Actions compile et publie une Release à chaque push.

## Compatibilité

- Aucune dépendance de compilation vers Ice and Fire : détection par type d'entité + variante (réflexion sur `getVariant()`,
  repli sur la donnée sauvegardée `Variant`). Parties multiples des dragons gérées (`getParent()`).
- Aucune classe client chargée sur serveur dédié ; tout paquet client est revérifié côté serveur (droits, grade, faction).
- Indépendant de CitizenEconomy (aucune interaction financière), de CitizenGuilds et de CitizenHibou.
