package fr.citizen.factions.platform;

import fr.citizen.factions.core.Faction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.damagesource.DamageTypes;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Application des regles des factions aux dragons Ice and Fire, cote serveur :
 * - sans faction : aucun dragon (ni monte, ni interaction avec ses dragons, ni oeuf a poser) ;
 * - regle de la faction (ex. Dragonniers : tous sauf corrompus ; Chasseurs : corrompus uniquement) ;
 * - lien faible : le dragon peut refuser d'etre monte.
 * Les verifications se font AVANT le code d'Ice and Fire (interaction), avec un filet de securite sur la monte elle-meme.
 */
public final class DragonGuard {
    private DragonGuard() { }

    // ------------------------------------------------------------------ interactions avec un dragon

    public static void onInteract(PlayerInteractEvent.EntityInteract e) {
        InteractionResult r = check(e.getEntity() instanceof ServerPlayer p ? p : null, e.getTarget(), e.getHand(), e.getItemStack());
        if (r != null) { e.setCancellationResult(r); e.setCanceled(true); }
    }

    public static void onInteractSpecific(PlayerInteractEvent.EntityInteractSpecific e) {
        InteractionResult r = check(e.getEntity() instanceof ServerPlayer p ? p : null, e.getTarget(), e.getHand(), e.getItemStack());
        if (r != null) { e.setCancellationResult(r); e.setCanceled(true); }
    }

    /** @return null pour laisser faire, sinon le resultat d'annulation. */
    private static InteractionResult check(ServerPlayer p, Entity rawTarget, InteractionHand hand, ItemStack stack) {
        if (p == null) return null;
        FactionRuntime rt = FactionRuntime.current();
        if (rt == null) return null;
        Entity target = DragonBridge.root(rawTarget);
        if (!DragonBridge.isDragon(target) || !(target instanceof LivingEntity dragon)) return null;
        if (DragonDowned.isDowned(target)) return DragonDowned.interact(p, dragon, stack, hand == InteractionHand.MAIN_HAND);
        DragonBridge.Info info = DragonBridge.info(target);
        if (ModItems.isHunterSaddle(stack)) return hand == InteractionHand.MAIN_HAND ? hunterSaddle(p, rt, target, info, stack) : InteractionResult.FAIL;
        String wild = wildDeny(p, rt, info);
        if (wild != null) {
            if (hand == InteractionHand.MAIN_HAND) rt.message(p, wild);
            return InteractionResult.FAIL;
        }
        boolean mine = info.tamed() && p.getUUID().equals(info.owner());
        if (mine) rt.bonds().sync(target); // le dragon apparait dans « Mes dragons » meme s'il n'a jamais ete monte
        boolean mountAttempt = mine && stack.isEmpty() && !p.isShiftKeyDown() && !p.isPassenger();

        boolean bypass = Config.get(Config.ADMIN_BYPASS) && Admins.is(p);
        Faction f = rt.service().factionOf(p.getUUID());
        if (f == null && !bypass && (mine && Config.get(Config.BLOCK_INTERACTIONS) || mountAttempt)) {
            if (hand == InteractionHand.MAIN_HAND) rt.message(p, "Vous n'appartenez à aucune faction : vous ne pouvez pas avoir de dragon.");
            return InteractionResult.FAIL;
        }
        if (mountAttempt) {
            String deny = rt.bonds().denyReason(p, info);
            if (deny != null) {
                if (hand == InteractionHand.MAIN_HAND) rt.message(p, deny);
                return InteractionResult.FAIL;
            }
            if (info.stage() > 2 && hand == InteractionHand.MAIN_HAND && rt.bonds().refuses(dragon, p.getUUID())) {
                p.displayClientMessage(Component.literal("Votre dragon refuse de se laisser monter… Votre lien est encore trop faible."), true);
                return InteractionResult.FAIL;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ Book of Dragons

    /** Dragon Book of Dragons sauvage : seules les factions qui peuvent avoir des dragons « normaux » l'apprivoisent. */
    private static String wildDeny(ServerPlayer p, FactionRuntime rt, DragonBridge.Info info) {
        if (!DragonBridge.isBod(info.entity()) || info.tamed() || !Config.get(Config.BOD_WILD_LOCK)) return null;
        if (Config.get(Config.ADMIN_BYPASS) && Admins.is(p)) return null;
        Faction f = rt.service().factionOf(p.getUUID());
        if (f == null) return "Vous n'appartenez à aucune faction : vous ne pouvez pas apprivoiser de dragon.";
        if (f.rule().allows(false)) return null;
        if (f.rule().allows(true)) return "Un Chasseur de dragon n'apprivoise pas un dragon : domptez-le avec la Selle du Chasseur.";
        return "Votre faction ne peut pas avoir de dragon.";
    }

    /** Selle du Chasseur : dompte sur-le-champ un dragon Book of Dragons sauvage, qui devient un dragon de Chasseur. */
    private static InteractionResult hunterSaddle(ServerPlayer p, FactionRuntime rt, Entity target, DragonBridge.Info info, ItemStack stack) {
        if (!DragonBridge.isBod(target)) {
            rt.message(p, "La Selle du Chasseur ne fonctionne que sur les dragons de Book of Dragons.");
            return InteractionResult.FAIL;
        }
        if (Primordial.of(target) != null) {
            rt.message(p, "Un dragon primordial ne se dompte pas.");
            return InteractionResult.FAIL;
        }
        if (info.tamed()) {
            rt.message(p, p.getUUID().equals(info.owner()) ? "Ce dragon est déjà le vôtre." : "Ce dragon a déjà un maître.");
            return InteractionResult.FAIL;
        }
        boolean bypass = Config.get(Config.ADMIN_BYPASS) && Admins.is(p);
        Faction f = rt.service().factionOf(p.getUUID());
        if (!bypass && (f == null || !f.rule().allows(true))) {
            rt.message(p, "Seuls les Chasseurs de dragon savent se servir de cette selle.");
            return InteractionResult.FAIL;
        }
        if (!DragonBridge.tameBod(target, p)) {
            rt.message(p, "Le dragon se dérobe… La selle n'a pas pu être posée (rien n'a été consommé).");
            return InteractionResult.FAIL;
        }
        DragonBridge.markHunter(target, true);
        if (!p.getAbilities().instabuild) stack.shrink(1);
        rt.bonds().sync(target);
        String name = target.hasCustomName() ? target.getCustomName().getString() : DragonBridge.info(target).variantLabel();
        rt.message(p, "Vous avez dompté " + name + " avec la Selle du Chasseur. Il vous obéit désormais.");
        if (p.level() instanceof ServerLevel sl)
            sl.playSound(null, target.blockPosition(), net.minecraft.sounds.SoundEvents.HORSE_SADDLE, net.minecraft.sounds.SoundSource.PLAYERS, 1.0f, 0.7f);
        return InteractionResult.SUCCESS;
    }

    private static final java.util.Set<Entity> BOD_LOADED = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /**
     * Filet de securite (toutes les 2 s) : Book of Dragons peut apprivoiser par un geste qui ne passe pas par les evenements.
     * Un dragon apprivoise par quelqu'un qui n'en a pas le droit redevient sauvage.
     */
    static void tickBod(FactionRuntime rt) {
        if (!Config.get(Config.BOD_WILD_LOCK)) return;
        for (Entity d : new java.util.ArrayList<>(BOD_LOADED)) {
            if (!d.isAlive() || d.isRemoved()) { BOD_LOADED.remove(d); continue; }
            if (Primordial.of(d) != null) continue;
            DragonBridge.Info info = DragonBridge.info(d);
            if (!info.tamed() || info.owner() == null) continue;
            ServerPlayer owner = rt.server().getPlayerList().getPlayer(info.owner());
            if (owner == null) continue;
            String deny = rt.bonds().denyReason(owner, info);
            if (deny == null) {
                if (rt.service().dragon(d.getUUID()) == null) rt.bonds().sync(d); // nouveau dragon : il apparait dans /dragon
                continue;
            }
            DragonBridge.untameBod(d);
            rt.message(owner, "Ce dragon refuse de vous suivre et retourne à l'état sauvage. " + deny);
            rt.bonds().sync(d);
        }
    }

    // ------------------------------------------------------------------ Ice and Fire : plus de dragons

    /**
     * Retire tous les dragons Ice and Fire (et leurs oeufs eclos) actuellement charges, sauf les primordiaux.
     * Ceux des zones non chargees sont retires des que leur chunk se charge (voir onJoin).
     * @return nombre d'entites retirees
     */
    public static int purgeIceAndFire(FactionRuntime rt) {
        int n = 0;
        for (ServerLevel level : rt.server().getAllLevels()) {
            java.util.List<Entity> found = new java.util.ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e == null || e.isRemoved()) continue;
                if ("iceandfire:dragon_egg".equals(DragonBridge.typeId(e))
                        || DragonBridge.isIceAndFire(e) && Primordial.of(e) == null) found.add(e);
            }
            for (Entity e : found) {
                e.ejectPassengers();
                e.stopRiding();
                rt.service().forgetDragon(e.getUUID());
                e.discard();
                n++;
            }
        }
        return n;
    }

    static void tickIceAndFire(FactionRuntime rt) {
        if (Config.get(Config.IAF_DRAGONS)) return;
        int n = purgeIceAndFire(rt);
        if (n > 0) fr.citizen.factions.CitizenFactions.LOGGER.info("Citizen Factions : {} dragon(s) Ice and Fire retiré(s).", n);
    }

    // ------------------------------------------------------------------ filet de securite : la monte elle-meme

    public static void onMount(EntityMountEvent e) {
        if (!e.isMounting() || e.getLevel().isClientSide()) return;
        FactionRuntime rt = FactionRuntime.current();
        if (rt == null) return;
        Entity mounting = e.getEntityMounting(), mounted = e.getEntityBeingMounted();
        ServerPlayer p;
        Entity dragon;
        if (mounting instanceof ServerPlayer sp && DragonBridge.isDragon(mounted)) { p = sp; dragon = mounted; }
        else if (mounted instanceof ServerPlayer sp && DragonBridge.isDragon(mounting)) { p = sp; dragon = mounting; } // petit dragon sur l'epaule
        else return;
        String deny = DragonDowned.isDowned(dragon) ? "Ce dragon est à terre : sauvez-le d'abord." : rt.bonds().denyReason(p, DragonBridge.info(dragon));
        if (deny == null) return;
        e.setCanceled(true);
        rt.message(p, deny);
        resync(dragon);
        resync(p);
    }

    /** Ice and Fire previent les clients d'une monte avant qu'elle soit validee : on renvoie l'etat reel. */
    private static void resync(Entity e) {
        if (e.level() instanceof ServerLevel sl) {
            sl.getServer().execute(() -> sl.getChunkSource().broadcastAndSend(e, new ClientboundSetPassengersPacket(e)));
        }
    }

    // ------------------------------------------------------------------ oeufs

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        if (e.getEntity() instanceof ServerPlayer p && eggDenied(p, e.getItemStack())) e.setCanceled(true);
    }

    public static void onRightClickItem(PlayerInteractEvent.RightClickItem e) {
        if (e.getEntity() instanceof ServerPlayer p && eggDenied(p, e.getItemStack())) {
            e.setCancellationResult(InteractionResult.FAIL);
            e.setCanceled(true);
        }
    }

    private static boolean eggDenied(ServerPlayer p, ItemStack stack) {
        if (!DragonBridge.isEgg(stack)) return false;
        FactionRuntime rt = FactionRuntime.current();
        if (rt != null && !Config.get(Config.IAF_DRAGONS)) {
            rt.message(p, "Les dragons d'Ice and Fire n'existent plus dans ce royaume : cet œuf ne peut pas éclore.");
            return true;
        }
        if (!Config.get(Config.BLOCK_EGGS)) return false;
        if (rt == null || Config.get(Config.ADMIN_BYPASS) && Admins.is(p)) return false;
        Faction f = rt.service().factionOf(p.getUUID());
        if (f == null) {
            rt.message(p, "Vous n'appartenez à aucune faction : vous ne pouvez pas faire éclore de dragon.");
            return true;
        }
        boolean corrupted = DragonBridge.isCorruptedEgg(stack);
        if (!f.rule().allows(corrupted)) {
            rt.message(p, corrupted ? "Votre faction ne peut pas élever de dragon corrompu."
                    : "Votre faction ne peut élever que des dragons corrompus (Noir, Gris, Cuivre).");
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ cycle de vie des dragons

    public static void onJoin(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide()) return;
        if (!Config.get(Config.IAF_DRAGONS) && "iceandfire:dragon_egg".equals(DragonBridge.typeId(e.getEntity()))) {
            e.setCanceled(true); // plus aucun dragon Ice and Fire ne peut eclore
            return;
        }
        if (!DragonBridge.isDragon(e.getEntity())) return;
        FactionRuntime rt = FactionRuntime.current();
        if (rt == null) return;
        Entity d = e.getEntity();
        if (rt.service().consumeDeleted(d.getUUID())) { e.setCanceled(true); return; } // supprime par un admin
        Primordial.onLoaded(d);
        if (!Config.get(Config.IAF_DRAGONS) && DragonBridge.isIceAndFire(d) && Primordial.of(d) == null) {
            // Ice and Fire ne sert plus que pour ses armures : ses dragons disparaissent (sauf les primordiaux)
            rt.service().forgetDragon(d.getUUID());
            e.setCanceled(true);
            return;
        }
        if (DragonBridge.isBod(d)) BOD_LOADED.add(d);
        BondSystem.applyPending(d);
        boolean known = rt.service().dragon(d.getUUID()) != null;
        boolean tamed = DragonBridge.info(d).tamed();
        // on ne suit que les dragons apprivoises ou deja lies : les dragons sauvages ne sont pas enregistres
        if (known || tamed || !BondSystem.readBonds(d).isEmpty()) rt.bonds().sync(d);
    }

    public static void onLeave(EntityLeaveLevelEvent e) {
        if (!e.getLevel().isClientSide() && DragonBridge.isDragon(e.getEntity())) {
            Primordial.forget(e.getEntity());
            BOD_LOADED.remove(e.getEntity());
        }
    }

    public static void onStartTracking(PlayerEvent.StartTracking e) {
        if (e.getEntity() instanceof ServerPlayer p && DragonBridge.isDragon(e.getTarget())) Primordial.sendTo(p, e.getTarget());
    }

    /** Souffle d'un primordial : degats multiplies et cible embrasee (la morsure est deja doublee par l'attribut d'attaque). */
    public static void onIncomingDamage(LivingIncomingDamageEvent e) {
        if (e.getEntity().level().isClientSide()) return;
        Entity src = e.getSource().getEntity();
        if (src == null || Primordial.of(src) == null || src == e.getEntity()) return;
        if (e.getSource().is(DamageTypes.MOB_ATTACK)) return;
        e.setAmount(e.getAmount() * Config.get(Config.PRIMORDIAL_DAMAGE).floatValue());
        int burn = Config.get(Config.PRIMORDIAL_BURN_SECONDS);
        if (burn > 0) e.getEntity().igniteForSeconds(burn);
    }

    public static void onDeath(LivingDeathEvent e) {
        if (e.getEntity().level().isClientSide() || !DragonBridge.isDragon(e.getEntity())) return;
        Primordial.forget(e.getEntity());
        FactionRuntime rt = FactionRuntime.current();
        if (rt != null) rt.service().forgetDragon(e.getEntity().getUUID());
    }
}
