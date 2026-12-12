package fr.citizen.factions.platform;

import fr.citizen.factions.core.DragonRecord;
import fr.citizen.factions.core.Faction;
import fr.citizen.factions.core.FactionPermission;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Appel et envoi en promenade des dragons primordiaux, par commande.
 * Appel : le dragon (charge au besoin) apparait haut dans le ciel devant le joueur puis vole jusqu'a lui et se pose.
 * Promenade : il decolle, s'eloigne, puis reprend sa liberte (ordre « debout » d'Ice and Fire).
 * Pendant le vol, c'est le mod qui pilote le dragon (son IA est suspendue), pour un trajet fluide et visible.
 */
public final class PrimordialRecall {
    private enum Mode { WAIT_LOAD, ARRIVE, LEAVE }

    private static final class Flight {
        final UUID dragon, player;
        /** « Votre dragon primordial » ou « Votre dragon » (messages). */
        String label = "Votre dragon primordial";
        Mode mode;
        int ticks;
        Vec3 away;
        int forcedX = Integer.MIN_VALUE, forcedZ;
        ServerLevel forcedLevel;
        Flight(UUID dragon, UUID player, Mode mode) { this.dragon = dragon; this.player = player; this.mode = mode; }
    }

    private static final Map<UUID, Flight> FLIGHTS = new HashMap<>();
    private static final double SPEED = 1.3;      // blocs par tick (environ 26 blocs/s)
    private static final int ARRIVE_TIMEOUT = 900, LEAVE_TICKS = 140, LOAD_TIMEOUT = 200;

    private PrimordialRecall() { }

    // ================================================================== commandes

    /** @return message d'erreur, ou null si l'appel est lance. */
    public static String call(FactionRuntime rt, ServerPlayer p) {
        DragonRecord rec = findPrimordial(rt, p);
        if (rec == null) return lastError;
        return callRecord(rt, p, rec, "Votre dragon primordial");
    }

    /**
     * Rappel de n'importe quel dragon du joueur (menu /dragon). Les jeunes dragons, qui ne volent pas, et ceux d'une
     * autre dimension sont ramenes directement pres du joueur ; les autres arrivent en volant.
     */
    public static String callDragon(FactionRuntime rt, ServerPlayer p, UUID dragon) {
        DragonRecord rec = rt.service().dragon(dragon);
        if (rec == null) return "Dragon inconnu.";
        if (rec.downed()) return "Votre dragon est à terre : un Dragonnier ou un Chasseur de dragon doit le sauver.";
        return callRecord(rt, p, rec, rec.primordial().isBlank() ? "Votre dragon" : "Votre dragon primordial");
    }

    private static String callRecord(FactionRuntime rt, ServerPlayer p, DragonRecord rec, String label) {
        if (FLIGHTS.containsKey(rec.uuid())) return label + " est déjà en route.";
        Entity d = rt.bonds().find(rec.uuid());
        Flight f = new Flight(rec.uuid(), p.getUUID(), Mode.ARRIVE);
        f.label = label;
        if (d == null) {
            // dragon dans une zone non chargee : on charge sa derniere position connue
            ServerLevel lvl = levelOf(rt, rec.dimension());
            if (lvl == null) return "Dragon introuvable (dernière position inconnue).";
            f.mode = Mode.WAIT_LOAD;
            f.forcedLevel = lvl;
            f.forcedX = rec.x() >> 4;
            f.forcedZ = rec.z() >> 4;
            lvl.setChunkForced(f.forcedX, f.forcedZ, true);
        } else if (!d.getPassengers().isEmpty()) {
            return "Quelqu'un monte déjà " + label.toLowerCase() + ".";
        } else if (d.getVehicle() == p) {
            return label + " est déjà sur votre épaule.";
        } else if (needsTeleport(p, d)) {
            DragonCare.bringTo(d, p);
            rt.bonds().sync(d);
            return null;
        }
        FLIGHTS.put(rec.uuid(), f);
        if (d != null) startArrive(p, d);
        p.level().playSound(null, p.blockPosition(), SoundEvents.GOAT_HORN_SOUND_VARIANTS.get(0).value(), SoundSource.PLAYERS, 2.0F, 0.9F);
        return null;
    }

    public static String dismiss(FactionRuntime rt, ServerPlayer p) {
        DragonRecord rec = findPrimordial(rt, p);
        if (rec == null) return lastError;
        Entity d = rt.bonds().find(rec.uuid());
        if (d == null || d.level() != p.level() || d.distanceToSqr(p) > 128 * 128)
            return "Votre dragon primordial doit être près de vous pour l'envoyer se promener.";
        if (!d.getPassengers().isEmpty()) return "Descendez d'abord de votre dragon.";
        Flight f = FLIGHTS.get(rec.uuid());
        if (f != null) release(d, false);
        f = new Flight(rec.uuid(), p.getUUID(), Mode.LEAVE);
        Vec3 look = p.getLookAngle();
        Vec3 dir = new Vec3(look.x, 0, look.z);
        if (dir.lengthSqr() < 1.0E-4) dir = new Vec3(1, 0, 0);
        f.away = dir.normalize();
        FLIGHTS.put(rec.uuid(), f);
        takeControl(d);
        return null;
    }

    private static String lastError;

    /** Le primordial de la faction du joueur (de preference le sien), si le joueur a le droit de le diriger. */
    private static DragonRecord findPrimordial(FactionRuntime rt, ServerPlayer p) {
        Faction f = rt.service().factionOf(p.getUUID());
        boolean admin = Config.get(Config.ADMIN_BYPASS) && Admins.is(p);
        if (f == null && !admin) { lastError = "Vous n'appartenez à aucune faction."; return null; }
        if (!admin && !rt.service().has(p.getUUID(), FactionPermission.MONTER_PRIMORDIAL)) {
            lastError = "Seul le grade le plus élevé de votre faction (Primodiau) peut appeler le dragon primordial.";
            return null;
        }
        DragonRecord best = null;
        for (DragonRecord d : rt.service().dragons()) {
            if (d.primordial().isBlank() || d.downed()) continue;
            if (f != null && !d.primordial().equals(f.id()) && !admin) continue;
            if (best == null || p.getUUID().equals(d.owner())) best = d;
        }
        if (best == null) lastError = "Aucun dragon primordial disponible pour votre faction (il est peut-être à terre).";
        return best;
    }

    // ================================================================== vol

    /** Chaque tick serveur. */
    static void tick(FactionRuntime rt) {
        if (FLIGHTS.isEmpty()) return;
        Iterator<Flight> it = FLIGHTS.values().iterator();
        while (it.hasNext()) {
            Flight f = it.next();
            f.ticks++;
            ServerPlayer p = rt.server().getPlayerList().getPlayer(f.player);
            Entity d = rt.bonds().find(f.dragon);
            if (f.mode == Mode.WAIT_LOAD) {
                if (d != null && p != null) {
                    unforce(f);
                    if (needsTeleport(p, d)) {
                        DragonCare.bringTo(d, p);
                        rt.bonds().sync(d);
                        rt.message(p, f.label + " vous a rejoint.");
                        it.remove();
                        continue;
                    }
                    f.mode = Mode.ARRIVE;
                    f.ticks = 0;
                    startArrive(p, d);
                } else if (f.ticks > LOAD_TIMEOUT || p == null) {
                    unforce(f);
                    if (p != null) rt.message(p, f.label + " ne répond pas (introuvable à sa dernière position connue).");
                    it.remove();
                }
                continue;
            }
            if (d == null || !d.isAlive() || DragonDowned.isDowned(d)) { it.remove(); continue; }
            if (f.mode == Mode.ARRIVE) {
                if (p == null || p.level() != d.level() || f.ticks > ARRIVE_TIMEOUT) { release(d, true); it.remove(); continue; }
                if (arriveStep(p, d)) {
                    release(d, false);
                    ClientResync.later(d);
                    it.remove();
                    ((ServerLevel) d.level()).sendParticles(ParticleTypes.CLOUD, d.getX(), d.getY() + 0.5, d.getZ(), 40, 2, 0.3, 2, 0.05);
                    d.level().playSound(null, d.blockPosition(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.NEUTRAL, 3.0F, 0.6F);
                    rt.message(p, f.label + " s'est posé près de vous.");
                }
            } else {
                leaveStep(d, f);
                if (f.ticks >= LEAVE_TICKS) {
                    release(d, true);
                    command(d, 0); // « debout » : il se promene librement
                    it.remove();
                    if (p != null) rt.message(p, "Votre dragon primordial est parti se promener. Utilisez /primordial appeler pour le faire revenir.");
                }
            }
        }
    }

    /** Jeune dragon (ne vole pas encore) ou autre dimension : on le ramene directement. */
    private static boolean needsTeleport(ServerPlayer p, Entity d) {
        return d.level() != p.level() || DragonBridge.info(d).stage() <= 2;
    }

    private static void startArrive(ServerPlayer p, Entity d) {
        takeControl(d);
        // apparait haut dans le ciel, devant le joueur, s'il est loin ou hors de vue
        if (d.distanceToSqr(p) > 90 * 90) {
            Vec3 look = p.getLookAngle();
            Vec3 dir = new Vec3(look.x, 0, look.z);
            if (dir.lengthSqr() < 1.0E-4) dir = new Vec3(0, 0, 1);
            Vec3 start = p.position().add(dir.normalize().scale(70)).add(0, 40, 0);
            d.teleportTo(start.x, Math.min(start.y, d.level().getMaxBuildHeight() - 5), start.z);
            ClientResync.later(d);
        }
        d.level().playSound(null, d.blockPosition(), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.NEUTRAL, 6.0F, 0.7F);
    }

    /** @return vrai quand le dragon est pose. */
    private static boolean arriveStep(ServerPlayer p, Entity d) {
        Vec3 side = p.getLookAngle().multiply(1, 0, 1);
        if (side.lengthSqr() < 1.0E-4) side = new Vec3(0, 0, 1);
        Vec3 landXZ = p.position().add(side.normalize().scale(7));
        int groundY = d.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(landXZ.x), (int) Math.floor(landXZ.z));
        Vec3 target = new Vec3(landXZ.x, groundY, landXZ.z);
        Vec3 pos = d.position();
        Vec3 delta = target.subtract(pos);
        double horiz = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        // reste en altitude tant qu'il est loin, puis descend en planant
        double cruise = Math.max(groundY + Math.min(25, horiz * 0.5), groundY);
        Vec3 aim = horiz > 3 ? new Vec3(target.x, cruise, target.z) : target;
        Vec3 step = aim.subtract(pos);
        double dist = step.length();
        if (dist < 1.2 && horiz < 3) {
            d.moveTo(target.x, target.y, target.z, d.getYRot(), 0F);
            return true;
        }
        Vec3 move = step.scale(Math.min(SPEED, dist) / dist);
        face(d, move);
        d.moveTo(pos.x + move.x, pos.y + move.y, pos.z + move.z, d.getYRot(), d.getXRot());
        d.setDeltaMovement(Vec3.ZERO); // on deplace nous-memes : pas de double mouvement
        if (d.tickCount % 12 == 0)
            d.level().playSound(null, d.blockPosition(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.NEUTRAL, 2.5F, 0.7F);
        return false;
    }

    private static void leaveStep(Entity d, Flight f) {
        Vec3 move = f.away.scale(SPEED).add(0, f.ticks < 40 ? 0.55 : 0.15, 0);
        face(d, move);
        Vec3 pos = d.position();
        d.moveTo(pos.x + move.x, Math.min(pos.y + move.y, d.level().getMaxBuildHeight() - 10), pos.z + move.z, d.getYRot(), d.getXRot());
        d.setDeltaMovement(Vec3.ZERO); // on deplace nous-memes : pas de double mouvement
        if (f.ticks == 1) d.level().playSound(null, d.blockPosition(), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.NEUTRAL, 5.0F, 0.8F);
        if (d.tickCount % 12 == 0) d.level().playSound(null, d.blockPosition(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.NEUTRAL, 2.5F, 0.7F);
    }

    private static void face(Entity d, Vec3 move) {
        float yaw = (float) (Math.toDegrees(Math.atan2(-move.x, move.z)));
        d.setYRot(yaw);
        if (d instanceof LivingEntity l) { l.setYHeadRot(yaw); l.yBodyRot = yaw; }
    }

    // ================================================================== controle du dragon

    private static void takeControl(Entity d) {
        if (d instanceof Mob m) { m.setNoAi(true); m.getNavigation().stop(); m.setTarget(null); }
        d.setNoGravity(true);
        call(d, "setOrderedToSit", false);
        call(d, "setInSittingPose", false);
        call(d, "setFlying", true);
        call(d, "setHovering", false);
    }

    /** Rend son IA au dragon. airborne = reste en vol (promenade, interruption). */
    private static void release(Entity d, boolean airborne) {
        d.setNoGravity(false);
        if (d instanceof Mob m) m.setNoAi(false);
        call(d, "setFlying", airborne);
        if (!airborne) call(d, "setHovering", false);
        d.setDeltaMovement(Vec3.ZERO);
    }

    private static void command(Entity d, int cmd) {
        try { d.getClass().getMethod("setCommand", int.class).invoke(d, cmd); }
        catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private static void call(Entity d, String name, boolean v) {
        try { d.getClass().getMethod(name, boolean.class).invoke(d, v); }
        catch (ReflectiveOperationException | RuntimeException ignored) { }
    }

    private static void unforce(Flight f) {
        if (f.forcedLevel != null && f.forcedX != Integer.MIN_VALUE) f.forcedLevel.setChunkForced(f.forcedX, f.forcedZ, false);
        f.forcedX = Integer.MIN_VALUE;
    }

    private static ServerLevel levelOf(FactionRuntime rt, String dim) {
        for (ServerLevel l : rt.server().getAllLevels()) if (l.dimension().location().toString().equals(dim)) return l;
        return null;
    }

    /** Arret du serveur : on rend la main a tous les dragons en vol. */
    static void stopAll(FactionRuntime rt) {
        for (Flight f : FLIGHTS.values()) {
            unforce(f);
            Entity d = rt.bonds().find(f.dragon);
            if (d != null) release(d, true);
        }
        FLIGHTS.clear();
    }

    static Component help() {
        return Component.literal("/primordial appeler — faire venir le dragon primordial ; /primordial promener — le laisser voler librement.");
    }
}
