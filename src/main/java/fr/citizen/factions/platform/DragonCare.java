package fr.citizen.factions.platform;

import fr.citizen.factions.core.DragonRecord;
import fr.citizen.factions.ui.UiEnv;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * Soins des dragons :
 * - les jeunes dragons (stade 1 et 2) ne se perdent jamais : s'ils sont loin de leur maitre (ou dans une autre dimension)
 *   et qu'on ne leur a pas ordonne de rester assis, ils le rejoignent (meme depuis une zone non chargee) ;
 * - nourrir son dragon a distance depuis le menu /dragon (viande, et poisson pour les dragons de glace),
 *   avec les memes valeurs qu'Ice and Fire (nutrition x 10 en faim, un dixieme en vie).
 */
public final class DragonCare {
    private static final double FOLLOW_DISTANCE = 40;
    private static final int MAX_FOLLOW_STAGE = 2;
    private static final double FEED_RANGE = 96;

    /** Dragons non charges qu'on fait charger pour les ramener (dragon -> tentative). */
    private static final Map<UUID, int[]> LOADING = new HashMap<>();
    private static final Map<UUID, ServerLevel> LOADING_LEVEL = new HashMap<>();

    /** Rappels explicites en attente de chargement du chunk du dragon. */
    private static final class PendingRecall {
        final UUID player;
        final ServerLevel level;
        final int chunkX, chunkZ;
        int ticks;
        PendingRecall(UUID player, ServerLevel level, int chunkX, int chunkZ) {
            this.player = player; this.level = level; this.chunkX = chunkX; this.chunkZ = chunkZ;
        }
        void release() { level.setChunkForced(chunkX, chunkZ, false); }
    }
    private static final Map<UUID, PendingRecall> PENDING_RECALLS = new HashMap<>();

    private DragonCare() { }

    // ================================================================== jeunes dragons : suivre le maitre

    /** Toutes les 5 secondes. */
    static void tickFollow(FactionRuntime rt) {
        // liberer les zones chargees au tour precedent
        for (Map.Entry<UUID, int[]> e : LOADING.entrySet()) {
            ServerLevel l = LOADING_LEVEL.get(e.getKey());
            if (l != null) l.setChunkForced(e.getValue()[0], e.getValue()[1], false);
        }
        Set<UUID> retry = new HashSet<>(LOADING.keySet());
        LOADING.clear();
        LOADING_LEVEL.clear();

        for (DragonRecord rec : new ArrayList<>(rt.service().dragons())) {
            if (rec.owner() == null || rec.downed() || !rec.primordial().isBlank() || rec.stage() > MAX_FOLLOW_STAGE) continue;
            ServerPlayer owner = rt.server().getPlayerList().getPlayer(rec.owner());
            if (owner == null || owner.isSpectator()) continue;
            Entity d = rt.bonds().find(rec.uuid());
            if (d == null) {
                if (retry.contains(rec.uuid())) continue; // deja tente : on attend le prochain tour
                ServerLevel lvl = levelOf(rt, rec.dimension());
                if (lvl == null) continue;
                int cx = rec.x() >> 4, cz = rec.z() >> 4;
                lvl.setChunkForced(cx, cz, true);
                LOADING.put(rec.uuid(), new int[]{cx, cz});
                LOADING_LEVEL.put(rec.uuid(), lvl);
                continue;
            }
            if (!(d instanceof TamableAnimal t) || !t.isTame() || DragonDowned.isDowned(d)) continue;
            if (t.isOrderedToSit() || d.isPassenger() || d.isVehicle()) continue;
            boolean otherLevel = d.level() != owner.level();
            if (!otherLevel && d.distanceToSqr(owner) < FOLLOW_DISTANCE * FOLLOW_DISTANCE) continue;
            bringTo(d, owner);
            rt.bonds().sync(d);
        }
    }

    /** Rappel manuel : fonctionne pour les dragons de tout stade, meme hors zone chargee ou dimension. */
    static String recall(FactionRuntime rt, UUID playerId, UUID dragonId) {
        ServerPlayer player = rt.server().getPlayerList().getPlayer(playerId);
        if (player == null) return "Joueur introuvable.";
        DragonRecord rec = rt.service().dragon(dragonId);
        if (rec == null || !playerId.equals(rec.owner())) return "Ce dragon ne vous appartient pas.";
        var faction = rt.service().factionOf(playerId);
        if (faction == null || !(faction.id().equals("dragonnier") || faction.id().equals("chasseur")))
            return "Seuls les Dragonniers et les Chasseurs de dragon peuvent rappeler leur dragon.";
        if (rec.downed()) return "Votre dragon est à terre : sauvez-le d'abord.";
        if (PENDING_RECALLS.containsKey(dragonId)) return "Votre dragon est déjà en cours de rappel.";

        Entity dragon = rt.bonds().find(dragonId);
        if (dragon != null) {
            if (!dragon.isAlive() || DragonDowned.isDowned(dragon)) return "Votre dragon est à terre : sauvez-le d'abord.";
            if (dragon.isPassenger() || !dragon.getPassengers().isEmpty())
                return "Votre dragon transporte quelqu'un ou est transporté : libérez-le avant de le rappeler.";
            if (bringTo(dragon, player)) {
                setCommand(dragon, 2);
                rt.bonds().sync(dragon);
                return "Votre dragon a entendu votre appel et vous a rejoint.";
            }
            return "Aucun espace assez grand n'est disponible près de vous pour faire venir votre dragon.";
        }

        ServerLevel origin = levelOf(rt, rec.dimension());
        if (origin == null || rec.dimension().isBlank()) return "Impossible de localiser votre dragon : sa dernière position est inconnue.";
        int cx = rec.x() >> 4, cz = rec.z() >> 4;
        origin.setChunkForced(cx, cz, true);
        PENDING_RECALLS.put(dragonId, new PendingRecall(playerId, origin, cx, cz));
        return "Votre appel résonne au loin… votre dragon est recherché.";
    }

    /** Traite les rappels dont le dragon vient d'etre charge. */
    static void tickRecall(FactionRuntime rt) {
        Iterator<Map.Entry<UUID, PendingRecall>> it = PENDING_RECALLS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, PendingRecall> entry = it.next();
            UUID dragonId = entry.getKey();
            PendingRecall pending = entry.getValue();
            pending.ticks++;
            ServerPlayer player = rt.server().getPlayerList().getPlayer(pending.player);
            Entity dragon = rt.bonds().find(dragonId);
            if (player == null) {
                pending.release();
                it.remove();
                continue;
            }
            if (pending.ticks > 200) {
                pending.release();
                it.remove();
                Entity restored = restoreSnapshot(rt, player, dragonId);
                if (restored != null) {
                    setCommand(restored, 2);
                    rt.bonds().sync(restored);
                    rt.message(player, "Votre dragon était introuvable : il a été rappelé grâce à sa dernière sauvegarde, en conservant son état et ses blessures.");
                } else {
                    rt.message(player, "Votre dragon est introuvable et aucune sauvegarde exploitable n'est disponible pour le restaurer.");
                }
                continue;
            }
            if (dragon == null) continue;
            pending.release();
            it.remove();
            if (!dragon.isAlive() || DragonDowned.isDowned(dragon)) {
                rt.message(player, "Votre dragon est à terre : sauvez-le d'abord.");
            } else if (dragon.isPassenger() || !dragon.getPassengers().isEmpty()) {
                rt.message(player, "Votre dragon transporte quelqu'un ou est transporté : libérez-le avant de le rappeler.");
            } else if (bringTo(dragon, player)) {
                setCommand(dragon, 2);
                rt.bonds().sync(dragon);
                rt.message(player, "Votre dragon a entendu votre appel et vous a rejoint.");
            } else {
                rt.message(player, "Aucun espace assez grand n'est disponible près de vous pour faire venir votre dragon.");
            }
        }
    }

    /** Crée un dragon de feu vert apprivoisé pour un joueur, avec un lien initial réglable. */
    static String adminCreateEmerald(FactionRuntime rt, ServerPlayer owner, int bondPercent) {
        if (bondPercent < 0 || bondPercent > 100) return "Le lien doit être compris entre 0 et 100.";
        var type = net.minecraft.world.entity.EntityType.byString("iceandfire:fire_dragon");
        if (type.isEmpty()) return "Type iceandfire:fire_dragon introuvable. Vérifiez que Ice and Fire est installé.";
        Entity dragon = type.get().create(owner.serverLevel());
        if (dragon == null) return "Impossible de créer le dragon.";
        Vec3 look = owner.getLookAngle().multiply(1, 0, 1);
        if (look.lengthSqr() < 1.0E-4) look = new Vec3(0, 0, 1);
        Vec3 pos = owner.position().add(look.normalize().scale(5));
        dragon.moveTo(pos.x, owner.getY(), pos.z, owner.getYRot(), 0F);
        if (!(dragon instanceof TamableAnimal tame)) return "Le dragon Ice and Fire n'est pas compatible avec l'apprivoisement attendu.";
        try {
            dragon.getClass().getMethod("setVariant", int.class).invoke(dragon, 1);
            dragon.getClass().getMethod("setAgeInDays", int.class).invoke(dragon, 25);
        } catch (ReflectiveOperationException ex) {
            return "Impossible de définir la variante verte ou l'âge du dragon : " + ex.getMessage();
        }
        tame.setTame(true, true);
        tame.setOwnerUUID(owner.getUUID());
        if (!owner.serverLevel().addFreshEntity(dragon)) return "Le serveur a refusé l'apparition du dragon.";
        long now = System.currentTimeMillis();
        BondSystem.writeBond(dragon, owner.getUUID(), new fr.citizen.factions.core.Bond(bondPercent, now, now));
        rt.bonds().sync(dragon);
        return "OK:Dragon de feu vert (émeraude) créé pour " + owner.getGameProfile().getName()
                + " avec un lien initial de " + bondPercent + " %.";
    }

    /** Restauration administrative d'un dragon absent depuis sa dernière sauvegarde NBT. */
    static String adminRestore(FactionRuntime rt, ServerPlayer owner, UUID dragonId) {
        DragonRecord rec = rt.service().dragon(dragonId);
        if (rec == null) return "Aucune fiche ne correspond à cet UUID.";
        if (!owner.getUUID().equals(rec.owner())) return "Cet UUID n'appartient pas à ce joueur.";
        if (rt.bonds().find(dragonId) != null) return "Ce dragon existe déjà dans le monde : aucune copie n'a été créée.";
        if (rec.snapshot().isBlank()) return "Aucune sauvegarde NBT disponible pour ce dragon. La fiche seule ne permet pas de recréer son apparence et ses blessures.";
        Entity restored = restoreSnapshot(rt, owner, dragonId);
        if (restored == null) return "La sauvegarde existe, mais sa restauration a échoué. Consultez la console du serveur pour le détail.";
        setCommand(restored, 2);
        rt.bonds().sync(restored);
        return "OK:Dragon restauré auprès de " + owner.getGameProfile().getName() + " avec son état sauvegardé.";
    }

    /** Restaure l'entite depuis sa derniere sauvegarde NBT complete, sans la soigner ni changer son UUID. */
    private static Entity restoreSnapshot(FactionRuntime rt, ServerPlayer owner, UUID dragonId) {
        DragonRecord rec = rt.service().dragon(dragonId);
        if (rec == null || rec.snapshot().isBlank()) return null;
        try {
            CompoundTag tag = TagParser.parseTag(rec.snapshot());
            Entity restored = net.minecraft.world.entity.EntityType.loadEntityRecursive(tag, owner.serverLevel(), e -> e);
            if (restored == null || !DragonBridge.isDragon(restored) || !dragonId.equals(restored.getUUID())) return null;
            if (!(restored instanceof TamableAnimal tame) || !tame.isTame() || !owner.getUUID().equals(tame.getOwnerUUID())) return null;
            if (restored instanceof LivingEntity living && !living.isAlive()) return null;
            if (restored.isPassenger() || !restored.getPassengers().isEmpty()) restored.ejectPassengers();
            Vec3 look = owner.getLookAngle().multiply(1, 0, 1);
            if (look.lengthSqr() < 1.0E-4) look = new Vec3(0, 0, 1);
            Vec3 desired = owner.position().subtract(look.normalize().scale(3.5));
            Vec3 safe = findSafeLanding(owner.serverLevel(), restored, desired);
            if (safe == null) return null;
            restored.teleportTo(safe.x, safe.y, safe.z);
            if (!owner.serverLevel().addFreshEntity(restored)) return null;
            restored.hurtMarked = true;
            owner.serverLevel().sendParticles(ParticleTypes.POOF, safe.x, safe.y + 0.5, safe.z, 18, 0.5, 0.4, 0.5, 0.03);
            owner.serverLevel().playSound(null, BlockPos.containing(safe), SoundEvents.GOAT_HORN_SOUND_VARIANTS.get(0).value(), SoundSource.PLAYERS, 1.5F, 1.1F);
            return restored;
        } catch (Exception ex) {
            fr.citizen.factions.CitizenFactions.LOGGER.error("Impossible de restaurer le dragon {} depuis sa sauvegarde NBT.", dragonId, ex);
            return null;
        }
    }

    private static boolean bringTo(Entity d, ServerPlayer owner) {
        Vec3 look = owner.getLookAngle().multiply(1, 0, 1);
        if (look.lengthSqr() < 1.0E-4) look = new Vec3(0, 0, 1);
        Vec3 desired = owner.position().subtract(look.normalize().scale(3.5)); // derriere le joueur, avec une marge pour la hitbox
        ServerLevel target = owner.serverLevel();
        Vec3 safe = findSafeLanding(target, d, desired);
        if (safe == null) return false; // mieux vaut attendre que de faire apparaitre le dragon dans un bloc
        if (d.level() == target) d.teleportTo(safe.x, safe.y, safe.z);
        else d.teleportTo(target, safe.x, safe.y, safe.z, Set.of(), owner.getYRot(), 0F);
        d.hurtMarked = true;
        target.sendParticles(ParticleTypes.POOF, safe.x, safe.y + 0.5, safe.z, 12, 0.4, 0.3, 0.4, 0.02);
        target.playSound(null, BlockPos.containing(safe), SoundEvents.GOAT_HORN_SOUND_VARIANTS.get(0).value(), SoundSource.PLAYERS, 1.5F, 1.1F);
        return true;
    }

    /** Point libre pour toute la hitbox du dragon, pas seulement deux blocs autour de ses pieds. */
    private static Vec3 findSafeLanding(ServerLevel level, Entity dragon, Vec3 desired) {
        int originX = (int) Math.floor(desired.x), originZ = (int) Math.floor(desired.z);
        for (int radius = 0; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int x = originX + dx, z = originZ + dz;
                    int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    if (y <= level.getMinBuildHeight() || y >= level.getMaxBuildHeight() - 2) continue;
                    BlockPos floor = new BlockPos(x, y - 1, z);
                    if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) continue;
                    Vec3 candidate = new Vec3(x + 0.5, y, z + 0.5);
                    AABB box = dragon.getBoundingBox().move(candidate.subtract(dragon.position()));
                    if (level.getWorldBorder().isWithinBounds(BlockPos.containing(candidate))
                            && level.noCollision(dragon, box)) return candidate;
                }
            }
        }
        return null;
    }

    // ================================================================== etat et repas

    static UiEnv.DragonLive live(FactionRuntime rt, UUID player, UUID dragon) {
        Entity d = rt.bonds().find(dragon);
        ServerPlayer p = rt.server().getPlayerList().getPlayer(player);
        if (!(d instanceof LivingEntity l) || p == null) return null;
        int hunger = intCall(d, "getHunger", -1);
        if (hunger < 0) return null;
        double dist = d.level() == p.level() ? Math.sqrt(d.distanceToSqr(p)) : -1;
        boolean shoulder = d.getVehicle() == p;
        int cmd = intCall(d, "getCommand", 0);
        boolean small = DragonBridge.info(d).stage() < 2;
        return new UiEnv.DragonLive(hunger, l.getHealth(), l.getMaxHealth(), dist, shoulder, !shoulder && cmd == 2, cmd == 1, small);
    }

    static String feed(FactionRuntime rt, UUID player, UUID dragon, boolean full) {
        ServerPlayer p = rt.server().getPlayerList().getPlayer(player);
        Entity d = rt.bonds().find(dragon);
        if (p == null) return "Joueur introuvable.";
        if (!(d instanceof LivingEntity l)) return "Votre dragon est trop loin (zone non chargée). Rapprochez-vous de lui.";
        if (d.level() != p.level() || d.distanceToSqr(p) > FEED_RANGE * FEED_RANGE)
            return "Votre dragon est trop loin pour être nourri (" + (int) FEED_RANGE + " blocs maximum).";
        if (DragonDowned.isDowned(d)) return "Votre dragon est à terre : sauvez-le d'abord.";
        int hunger = intCall(d, "getHunger", -1);
        if (hunger < 0) return "Ce dragon ne peut pas être nourri.";
        boolean fish = DragonBridge.info(d).species().equals("ice"); // les dragons de glace mangent aussi du poisson
        int eaten = 0, gained = 0;
        do {
            if (hunger >= 100 && l.getHealth() >= l.getMaxHealth()) break;
            ItemStack food = bestFood(p, fish);
            if (food.isEmpty()) break;
            int points = foodPoints(food, fish);
            ItemStack copy = food.copyWithCount(1);
            if (!p.isCreative()) food.shrink(1);
            hunger = Math.min(100, hunger + points);
            l.setHealth(Math.min(l.getMaxHealth(), l.getHealth() + points / 10F));
            gained += points;
            eaten++;
            if (d.level() instanceof ServerLevel sl)
                sl.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, copy), d.getX(), d.getEyeY(), d.getZ(), 8, 0.4, 0.3, 0.4, 0.05);
        } while (full);
        if (eaten == 0) {
            if (hunger >= 100) return "Votre dragon n'a plus faim.";
            return fish ? "Il vous faut de la viande ou du poisson dans votre inventaire." : "Il vous faut de la viande dans votre inventaire.";
        }
        setHunger(d, hunger);
        d.level().playSound(null, d.blockPosition(), SoundEvents.GENERIC_EAT, SoundSource.NEUTRAL, 1.5F, 0.6F);
        return "Votre dragon a mangé " + eaten + " morceau(x) (+" + gained + " de satiété). Faim : " + hunger + " / 100.";
    }

    /** Ordres du menu /dragon : poser a terre, prendre sur l'epaule, suivre, rester. */
    static String order(FactionRuntime rt, UUID player, UUID dragon, String order) {
        ServerPlayer p = rt.server().getPlayerList().getPlayer(player);
        Entity d = rt.bonds().find(dragon);
        if (p == null) return "Joueur introuvable.";
        if (d == null || d.level() != p.level()) return "Votre dragon est trop loin (zone non chargée).";
        if (DragonDowned.isDowned(d)) return "Votre dragon est à terre : sauvez-le d'abord.";
        switch (order) {
            case "poser" -> {
                if (d.getVehicle() != p) return "Votre dragon n'est pas sur votre épaule.";
                Vec3 spot = shoulderLanding(p, d);
                if (spot == null) return "Aucun espace assez grand n'est disponible pour poser votre dragon ici.";
                // Ne jamais detacher le dragon avant d'avoir valide une destination libre :
                // sinon un echec de recherche le laisse invisible ou bloque contre le joueur.
                d.stopRiding();
                d.teleportTo(spot.x, spot.y, spot.z);
                d.hurtMarked = true;
                setCommand(d, 2);
                return "Vous posez votre dragon à terre : il vous suit.";
            }
            case "epaule" -> {
                DragonBridge.Info info = DragonBridge.info(d);
                if (info.stage() >= 2) return "Votre dragon est devenu trop grand pour tenir sur votre épaule.";
                if (d.distanceToSqr(p) > 12 * 12) return "Approchez-vous de votre dragon (12 blocs maximum).";
                if (p.getPassengers().size() >= 3) return "Vous portez déjà trop de dragons.";
                String deny = rt.bonds().denyReason(p, info);
                if (deny != null) return deny;
                if (d.isPassenger()) d.stopRiding();
                if (!d.startRiding(p, true)) return "Votre dragon ne veut pas monter sur votre épaule.";
                return "Votre dragon grimpe sur votre épaule.";
            }
            case "suivre" -> {
                if (d.getVehicle() == p) return "Votre dragon est déjà sur votre épaule.";
                setCommand(d, 2);
                return "Votre dragon vous suit.";
            }
            case "rester" -> {
                if (d.getVehicle() == p) {
                    Vec3 spot = shoulderLanding(p, d);
                    if (spot == null) return "Aucun espace assez grand n'est disponible pour poser votre dragon ici.";
                    d.stopRiding();
                    d.teleportTo(spot.x, spot.y, spot.z);
                    d.hurtMarked = true;
                }
                setCommand(d, 1);
                return "Votre dragon reste ici.";
            }
            default -> { return "Ordre inconnu."; }
        }
    }

    /** Destination libre devant le joueur, calculee avant le detachement du dragon. */
    private static Vec3 shoulderLanding(ServerPlayer player, Entity dragon) {
        Vec3 look = player.getLookAngle().multiply(1, 0, 1);
        if (look.lengthSqr() < 1.0E-4) look = new Vec3(0, 0, 1);
        Vec3 desired = player.position().add(look.normalize().scale(3.5));
        return findSafeLanding(player.serverLevel(), dragon, desired);
    }

    private static void setCommand(Entity e, int cmd) {
        try { e.getClass().getMethod("setCommand", int.class).invoke(e, cmd); }
        catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    /** La nourriture la plus nourrissante de l'inventaire (viande, et poisson si permis). */
    private static ItemStack bestFood(ServerPlayer p, boolean fish) {
        ItemStack best = ItemStack.EMPTY;
        int bestPts = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            int pts = foodPoints(s, fish);
            if (pts > bestPts) { best = s; bestPts = pts; }
        }
        return best;
    }

    private static int foodPoints(ItemStack s, boolean fish) {
        if (s.isEmpty()) return 0;
        FoodProperties food = s.get(DataComponents.FOOD);
        if (food == null) return 0;
        if (s.is(ItemTags.MEAT) || (fish && s.is(ItemTags.FISHES))) return food.nutrition() * 10;
        return 0;
    }

    private static int intCall(Entity e, String name, int def) {
        try {
            Object o = e.getClass().getMethod(name).invoke(e);
            return o instanceof Number n ? n.intValue() : def;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return def;
        }
    }

    private static void setHunger(Entity e, int v) {
        try { e.getClass().getMethod("setHunger", int.class).invoke(e, v); }
        catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private static ServerLevel levelOf(FactionRuntime rt, String dim) {
        for (ServerLevel l : rt.server().getAllLevels()) if (l.dimension().location().toString().equals(dim)) return l;
        return null;
    }

    /** Arret du serveur : liberer les zones chargees de force. */
    static void stop() {
        for (Map.Entry<UUID, int[]> e : LOADING.entrySet()) {
            ServerLevel l = LOADING_LEVEL.get(e.getKey());
            if (l != null) l.setChunkForced(e.getValue()[0], e.getValue()[1], false);
        }
        LOADING.clear();
        LOADING_LEVEL.clear();
        for (PendingRecall pending : PENDING_RECALLS.values()) pending.release();
        PENDING_RECALLS.clear();
    }
}
