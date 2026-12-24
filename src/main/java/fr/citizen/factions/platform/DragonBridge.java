package fr.citizen.factions.platform;

import fr.citizen.factions.CitizenFactions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Integration Ice and Fire SANS dependance de compilation : un dragon est reconnu par son TYPE D'ENTITE
 * (iceandfire:fire_dragon...) et sa couleur par la VARIANTE INTERNE de l'entite (getVariant(), ou la donnee
 * sauvegardee "Variant"), jamais par le nom affiche. Les dragons d'Ice and Fire etendent TamableAnimal (vanilla),
 * ce qui donne directement proprietaire et apprivoisement.
 */
public final class DragonBridge {
    public record Info(Entity entity, String typeId, String species, int variant, String variantLabel, boolean corrupted, int stage,
                       boolean tamed, UUID owner) { }

    private static final ConcurrentHashMap<Class<?>, Method> VARIANT = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Method> STAGE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Method> PARENT = new ConcurrentHashMap<>();
    private static final Method NONE;
    static {
        try { NONE = Object.class.getMethod("hashCode"); } catch (NoSuchMethodException e) { throw new IllegalStateException(e); }
    }

    private DragonBridge() { }

    public static String typeId(Entity e) {
        ResourceLocation k = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
        return k == null ? "" : k.toString();
    }

    public static boolean isDragon(Entity e) {
        if (e == null) return false;
        if (isBod(e)) return true;
        String id = typeId(e);
        for (String t : Config.get(Config.DRAGON_TYPES)) if (t.equalsIgnoreCase(id)) return true;
        return false;
    }

    /** Les dragons Ice and Fire ont plusieurs hitbox (parties) : on remonte a l'entite principale. */
    public static Entity root(Entity e) {
        if (e == null || isDragon(e)) return e;
        Method m = PARENT.computeIfAbsent(e.getClass(), c -> find(c, "getParent"));
        if (m == NONE) return e;
        try {
            Object o = m.invoke(e);
            return o instanceof Entity parent ? parent : e;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return e;
        }
    }

    public static Info info(Entity e) {
        if (isBod(e)) return bodInfo(e);
        String type = typeId(e);
        String species = species(type);
        int variant = variant(e);
        boolean corrupted = false;
        for (String c : Config.get(Config.CORRUPTED)) {
            int i = c.lastIndexOf('#');
            if (i <= 0) continue;
            if (c.substring(0, i).equalsIgnoreCase(type)) {
                try { if (Integer.parseInt(c.substring(i + 1).strip()) == variant) corrupted = true; }
                catch (NumberFormatException ignored) { }
            }
        }
        int stage = intCall(e, STAGE, "getDragonStage", 0);
        UUID owner = null;
        boolean tamed = false;
        if (e instanceof TamableAnimal t) { tamed = t.isTame(); owner = t.getOwnerUUID(); }
        return new Info(e, type, species, variant, label(species, variant), corrupted, stage, tamed, owner);
    }

    private static String species(String typeId) {
        String path = typeId.contains(":") ? typeId.substring(typeId.indexOf(':') + 1) : typeId;
        if (path.contains("fire")) return "fire";
        if (path.contains("ice")) return "ice";
        if (path.contains("lightning")) return "lightning";
        return path;
    }

    private static int variant(Entity e) {
        int v = intCall(e, VARIANT, "getVariant", Integer.MIN_VALUE);
        if (v != Integer.MIN_VALUE) return v;
        try {
            CompoundTag tag = e.saveWithoutId(new CompoundTag());
            return tag.getInt("Variant");
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    private static int intCall(Entity e, ConcurrentHashMap<Class<?>, Method> cache, String name, int def) {
        Method m = cache.computeIfAbsent(e.getClass(), c -> find(c, name));
        if (m == NONE) return def;
        try {
            Object o = m.invoke(e);
            return o instanceof Number n ? n.intValue() : def;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return def;
        }
    }

    private static Method find(Class<?> c, String name) {
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            Method m;
            try {
                m = k.getDeclaredMethod(name);
            } catch (NoSuchMethodException | RuntimeException ignored) {
                continue;
            }
            if (m.getParameterCount() != 0) continue;
            try { m.setAccessible(true); }
            catch (RuntimeException ex) { CitizenFactions.LOGGER.debug("Méthode {} non rendue accessible sur {}", name, k.getName()); }
            return m;
        }
        return NONE;
    }

    public static String label(String species, int v) {
        String[] names = switch (species) {
            case "fire" -> new String[]{"Rouge", "Vert", "Bronze", "Gris"};
            case "ice" -> new String[]{"Bleu", "Blanc", "Saphir", "Argent"};
            case "lightning" -> new String[]{"Électrique", "Améthyste", "Cuivre", "Noir"};
            default -> new String[0];
        };
        return v >= 0 && v < names.length ? names[v] : "variante " + v;
    }

    // ------------------------------------------------------------------ Book of Dragons

    private static final String BOD_BASE = "net.magister.bookofdragons.entity.base.dragon.DragonBase";
    private static final ConcurrentHashMap<Class<?>, Boolean> BOD = new ConcurrentHashMap<>();
    /** Marque posee sur un dragon dompte avec la Selle du Chasseur : il compte comme dragon de Chasseur. */
    static final String HUNTER_KEY = "chasseur";

    /** Dragon du mod Book of Dragons : reconnu par sa classe (toutes heritent de DragonBase), pas par son nom. */
    public static boolean isBod(Entity e) {
        if (e == null) return false;
        return BOD.computeIfAbsent(e.getClass(), c -> {
            for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass())
                if (k.getName().equals(BOD_BASE)) return true;
            return false;
        });
    }

    /** Dragon Ice and Fire (et non Book of Dragons). */
    public static boolean isIceAndFire(Entity e) {
        return e != null && !isBod(e) && typeId(e).startsWith("iceandfire:") && isDragon(e);
    }

    public static boolean hunterMarked(Entity e) {
        return e.getPersistentData().getCompound(BondSystem.NBT_ROOT).getBoolean(HUNTER_KEY);
    }

    static void markHunter(Entity e, boolean on) {
        CompoundTag root = e.getPersistentData().getCompound(BondSystem.NBT_ROOT);
        if (on) root.putBoolean(HUNTER_KEY, true); else root.remove(HUNTER_KEY);
        e.getPersistentData().put(BondSystem.NBT_ROOT, root);
    }

    private static Info bodInfo(Entity e) {
        String type = typeId(e);
        String path = type.contains(":") ? type.substring(type.indexOf(':') + 1) : type;
        boolean hunter = hunterMarked(e);
        UUID owner = null;
        boolean tamed;
        if (e instanceof TamableAnimal t) { tamed = t.isTame(); owner = t.getOwnerUUID(); }
        else {
            if (e instanceof OwnableEntity o) owner = o.getOwnerUUID();
            Object r = call(e, "isTame", new Class<?>[0]);
            tamed = r instanceof Boolean b ? b : owner != null;
        }
        int stage = e instanceof LivingEntity l && l.isBaby() ? 1 : 3;
        String label = bodLabel(path) + (hunter ? " (Chasseur)" : "");
        return new Info(e, type, "bod", 0, label, hunter, stage, tamed, owner);
    }

    public static String bodLabel(String path) {
        return switch (path) {
            case "nightfury" -> "Furie Nocturne";
            case "deadlynadder" -> "Vipère Mortelle";
            case "gronckle" -> "Gronk";
            case "hideous_zippleback" -> "Braguettaure";
            case "monstrousnightmare" -> "Cauchemar Monstrueux";
            case "skrill" -> "Skrill";
            case "speed_stinger" -> "Dard Rapide";
            case "terrible_terror" -> "Terreur Terrible";
            case "whispering_death" -> "Mort Murmurante";
            case "hobgobbler" -> "Hobgobbler";
            default -> path.replace('_', ' ');
        };
    }

    /**
     * Apprivoise instantanement un dragon Book of Dragons (comme le baton de test du mod) :
     * stade de confiance maximal, adoption, lien du mod au maximum, selle posee.
     * @return true si le dragon appartient bien au joueur ensuite
     */
    static boolean tameBod(Entity dragon, ServerPlayer p) {
        UUID id = p.getUUID();
        Object mind = call(dragon, "faunaMind", new Class<?>[0]);
        boolean staged = false;
        if (mind != null) {
            Object know = call(mind, "knowledge", new Class<?>[0]);
            Object social = know == null ? null : call(know, "social", new Class<?>[0]);
            if (social != null) call(social, "stage", new Class<?>[]{UUID.class, float.class}, id, 1.0f);
            Object rideable = call(dragon, "rideable", new Class<?>[0]);
            try {
                Class<?> courtship = Class.forName("net.magister.liberanimalium.fauna.know.Courtship", false, dragon.getClass().getClassLoader());
                Object len = courtship.getMethod("length", boolean.class).invoke(null, Boolean.TRUE.equals(rideable));
                Object r = call(mind, "forceStage", new Class<?>[]{UUID.class, int.class}, id, len);
                staged = Boolean.TRUE.equals(r);
            } catch (ReflectiveOperationException | RuntimeException ex) {
                CitizenFactions.LOGGER.debug("Book of Dragons : étape de confiance impossible : {}", ex.toString());
            }
        }
        if (!staged) call(dragon, "adopt", new Class<?>[]{UUID.class}, id);
        call(dragon, "setBond", new Class<?>[]{UUID.class, int.class}, id, 1000);
        Info after = bodInfo(dragon);
        if (!after.tamed() || !id.equals(after.owner())) {
            // dernier recours : proprietaire pose directement
            call(dragon, "setOwnerUUID", new Class<?>[]{UUID.class}, id);
            if (dragon instanceof TamableAnimal t) t.setTame(true, true);
            after = bodInfo(dragon);
        }
        saddle(dragon);
        return id.equals(after.owner());
    }

    private static void saddle(Entity dragon) {
        try {
            Object inv = call(dragon, "getInventory", new Class<?>[0]);
            if (inv instanceof SimpleContainer c && c.getContainerSize() > 0 && c.getItem(0).isEmpty()) {
                c.setItem(0, new ItemStack(Items.SADDLE));
                Object reg = dragon.getClass().getField("componentRegistry").get(dragon);
                Class<?> invComp = Class.forName("net.magister.bookofdragons.entity.component.InventoryComponent", false, dragon.getClass().getClassLoader());
                Object comp = call(reg, "get", new Class<?>[]{Class.class}, invComp);
                if (comp != null) call(comp, "updateEquipment", new Class<?>[0]);
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            CitizenFactions.LOGGER.debug("Book of Dragons : selle non posée : {}", ex.toString());
        }
    }

    /** Rend sauvage un dragon Book of Dragons (le lien Citizen est conserve). */
    static void untameBod(Entity dragon) {
        if (dragon instanceof TamableAnimal t) { t.setTame(false, true); t.setOwnerUUID(null); }
        else call(dragon, "setOwnerUUID", new Class<?>[]{UUID.class}, (Object) null);
        markHunter(dragon, false);
    }

    /** Appel de methode publique (heritee comprise) par reflexion ; null si absente ou en erreur. */
    private static Object call(Object target, String name, Class<?>[] types, Object... args) {
        if (target == null) return null;
        try {
            Method m = target.getClass().getMethod(name, types);
            return m.invoke(target, args);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ oeufs

    public static boolean isEgg(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String id = itemId(stack);
        for (String p : Config.get(Config.EGG_PREFIXES)) if (id.startsWith(p.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    public static boolean isCorruptedEgg(ItemStack stack) {
        String id = itemId(stack);
        List<? extends String> l = Config.get(Config.CORRUPTED_EGGS);
        for (String s : l) if (s.equalsIgnoreCase(id)) return true;
        return false;
    }

    private static String itemId(ItemStack stack) {
        ResourceLocation k = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return k == null ? "" : k.toString().toLowerCase(Locale.ROOT);
    }
}
