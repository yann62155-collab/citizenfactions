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
import net.minecraft.world.entity.MoverType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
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
        if (FLIGHTS.containsKey(rec.uuid())) return "Votre dragon primordial est déjà en vol.";
        Entity d = rt.bonds().find(rec.uuid());
        Flight f = new Flight(rec.uuid(), p.getUUID(), Mode.ARRIVE);
        if (d == null) {
            // dragon dans une zone non chargee : on charge sa derniere position connue
            ServerLevel lvl = levelOf(rt, rec.dimension());
            if (lvl == null) return "Dragon introuvable (dernière position inconnue).";
            f.mode = Mode.WAIT_LOAD;
            f.forcedLevel = lvl;
            f.forcedX = rec.x() >> 4;
            f.forcedZ = rec.z() >> 4;
            lvl.setChunkForced(f.forcedX, f.forcedZ, true);
        } else if (d.level() != p.level()) {
            return "Votre dragon primordial est dans une autre dimension.";
        } else if (!d.getPassengers().isEmpty()) {
            return "Quelqu'un monte déjà votre dragon primordial.";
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
                    if (d.level() != p.level()) {
                        rt.message(p, "Votre dragon primordial est dans une autre dimension.");
                        it.remove();
                        continue;
                    }
                    f.mode = Mode.ARRIVE;
                    f.ticks = 0;
                    startArrive(p, d);
                } else if (f.ticks > LOAD_TIMEOUT || p == null) {
                    unforce(f);
                    if (p != null) rt.message(p, "Votre dragon primordial ne répond pas (introuvable à sa dernière position connue).");
                    it.remove();
                }
                continue;
            }
            if (d == null || !d.isAlive()) { it.remove(); continue; }
            if (DragonDowned.isDowned(d)) {
                // Ne jamais laisser un dragon a terre avec son IA/gravite desactivees.
                release(d, true);
                it.remove();
                continue;
            }
            if (f.mode == Mode.ARRIVE) {
                if (p == null || p.level() != d.level() || f.ticks > ARRIVE_TIMEOUT) { release(d, true); it.remove(); continue; }
                if (arriveStep(p, d)) {
                    release(d, false);
                    it.remove();
                    ((ServerLevel) d.level()).sendParticles(ParticleTypes.CLOUD, d.getX(), d.getY() + 0.5, d.getZ(), 40, 2, 0.3, 2, 0.05);
                    d.level().playSound(null, d.blockPosition(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.NEUTRAL, 3.0F, 0.6F);
                    rt.message(p, "Votre dragon primordial s'est posé près de vous.");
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

    private static void startArrive(ServerPlayer p, Entity d) {
        takeControl(d);
        // apparait haut dans le ciel, devant le joueur, s'il est loin ou hors de vue
        if (d.distanceToSqr(p) > 90 * 90) {
            Vec3 look = p.getLookAngle();
            Vec3 dir = new Vec3(look.x, 0, look.z);
            if (dir.lengthSqr() < 1.0E-4) dir = new Vec3(0, 0, 1);
            Vec3 start = p.position().add(dir.normalize().scale(70)).add(0, 40, 0);
            double startY = Math.min(start.y, d.level().getMaxBuildHeight() - 5);
            AABB destinationBox = d.getBoundingBox().move(start.x - d.getX(), startY - d.getY(), start.z - d.getZ());
            if (d.level().noCollision(d, destinationBox)) {
                d.teleportTo(start.x, startY, start.z);
                d.hurtMarked = true; // force une mise a jour de position pour les clients qui suivent deja le dragon
            }
        }
        d.level().playSound(null, d.blockPosition(), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.NEUTRAL, 6.0F, 0.7F);
    }

    /** @return vrai quand le dragon est pose dans un volume entierement libre. */
    private static boolean arriveStep(ServerPlayer p, Entity d) {
        Vec3 side = p.getLookAngle().multiply(1, 0, 1);
        if (side.lengthSqr() < 1.0E-4) side = new Vec3(0, 0, 1);
        Vec3 landXZ = p.position().add(side.normalize().scale(9));
        int groundY = d.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                (int) Math.floor(landXZ.x), (int) Math.floor(landXZ.z));
        Vec3 landing = findSafeLanding(d, landXZ.x, landXZ.z);
        // S'il n'existe pas de place assez grande, le dragon attend en vol au-dessus de la zone.
        Vec3 target = landing != null ? landing : new Vec3(landXZ.x, groundY + 10, landXZ.z);
        Vec3 pos = d.position();
        Vec3 delta = target.subtract(pos);
        double horiz = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        double cruise = Math.max(target.y + Math.min(25, horiz * 0.5), target.y);
        Vec3 aim = horiz > 3 ? new Vec3(target.x, cruise, target.z) : target;
        Vec3 step = aim.subtract(pos);
        double dist = step.length();

        if (dist < 1.2 && horiz < 3 && landing != null) {
            d.move(MoverType.SELF, target.subtract(d.position()));
            d.setDeltaMovement(Vec3.ZERO);
            d.hurtMarked = true;
            return d.position().distanceToSqr(target) < 1.5;
        }
        if (dist < 1.0E-4) return false;

        Vec3 move = step.scale(Math.min(SPEED, dist) / dist);
        face(d, move);
        // Entity.move applique les collisions du monde ; moveTo teleporterait le dragon a travers les blocs.
        d.move(MoverType.SELF, move);
        if (d.horizontalCollision) d.move(MoverType.SELF, new Vec3(0, 0.65, 0));
        d.setDeltaMovement(Vec3.ZERO);
        d.hurtMarked = true;
        if (d.tickCount % 12 == 0)
            d.level().playSound(null, d.blockPosition(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.NEUTRAL, 2.5F, 0.7F);
        return false;
    }

    /** Cherche un point d'atterrissage qui laisse passer toute la hitbox reelle du dragon. */
    private static Vec3 findSafeLanding(Entity d, double x, double z) {
        ServerLevel level = (ServerLevel) d.level();
        int originX = (int) Math.floor(x), originZ = (int) Math.floor(z);
        for (int radius = 0; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int bx = originX + dx, bz = originZ + dz;
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                    if (y <= level.getMinBuildHeight() || y >= level.getMaxBuildHeight() - 2) continue;
                    BlockPos floor = new BlockPos(bx, y - 1, bz);
                    if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) continue;
                    Vec3 candidate = new Vec3(bx + 0.5, y, bz + 0.5);
                    AABB box = d.getBoundingBox().move(candidate.subtract(d.position()));
                    if (level.getWorldBorder().isWithinBounds(BlockPos.containing(candidate))
                            && level.noCollision(d, box)) return candidate;
                }
            }
        }
        return null;
    }

    private static void leaveStep(Entity d, Flight f) {
        Vec3 move = f.away.scale(SPEED).add(0, f.ticks < 40 ? 0.55 : 0.15, 0);
        if (d.horizontalCollision) move = move.add(0, 0.8, 0);
        face(d, move);
        move = new Vec3(move.x, Math.min(move.y, d.level().getMaxBuildHeight() - 10 - d.getY()), move.z);
        d.move(MoverType.SELF, move);
        d.setDeltaMovement(Vec3.ZERO);
        d.hurtMarked = true;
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
