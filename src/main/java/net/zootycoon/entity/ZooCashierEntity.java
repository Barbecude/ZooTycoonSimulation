package net.zootycoon.entity;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.zootycoon.claim.ZooClaim;
import net.zootycoon.claim.ZooClaimManager;
import net.zootycoon.economy.ZooEconomyManager;
import net.zootycoon.network.ZooNetworkPayloads;

import java.util.*;

public class ZooCashierEntity extends PathfinderMob {

    public static final int STOCK_SLOTS = 5;

    private static final String[] CASHIER_NAMES = new String[]{
            "Alina", "Amanda", "Anisa", "Arum", "Astrid", "Aulia", "Belinda", "Bianca", "Celine", "Clarissa",
            "Dahlia", "Danica", "Dea", "Delia", "Dian", "Elisa", "Elvira", "Erina", "Evelyn", "Farah",
            "Fiona", "Florentia", "Friska", "Galuh", "Giselle", "Hana", "Helena", "Intan", "Irene", "Irma",
            "Jessica", "Julia", "Kamila", "Karina", "Kartika", "Keisha", "Kirana", "Laila", "Larissa", "Laura",
            "Lestari", "Lidya", "Mawar", "Meisya", "Mila", "Monica", "Mutia", "Nadia", "Nadira", "Naomi",
            "Natasha", "Nayla", "Niken", "Novi", "Olivia", "Pamela", "Patricia", "Priska", "Puspita", "Rania",
            "Regina", "Renata", "Riska", "Rosa", "Rosita", "Sabrina", "Salma", "Sandra", "Sekar", "Selvi",
            "Shinta", "Silvia", "Sofia", "Sonya", "Syifa", "Tania", "Tari", "Tessa", "Thalia", "Triana",
            "Vania", "Vivi", "Widya", "Winda", "Yasmin", "Yolanda", "Yulia", "Zakia", "Zelda", "Zoya"
    };

    private static final EntityDataAccessor<String> CASHIER_ROLE =
            SynchedEntityData.defineId(ZooCashierEntity.class, EntityDataSerializers.STRING);

    private static final EntityDataAccessor<Boolean> OUT_OF_STOCK =
            SynchedEntityData.defineId(ZooCashierEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Integer> FACING_DIR =
            SynchedEntityData.defineId(ZooCashierEntity.class, EntityDataSerializers.INT);

    private final SimpleContainer stockInventory = new SimpleContainer(STOCK_SLOTS) {
        @Override
        public int getMaxStackSize() {
            return 64;
        }

        @Override
        public int getMaxStackSize(ItemStack stack) {
            return 64;
        }
    };
    private final List<UUID> customerQueue = new ArrayList<>();
    private int serveCooldown = 0;
    private int fomoCooldown = 0;
    private UUID servingCustomerUuid = null;
    private int serviceTicks = 0;
    private int totalSalesCount = 0;
    private UUID ownerUuid = null;
    private UUID callTargetUuid = null;
    private int callTicks = 0;
    private long lastVisitorSpawnTick = -1L;
    private static long lastTicketToastTick = 0L;

    public ZooCashierEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.setPersistenceRequired();
        if (!level.isClientSide()) {
            String initialName = CASHIER_NAMES[this.random.nextInt(CASHIER_NAMES.length)];
            this.setCustomName(Component.literal(initialName));
            this.setCustomNameVisible(false);
            this.addTag("zootycoon_staff");
            this.addTag("zootycoon_cashier");
        }
    }

    /** Picks a cashier name from {@link #CASHIER_NAMES} not currently used by another cashier. */
    public void assignUniqueName(ServerLevel sLevel) {
        Set<String> used = new HashSet<>();
        if (sLevel != null && sLevel.getServer() != null) {
            for (ServerLevel lvl : sLevel.getServer().getAllLevels()) {
                for (Entity e : lvl.getAllEntities()) {
                    if (e != this && e instanceof ZooCashierEntity other && other.getCustomName() != null) {
                        used.add(other.getCustomName().getString());
                    }
                }
            }
        }
        List<String> free = new ArrayList<>();
        for (String n : CASHIER_NAMES) {
            if (!used.contains(n)) free.add(n);
        }
        String chosen = free.isEmpty()
                ? CASHIER_NAMES[this.random.nextInt(CASHIER_NAMES.length)]
                : free.get(this.random.nextInt(free.size()));
        this.setCustomName(Component.literal(chosen));
        this.setCustomNameVisible(false);
    }

    private static boolean isLegacyGenericName(String name) {
        return name == null || name.isBlank()
                || "Kasir Kebun Binatang".equals(name)
                || "Kasir Stand Burger".equals(name)
                || "Kasir Stand Minuman".equals(name)
                || "Kasir Stand Es Krim".equals(name)
                || "Kasir Loket Tiket".equals(name)
                || "Kasir Zoo".equals(name);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(CASHIER_ROLE, "UNASSIGNED");
        builder.define(OUT_OF_STOCK, false);
        builder.define(FACING_DIR, Direction.SOUTH.get2DDataValue());
    }

    public Direction getFacingDirection() {
        return Direction.from2DDataValue(Math.floorMod(this.entityData.get(FACING_DIR), 4));
    }

    public void setFacingDirection(Direction dir) {
        if (dir == null || dir.getAxis().isVertical()) {
            dir = Direction.SOUTH;
        }
        this.entityData.set(FACING_DIR, dir.get2DDataValue());
        float yaw = dir.toYRot();
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
        this.yHeadRot = yaw;
        this.yHeadRotO = yaw;
    }

    public void rotateClockwise() {
        setFacingDirection(getFacingDirection().getClockWise());
    }

    public int enqueueOrGetIndex(UUID visitorUuid) {
        if (visitorUuid == null) return -1;
        int idx = customerQueue.indexOf(visitorUuid);
        if (idx == -1) {
            customerQueue.add(visitorUuid);
            idx = customerQueue.size() - 1;
            if (customerQueue.size() == 1 && fomoCooldown <= 0) {
                tryTriggerFomoEffect(visitorUuid);
            }
        }
        return idx;
    }

    private void tryTriggerFomoEffect(UUID triggerVisitorUuid) {
        if (this.level().isClientSide()) return;
        if (!isRoleAssigned() || isOutOfStock()) return;

        // 25% chance as specified
        if (this.random.nextFloat() >= 0.25f) {
            return;
        }

        // Set cooldown on cashier (1200 ticks = 60s) to prevent cascading loops
        this.fomoCooldown = 1200;

        String role = getCashierRole();
        List<ZooVisitorEntity> candidates = new java.util.ArrayList<>();
        if (this.level() instanceof ServerLevel sLevel) {
            for (Entity entity : sLevel.getAllEntities()) {
                if (entity instanceof ZooVisitorEntity v && v.isAlive()) {
                    if (!v.getUUID().equals(triggerVisitorUuid)
                            && !v.isTimeToLeave()
                            && !v.isLeaving()
                            && !v.isFomoTarget()
                            && !customerQueue.contains(v.getUUID())
                            && !v.needsToilet()
                            && !v.isConsuming()
                            && v.getGuidingPlayerUuid() == null
                            && ("TICKET".equalsIgnoreCase(role)
                                ? !v.getTags().contains("ticket_purchased")
                                : (v.getTags().contains("ticket_purchased") && (
                                    ("BURGER".equalsIgnoreCase(role) && v.canEat()) ||
                                    ("ICE_CREAM".equalsIgnoreCase(role) && v.canEat()) ||
                                    ("DRINK".equalsIgnoreCase(role) && v.canDrink())
                                  )))) {
                        candidates.add(v);
                    }
                }
            }
        }

        if (candidates.isEmpty()) return;

        java.util.Collections.shuffle(candidates);
        int take = Math.min(4, candidates.size());
        for (int i = 0; i < take; i++) {
            candidates.get(i).triggerFomoForCashier(this);
        }
    }

    public void removeFromQueue(UUID visitorUuid) {
        if (visitorUuid != null) {
            customerQueue.remove(visitorUuid);
        }
    }

    public boolean isInQueue(UUID visitorUuid) {
        return visitorUuid != null && customerQueue.contains(visitorUuid);
    }

    public int getQueueSize() {
        return customerQueue.size();
    }

    public long getLastVisitorSpawnTick() {
        return lastVisitorSpawnTick;
    }

    public void setLastVisitorSpawnTick(long tick) {
        this.lastVisitorSpawnTick = tick;
    }

    /**
     * Queue index 0 is 2 blocks in front of the cashier's face.
     * Queue index k (k >= 1) is 2 + k blocks in front of the cashier's face (1 block behind visitor k - 1).
     */
    public BlockPos getQueueSlotPos(int queueIndex) {
        Direction facing = getFacingDirection();
        int dist = 2 + Math.max(0, queueIndex);
        BlockPos raw = this.blockPosition().relative(facing, dist);
        for (int dy : new int[]{0, -1, 1, -2, 2}) {
            BlockPos p = raw.offset(0, dy, 0);
            if (!this.level().getBlockState(p.below()).isAir()
                    && this.level().getBlockState(p).getCollisionShape(this.level(), p).isEmpty()) {
                return p;
            }
        }
        return raw;
    }

    public Vec3 getQueueSlotVec(int queueIndex) {
        BlockPos p = getQueueSlotPos(queueIndex);
        return new Vec3(p.getX() + 0.5D, p.getY(), p.getZ() + 0.5D);
    }

    public String getCashierRole() {
        return this.entityData.get(CASHIER_ROLE);
    }

    public boolean isRoleAssigned() {
        String role = getCashierRole();
        return role != null && !role.isEmpty() && !"UNASSIGNED".equalsIgnoreCase(role);
    }

    public boolean tryAssignRole(String role) {
        if (isRoleAssigned()) {
            return false;
        }
        setCashierRole(role);
        return true;
    }

    public void setCashierRole(String role) {
        this.entityData.set(CASHIER_ROLE, role);
        String currentName = this.hasCustomName() && this.getCustomName() != null
                ? this.getCustomName().getString()
                : "";
        if (isLegacyGenericName(currentName)) {
            if (this.level() instanceof ServerLevel sLevel) {
                assignUniqueName(sLevel);
            } else {
                this.setCustomName(Component.literal(CASHIER_NAMES[this.random.nextInt(CASHIER_NAMES.length)]));
            }
        }
        this.setCustomNameVisible(false);
        updateStockStatus();
    }

    public boolean isOutOfStock() {
        return this.entityData.get(OUT_OF_STOCK);
    }

    public SimpleContainer getStockInventory() {
        return this.stockInventory;
    }

    public int getTotalSalesCount() {
        return this.totalSalesCount;
    }

    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public void setOwnerUuid(UUID ownerUuid) {
        this.ownerUuid = ownerUuid;
    }

    public boolean isBeingCalled() {
        return callTargetUuid != null && callTicks > 0;
    }

    public void callToPlayer(ServerPlayer player) {
        this.teleportTo(player.getX() + 0.5D, player.getY(), player.getZ() + 0.5D);
        this.setFacingDirection(player.getDirection().getOpposite());
        // The teleport is instant, so the cashier has already arrived and is no longer being called
        this.callTargetUuid = null;
        this.callTicks = 0;
    }

    public List<ItemStack> getStockItemsList() {
        List<ItemStack> list = new ArrayList<>(STOCK_SLOTS);
        for (int i = 0; i < STOCK_SLOTS; i++) {
            list.add(this.stockInventory.getItem(i).copy());
        }
        return list;
    }

    public int getTotalStockCount() {
        String role = getCashierRole();
        int total = 0;
        for (int i = 0; i < STOCK_SLOTS; i++) {
            ItemStack stack = this.stockInventory.getItem(i);
            if (!stack.isEmpty() && isValidItemForRole(role, stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    public static boolean canMergeStock(ItemStack a, ItemStack b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        if (a.getItem() != b.getItem()) return false;
        return ItemStack.isSameItemSameComponents(a, b) || a.getItem() == b.getItem();
    }

    public void consolidateStock() {
        int maxStack = this.stockInventory.getMaxStackSize();
        for (int i = 0; i < STOCK_SLOTS; i++) {
            ItemStack base = this.stockInventory.getItem(i);
            if (base.isEmpty()) continue;
            for (int j = i + 1; j < STOCK_SLOTS; j++) {
                ItemStack other = this.stockInventory.getItem(j);
                if (!other.isEmpty() && canMergeStock(base, other)) {
                    int space = maxStack - base.getCount();
                    if (space > 0) {
                        int move = Math.min(space, other.getCount());
                        base.grow(move);
                        other.shrink(move);
                        if (other.isEmpty()) {
                            this.stockInventory.setItem(j, ItemStack.EMPTY);
                        }
                    }
                }
            }
        }
    }

    public void updateStockStatus() {
        if (this.level().isClientSide()) return;
        consolidateStock();
        String role = getCashierRole();
        if ("TICKET".equalsIgnoreCase(role)) {
            this.entityData.set(OUT_OF_STOCK, false);
            this.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.PAPER));
            return;
        }
        if ("BURGER".equalsIgnoreCase(role) || "DRINK".equalsIgnoreCase(role) || "ICE_CREAM".equalsIgnoreCase(role)) {
            ItemStack firstValid = ItemStack.EMPTY;
            for (int i = 0; i < STOCK_SLOTS; i++) {
                ItemStack st = this.stockInventory.getItem(i);
                if (!st.isEmpty() && isValidItemForRole(role, st)) {
                    firstValid = st;
                    break;
                }
            }
            if (!firstValid.isEmpty()) {
                this.entityData.set(OUT_OF_STOCK, false);
                this.setItemSlot(EquipmentSlot.MAINHAND, firstValid.copyWithCount(1));
            } else {
                this.entityData.set(OUT_OF_STOCK, true);
                this.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
            return;
        }
        this.entityData.set(OUT_OF_STOCK, false);
        this.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
    }

    public static boolean isValidItemForRole(String role, ItemStack stack) {
        if (stack == null || stack.isEmpty() || role == null) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return false;
        String namespace = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);

        // Never sell block items
        if (stack.getItem() instanceof net.minecraft.world.item.BlockItem) {
            return false;
        }

        // Concession stands ONLY sell edible foods/drinks
        if (!stack.has(DataComponents.FOOD)) {
            return false;
        }

        // Never sell iron/gold nuggets, raw metal materials, or empty containers
        if (path.contains("iron_nugget") || path.contains("gold_nugget") || path.equals("nugget")) {
            return false;
        }
        if (path.contains("fries_bowl") || path.equals("fries_bowl")) {
            return false;
        }
        // User rule: "jangan jual kentang goreng selain frienh fries"
        if (path.contains("fries") && !path.contains("french_fries")) {
            return false;
        }

        // Croptopia rule: only juice from croptopia is accepted (for DRINK) or ice cream (for ICE_CREAM); reject all other croptopia items
        if ("croptopia".equals(namespace)) {
            if ("ICE_CREAM".equalsIgnoreCase(role)) {
                return path.contains("ice_cream");
            }
            if ("DRINK".equalsIgnoreCase(role)) {
                return path.endsWith("_juice") && !path.contains("ice_cream");
            }
            if ("BURGER".equalsIgnoreCase(role)) {
                return path.contains("hamburger") || path.contains("tofuburger") || path.contains("sandwich");
            }
            return false;
        }

        if ("ICE_CREAM".equalsIgnoreCase(role)) {
            if (path.contains("ice_cream")) {
                return true;
            }
            return stack.getTags().anyMatch(t -> t.location().getPath().toLowerCase(Locale.ROOT).contains("ice_cream"));
        }

        // Ice cream can ONLY be sold by ICE_CREAM cashier
        if (path.contains("ice_cream")) {
            return false;
        }

        if ("BURGER".equalsIgnoreCase(role)) {
            // Must not be a drink item
            if (stack.getUseAnimation() == UseAnim.DRINK) {
                return false;
            }
            // Nuggets must strictly be chicken/meat/tofu nuggets (never metal nuggets)
            if (path.contains("nugget") && !path.contains("chicken") && !path.contains("meat") && !path.contains("tofu")) {
                return false;
            }
            if (path.contains("burger") || path.contains("sandwich") || path.contains("wrap")
                    || path.contains("french_fries")
                    || path.contains("chicken_nugget")
                    || path.contains("croque") || path.contains("fried_onions")) {
                return true;
            }
            return stack.getTags().anyMatch(t -> t.location().getPath().toLowerCase(Locale.ROOT).contains("burger"));
        }

        if ("DRINK".equalsIgnoreCase(role)) {
            if (path.contains("oil") || (path.contains("sauce") && !path.contains("apple_sauce")) || path.contains("molasses")
                    || path.contains("vinegar") || path.contains("bucket") || path.contains("dough")
                    || path.contains("potion") || path.contains("ominous") || path.contains("spawn_egg")
                    || path.equals("water_bottle") || path.equals("milk_bottle") || path.contains("bottle_of")
                    || path.contains("steamed") || path.contains("steak") || path.contains("stew")
                    || path.contains("soup") || path.contains("broth") || path.contains("curry")
                    || path.contains("leaves") || path.contains("seed") || path.contains("beans")
                    || path.contains("powder") || path.contains("cup") || path.contains("sandwich")
                    || path.contains("burger") || path.contains("pie") || path.contains("cake")
                    || path.contains("honey_bottle") || path.contains("honey") || path.contains("saguaro")) {
                return false;
            }
            if (path.contains("apple_sauce")) {
                return true;
            }
            String[] tokens = path.split("_");
            for (String token : tokens) {
                if (token.equals("juice") || token.equals("smoothie") || token.equals("tea")
                        || token.equals("coffee") || token.equals("latte") || token.equals("soda")
                        || token.equals("lemonade") || token.equals("limeade") || token.equals("horchata")
                        || token.equals("cider") || token.equals("cocoa") || token.equals("milkshake")
                        || token.equals("wine") || token.equals("beer") || token.equals("mead")) {
                    return true;
                }
            }
            if (stack.getUseAnimation() == UseAnim.DRINK) {
                return true;
            }
            return false;
        }

        return false;
    }

    public static boolean isPlushieItem(Item item) {
        if (item == null) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        if (id == null) return false;
        String namespace = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if ("plushie_buddies".equals(namespace) && !path.contains("workbench")) {
            return true;
        }
        return path.contains("plushie");
    }

    public int getTicketPrice() {
        if (this.level() instanceof ServerLevel sLevel) {
            ZooClaimManager claimManager = ZooClaimManager.get(sLevel);
            var targetClaim = claimManager.getClaimAt(this.blockPosition());
            UUID ownerUuid = (targetClaim.isPresent() && targetClaim.get().getOwnerUuid() != null)
                    ? targetClaim.get().getOwnerUuid()
                    : null;
            if (ownerUuid != null) {
                return claimManager.getTicketPrice(ownerUuid);
            }
        }
        return 2;
    }

    private void maybeTriggerUnpaidCustomerComplaint(ServerLevel sLevel, ZooVisitorEntity customer) {
        if (customer == null) return;
        int delayTier = net.zootycoon.economy.ZooStaffManager.get(sLevel).getStaffDelayTier(this.getUUID());
        if (delayTier >= 2 && sLevel.random.nextFloat() < 0.45F) {
            customer.onServedByUnderpaidCashier(sLevel, this.ownerUuid, this.getCashierRole());
        }
    }

    public boolean isOnStrike() {
        if (this.level() instanceof ServerLevel sLevel) {
            if (this.ownerUuid == null) {
                ZooClaimManager claimManager = ZooClaimManager.get(sLevel);
                var targetClaim = claimManager.getClaimAt(this.blockPosition());
                if (targetClaim.isPresent() && targetClaim.get().getOwnerUuid() != null) {
                    this.ownerUuid = targetClaim.get().getOwnerUuid();
                }
            }
            if (this.ownerUuid != null) {
                return net.zootycoon.economy.ZooStaffManager.get(sLevel).isStaffEntityOnStrike(this.ownerUuid, this.getUUID());
            }
        }
        return false;
    }

    public static int getItemPrice(String role, ItemStack stack) {
        return net.zootycoon.economy.ZooEconomyEngine.getFoodDrinkPrice(role, stack);
    }

    /**
     * Randomly selects a non-empty valid slot among the 5 stock slots so visitors purchase varied items.
     */
    public ItemStack consumeOneStockItem() {
        String role = getCashierRole();
        List<Integer> validSlots = new ArrayList<>(STOCK_SLOTS);
        for (int i = 0; i < STOCK_SLOTS; i++) {
            ItemStack stack = this.stockInventory.getItem(i);
            if (!stack.isEmpty() && isValidItemForRole(role, stack)) {
                validSlots.add(i);
            }
        }
        if (validSlots.isEmpty()) {
            updateStockStatus();
            return ItemStack.EMPTY;
        }
        int chosenSlot = validSlots.get(this.random.nextInt(validSlots.size()));
        ItemStack stack = this.stockInventory.getItem(chosenSlot);
        ItemStack taken = stack.split(1);
        if (stack.isEmpty()) {
            this.stockInventory.setItem(chosenSlot, ItemStack.EMPTY);
        }
        updateStockStatus();
        return taken;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.24D)
                .add(Attributes.FOLLOW_RANGE, 24.0D);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
    }

    @Override
    public void aiStep() {
        super.aiStep();
        float yaw = getFacingDirection().toYRot();
        this.setYRot(yaw);
        this.yRotO = yaw;
        this.yBodyRot = yaw;
        this.yBodyRotO = yaw;
        this.yHeadRot = yaw;
        this.yHeadRotO = yaw;
        this.setXRot(0.0F);
    }

    private boolean isVisitorEligibleForRole(ZooVisitorEntity v, String role) {
        if (v == null || !v.isAlive() || v.isTimeToLeave() || v.isConsuming() || v.hasCashierCooldown()) {
            return false;
        }
        if (v.isFomoTarget() && v.getFomoCashier() == this) {
            return true;
        }
        return switch (role) {
            case "TICKET" -> !v.getTags().contains("ticket_purchased");
            case "BURGER", "ICE_CREAM" -> v.hasWatchedAnimal() && v.canEat() && (v.getHunger() >= 35 || v.getMood() == ZooVisitorEntity.VisitorMood.HUNGRY
                    || (v.getGuidedPlayerUuid() != null && v.getHunger() >= 15));
            case "DRINK" -> v.hasWatchedAnimal() && v.canDrink() && (v.getThirst() >= 25 || v.getMood() == ZooVisitorEntity.VisitorMood.THIRSTY
                    || (v.getGuidedPlayerUuid() != null && v.getThirst() >= 15));
            default -> false;
        };
    }

    private boolean isCustomerReadyAtFront(ZooVisitorEntity customer) {
        if (customer == null) return false;
        Vec3 slot0 = getQueueSlotVec(0);
        double distToSlot0Sq = customer.distanceToSqr(slot0.x, slot0.y, slot0.z);
        double distToCashierSq = customer.distanceToSqr(this);
        return distToSlot0Sq <= 4.0D || distToCashierSq <= 12.25D;
    }

    private ZooVisitorEntity resolveNextReadyCustomer(ServerLevel sLevel, String role) {
        // 1. Prune invalid entries from customerQueue
        Iterator<UUID> it = customerQueue.iterator();
        while (it.hasNext()) {
            UUID id = it.next();
            if (!(sLevel.getEntity(id) instanceof ZooVisitorEntity v)
                    || !isVisitorEligibleForRole(v, role)
                    || v.distanceToSqr(this) > 32.0D * 32.0D) {
                it.remove();
            }
        }

        // 2. Enqueue any nearby eligible visitors within 8 blocks who are not yet in queue
        List<ZooVisitorEntity> nearby = sLevel.getEntitiesOfClass(
                ZooVisitorEntity.class,
                this.getBoundingBox().inflate(8.0D, 3.0D, 8.0D),
                v -> isVisitorEligibleForRole(v, role)
        );
        for (ZooVisitorEntity v : nearby) {
            enqueueOrGetIndex(v.getUUID());
        }

        if (customerQueue.isEmpty()) {
            return null;
        }

        // 3. Check if index 0 is ready at the front
        UUID firstId = customerQueue.get(0);
        if (sLevel.getEntity(firstId) instanceof ZooVisitorEntity front && isCustomerReadyAtFront(front)) {
            return front;
        }

        // 4. If index 0 is not ready at the front, check if any other queued visitor is standing ready at the front
        for (UUID id : customerQueue) {
            if (sLevel.getEntity(id) instanceof ZooVisitorEntity v && isCustomerReadyAtFront(v)) {
                customerQueue.remove(id);
                customerQueue.add(0, id);
                return v;
            }
        }

        return null;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide()) return;
        if (callTicks > 0) {
            callTicks--;
            if (callTicks <= 0) callTargetUuid = null;
        }
        if (serveCooldown > 0) serveCooldown--;
        if (fomoCooldown > 0) fomoCooldown--;

        if (isOnStrike()) {
            if (this.tickCount % 60 == 0 && this.level() instanceof ServerLevel sLevel) {
                sLevel.sendParticles(ParticleTypes.ANGRY_VILLAGER, this.getX(), this.getY() + 1.2D, this.getZ(), 1, 0.1, 0.1, 0.1, 0.0);
            }
            servingCustomerUuid = null;
            serviceTicks = 0;
            return;
        }

        if (this.tickCount % 20 == 0) {
            updateStockStatus();
        }

        if (this.level() instanceof ServerLevel sLevel) {
            String role = getCashierRole();
            if (isRoleAssigned() && this.tickCount % 10 == 0) {
                // Keep queue clean every 10 ticks
                customerQueue.removeIf(id -> !(sLevel.getEntity(id) instanceof ZooVisitorEntity v)
                        || !isVisitorEligibleForRole(v, role)
                        || v.distanceToSqr(this) > 32.0D * 32.0D);
            }

            // 1. Ongoing service: process active customer transaction
            if (servingCustomerUuid != null) {
                Entity ent = sLevel.getEntity(servingCustomerUuid);
                if (ent instanceof ZooVisitorEntity customer && customer.isAlive()
                        && (customer.distanceToSqr(getQueueSlotVec(0)) <= 36.0D || customer.distanceToSqr(this) <= 25.0D)) {
                    serviceTicks--;
                    this.getLookControl().setLookAt(customer, 30.0F, 30.0F);

                    if ("TICKET".equals(role)) {
                        if (serviceTicks == 20) {
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_WORK_LIBRARIAN, SoundSource.NEUTRAL, 0.6F, 1.1F);
                        }
                        if (serviceTicks <= 0) {
                            removeFromQueue(customer.getUUID());
                            customer.addTag("ticket_purchased");
                            int ticketPrice = getTicketPrice();
                            if (ticketPrice > 0) {
                                creditOwner(sLevel, ticketPrice);
                            }
                            if (ownerUuid != null) {
                                net.zootycoon.log.ZooLogManager.recordTicketPurchase(ownerUuid, ticketPrice, customer.isChildVisitor());
                            }
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.8F, 1.1F);
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.7F, 1.2F);
                            sLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER, customer.getX(), customer.getY() + 1.2D, customer.getZ(), 6, 0.25, 0.25, 0.25, 0.02);
                            customer.onTransactionComplete(this.blockPosition(), "TICKET", ItemStack.EMPTY, false);
                            maybeTriggerUnpaidCustomerComplaint(sLevel, customer);
                            notifyOwnerVisitorEntered(sLevel);
                            servingCustomerUuid = null;
                            serviceTicks = 0;
                            serveCooldown = 4;
                        }
                    } else if ("BURGER".equals(role)) {
                        // Sizzling / cooking burger sounds and smoke particles
                        if (serviceTicks % 20 == 0) {
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.CAMPFIRE_CRACKLE, SoundSource.NEUTRAL, 0.7F, 1.1F);
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_WORK_BUTCHER, SoundSource.NEUTRAL, 0.6F, 1.0F);
                            sLevel.sendParticles(ParticleTypes.SMOKE, this.getX(), this.getY() + 1.1D, this.getZ(), 3, 0.15, 0.1, 0.15, 0.01);
                        }
                        if (serviceTicks <= 0) {
                            ItemStack soldBurger = consumeOneStockItem();
                            if (!soldBurger.isEmpty()) {
                                removeFromQueue(customer.getUUID());
                                int price = getItemPrice(role, soldBurger);
                                creditOwner(sLevel, price);
                                this.totalSalesCount++;
                                sLevel.playSound(null, this.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.7F, 1.2F);
                                sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.7F, 1.1F);
                                sLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER, customer.getX(), customer.getY() + 1.2D, customer.getZ(), 5, 0.25, 0.25, 0.25, 0.02);
                                if (customer.getGuidedPlayerUuid() != null) {
                                    customer.completeGuideReward(sLevel, "BURGER");
                                }
                                customer.onTransactionComplete(this.blockPosition(), "BURGER", soldBurger, false);
                                maybeTriggerUnpaidCustomerComplaint(sLevel, customer);
                            }
                            servingCustomerUuid = null;
                            serviceTicks = 0;
                            serveCooldown = 15;
                        }
                    } else if ("DRINK".equals(role)) {
                        // Pouring and bubbling drink sounds
                        if (serviceTicks % 20 == 0) {
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.BOTTLE_FILL, SoundSource.NEUTRAL, 0.7F, 1.0F);
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_WORK_CLERIC, SoundSource.NEUTRAL, 0.5F, 1.1F);
                            sLevel.sendParticles(ParticleTypes.SPLASH, this.getX(), this.getY() + 1.1D, this.getZ(), 4, 0.15, 0.1, 0.15, 0.02);
                        }
                        if (serviceTicks <= 0) {
                            ItemStack soldDrink = consumeOneStockItem();
                            if (!soldDrink.isEmpty()) {
                                removeFromQueue(customer.getUUID());
                                int price = getItemPrice(role, soldDrink);
                                creditOwner(sLevel, price);
                                this.totalSalesCount++;
                                sLevel.playSound(null, this.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.7F, 1.2F);
                                sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.7F, 1.1F);
                                sLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER, customer.getX(), customer.getY() + 1.2D, customer.getZ(), 5, 0.25, 0.25, 0.25, 0.02);
                                if (customer.getGuidedPlayerUuid() != null) {
                                    customer.completeGuideReward(sLevel, "DRINK");
                                }
                                customer.onTransactionComplete(this.blockPosition(), "DRINK", soldDrink, true);
                                maybeTriggerUnpaidCustomerComplaint(sLevel, customer);
                            }
                            servingCustomerUuid = null;
                            serviceTicks = 0;
                            serveCooldown = 15;
                        }
                    } else if ("ICE_CREAM".equals(role)) {
                        // Cold sparkles and scooping sounds
                        if (serviceTicks % 20 == 0) {
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.SNOW_STEP, SoundSource.NEUTRAL, 0.7F, 1.2F);
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_WORK_CLERIC, SoundSource.NEUTRAL, 0.5F, 1.3F);
                            sLevel.sendParticles(ParticleTypes.SNOWFLAKE, this.getX(), this.getY() + 1.1D, this.getZ(), 4, 0.15, 0.1, 0.15, 0.02);
                        }
                        if (serviceTicks <= 0) {
                            ItemStack soldIceCream = consumeOneStockItem();
                            if (!soldIceCream.isEmpty()) {
                                removeFromQueue(customer.getUUID());
                                int price = getItemPrice(role, soldIceCream);
                                creditOwner(sLevel, price);
                                this.totalSalesCount++;
                                sLevel.playSound(null, this.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.7F, 1.2F);
                                sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.7F, 1.1F);
                                sLevel.sendParticles(ParticleTypes.HAPPY_VILLAGER, customer.getX(), customer.getY() + 1.2D, customer.getZ(), 5, 0.25, 0.25, 0.25, 0.02);
                                if (customer.getGuidedPlayerUuid() != null) {
                                    customer.completeGuideReward(sLevel, "ICE_CREAM");
                                }
                                customer.onTransactionComplete(this.blockPosition(), "ICE_CREAM", soldIceCream, false);
                                maybeTriggerUnpaidCustomerComplaint(sLevel, customer);
                            }
                            servingCustomerUuid = null;
                            serviceTicks = 0;
                            serveCooldown = 15;
                        }
                    }
                } else {
                    servingCustomerUuid = null;
                    serviceTicks = 0;
                }
            }

            // 2. Start new service for queued visitors when cashier is ready
            if (this.tickCount % 5 == 0 && serveCooldown <= 0 && servingCustomerUuid == null) {
                if ("BURGER".equals(role)) {
                    if (!isOutOfStock()) {
                        ZooVisitorEntity customer = resolveNextReadyCustomer(sLevel, role);
                        if (customer != null) {
                            servingCustomerUuid = customer.getUUID();
                            serviceTicks = 80; // 4 seconds to prepare burger
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_WORK_BUTCHER, SoundSource.NEUTRAL, 0.7F, 1.0F);
                        }
                    }
                } else if ("DRINK".equals(role)) {
                    if (!isOutOfStock()) {
                        ZooVisitorEntity customer = resolveNextReadyCustomer(sLevel, role);
                        if (customer != null) {
                            servingCustomerUuid = customer.getUUID();
                            serviceTicks = 80; // 4 seconds to prepare drink
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.BOTTLE_FILL, SoundSource.NEUTRAL, 0.7F, 1.0F);
                        }
                    }
                } else if ("ICE_CREAM".equals(role)) {
                    if (!isOutOfStock()) {
                        ZooVisitorEntity customer = resolveNextReadyCustomer(sLevel, role);
                        if (customer != null) {
                            servingCustomerUuid = customer.getUUID();
                            serviceTicks = 60; // 3 seconds to scoop ice cream
                            sLevel.playSound(null, this.blockPosition(), SoundEvents.SNOW_STEP, SoundSource.NEUTRAL, 0.7F, 1.2F);
                        }
                    }
                } else if ("TICKET".equals(role)) {
                    ZooVisitorEntity customer = resolveNextReadyCustomer(sLevel, role);
                    if (customer != null) {
                        servingCustomerUuid = customer.getUUID();
                        serviceTicks = 25; // Snappy ticket purchase (1.25 seconds)
                        sLevel.playSound(null, this.blockPosition(), SoundEvents.VILLAGER_WORK_LIBRARIAN, SoundSource.NEUTRAL, 0.7F, 1.0F);
                    }
                }
            }
        }
    }

    private void creditOwner(ServerLevel sLevel, int amount) {
        BlockPos pos = this.blockPosition();
        ZooClaim targetClaim = null;
        double bestDist = Double.MAX_VALUE;
        for (ZooClaim claim : ZooClaimManager.get(sLevel).getAllClaims()) {
            if (claim.contains(pos.getX(), pos.getZ())) {
                targetClaim = claim;
                break;
            }
            var box = claim.getBox();
            int cx = Math.clamp(pos.getX(), box.minX(), box.maxX());
            int cz = Math.clamp(pos.getZ(), box.minZ(), box.maxZ());
            double d = (pos.getX() - cx) * (pos.getX() - cx) + (pos.getZ() - cz) * (pos.getZ() - cz);
            if (d < bestDist && d <= 256.0D) {
                bestDist = d;
                targetClaim = claim;
            }
        }
        if (targetClaim != null && targetClaim.getOwnerUuid() != null && sLevel.getServer() != null) {
            UUID ownerUuid = targetClaim.getOwnerUuid();
            ZooEconomyManager eco = ZooEconomyManager.get(sLevel.getServer());
            ServerPlayer owner = sLevel.getServer().getPlayerList().getPlayer(ownerUuid);
            eco.addBalance(ownerUuid, amount, owner);
        }
    }

    private void notifyOwnerVisitorEntered(ServerLevel sLevel) {
        long currentTick = sLevel.getGameTime();
        if (currentTick - lastTicketToastTick < 2400) return; // at most once every 2 minutes

        BlockPos pos = this.blockPosition();
        for (ZooClaim claim : ZooClaimManager.get(sLevel).getAllClaims()) {
            if (claim.contains(pos.getX(), pos.getZ()) && claim.getOwnerUuid() != null) {
                ServerPlayer ownerPlayer = sLevel.getServer().getPlayerList().getPlayer(claim.getOwnerUuid());
                if (ownerPlayer != null) {
                    lastTicketToastTick = currentTick;
                    net.zootycoon.network.ZooNetworkPayloads.sendToast(ownerPlayer, "zootycoon.toast.title.info", "zootycoon.visitor.spawned", 0);
                }
                break;
            }
        }
    }

    public void sendScreenToPlayer(ServerPlayer sp) {
        if (isOnStrike()) {
            this.level().playSound(null, this.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1.0F, 1.0F);
            ServerPlayNetworking.send(sp, new ZooNetworkPayloads.OpenStaffStrikeScreenPayload(
                    this.getId(),
                    this.getUUID(),
                    this.getName().getString(),
                    "zootycoon.dialog.cashier.role"
            ));
            return;
        }
        boolean open = false;
        int ticketPrice = net.zootycoon.economy.ZooEconomyEngine.DEFAULT_TICKET_PRICE;
        List<ZooNetworkPayloads.VisitorFeedbackItemDto> feedbackDtos = new ArrayList<>();
        if (this.level() instanceof ServerLevel sLevel) {
            ZooClaimManager claimManager = ZooClaimManager.get(sLevel);
            var targetClaim = claimManager.getClaimAt(this.blockPosition());
            UUID ownerUuid = (targetClaim.isPresent() && targetClaim.get().getOwnerUuid() != null)
                    ? targetClaim.get().getOwnerUuid()
                    : sp.getUUID();
            open = claimManager.isZooOpen(ownerUuid);
            ticketPrice = claimManager.getTicketPrice(ownerUuid);

            if (ownerUuid != null && "TICKET".equalsIgnoreCase(this.getCashierRole())) {
                List<String> complaintNames = net.zootycoon.entity.ZooVisitorEntity.getActiveComplaintsForOwner(sLevel, ownerUuid);
                for (String cName : complaintNames) {
                    try {
                        var comp = net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.valueOf(cName);
                        String msg = comp.getFeedback();
                        int urgency = 1;
                        if (comp == net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.SICK_ANIMALS || comp == net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.RUDE_CASHIER) urgency = 3;
                        else if (comp == net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.TOILET || comp == net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.THIRSTY || comp == net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.HUNGRY || comp == net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.LITTER || comp == net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.OUT_OF_STOCK) urgency = 2;
                        feedbackDtos.add(new ZooNetworkPayloads.VisitorFeedbackItemDto(cName, msg, urgency));
                    } catch (Exception ignored) {}
                }
                addContextualFeedback(sLevel, ownerUuid, claimManager, feedbackDtos);
            }
        }

        updateStockStatus();

        ServerPlayNetworking.send(sp, new ZooNetworkPayloads.OpenCashierScreenPayload(
                this.getId(),
                this.getCashierRole(),
                this.getName().getString(),
                this.getStockItemsList(),
                open,
                ticketPrice,
                feedbackDtos
        ));
    }

    private void addContextualFeedback(ServerLevel sLevel, UUID ownerUuid, ZooClaimManager claimManager, List<ZooNetworkPayloads.VisitorFeedbackItemDto> feedbackDtos) {
        Set<String> existingIds = new HashSet<>();
        for (var fb : feedbackDtos) {
            existingIds.add(fb.feedbackId());
        }

        boolean hasAnimalIssues = false;
        int animalCount = 0;
        List<net.zootycoon.claim.ZooClaim> playerClaims = claimManager.getClaimsForPlayer(ownerUuid);
        for (var claim : playerClaims) {
            var box = claim.getBox();
            net.minecraft.world.phys.AABB aabb = new net.minecraft.world.phys.AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
            List<LivingEntity> animals = sLevel.getEntitiesOfClass(LivingEntity.class, aabb, e -> !(e instanceof Player) && !(e instanceof ZooVisitorEntity) && !(e instanceof ZooCashierEntity) && !(e instanceof net.zootycoon.entity.ZooZookeeperEntity));
            animalCount += animals.size();
            for (LivingEntity anim : animals) {
                if (anim.getHealth() < anim.getMaxHealth() * 0.7F) {
                    hasAnimalIssues = true;
                    break;
                }
            }
        }

        if (hasAnimalIssues && !existingIds.contains("SICK_ANIMALS") && !claimManager.isFeedbackDismissed(ownerUuid, "SICK_ANIMALS")) {
            feedbackDtos.add(new ZooNetworkPayloads.VisitorFeedbackItemDto("SICK_ANIMALS", net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.SICK_ANIMALS.getFeedback(), 3));
            existingIds.add("SICK_ANIMALS");
        }

        int ticketPrice = claimManager.getTicketPrice(ownerUuid);
        if (ticketPrice > 10 && animalCount <= 2 && !existingIds.contains("TICKET_EXPENSIVE") && !claimManager.isFeedbackDismissed(ownerUuid, "TICKET_EXPENSIVE")) {
            feedbackDtos.add(new ZooNetworkPayloads.VisitorFeedbackItemDto("TICKET_EXPENSIVE", net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.TICKET_EXPENSIVE.getFeedback(), 2));
            existingIds.add("TICKET_EXPENSIVE");
        }

        if (animalCount <= 1 && !existingIds.contains("FEW_ANIMALS") && !claimManager.isFeedbackDismissed(ownerUuid, "FEW_ANIMALS")) {
            feedbackDtos.add(new ZooNetworkPayloads.VisitorFeedbackItemDto("FEW_ANIMALS", net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.FEW_ANIMALS.getFeedback(), 1));
            existingIds.add("FEW_ANIMALS");
        }

        boolean hasBurgerStand = false;
        boolean hasDrinkStand = false;
        for (var claim : playerClaims) {
            var box = claim.getBox();
            net.minecraft.world.phys.AABB aabb = new net.minecraft.world.phys.AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
            List<ZooCashierEntity> cashiers = sLevel.getEntitiesOfClass(ZooCashierEntity.class, aabb);
            for (ZooCashierEntity c : cashiers) {
                if ("BURGER".equalsIgnoreCase(c.getCashierRole())) hasBurgerStand = true;
                if ("DRINK".equalsIgnoreCase(c.getCashierRole())) hasDrinkStand = true;
            }
        }

        if (!hasBurgerStand && !existingIds.contains("HUNGRY") && !claimManager.isFeedbackDismissed(ownerUuid, "HUNGRY")) {
            feedbackDtos.add(new ZooNetworkPayloads.VisitorFeedbackItemDto("HUNGRY", net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.HUNGRY.getFeedback(), 2));
            existingIds.add("HUNGRY");
        }
        if (!hasDrinkStand && !existingIds.contains("THIRSTY") && !claimManager.isFeedbackDismissed(ownerUuid, "THIRSTY")) {
            feedbackDtos.add(new ZooNetworkPayloads.VisitorFeedbackItemDto("THIRSTY", net.zootycoon.entity.ZooVisitorEntity.VisitorComplaint.THIRSTY.getFeedback(), 2));
            existingIds.add("THIRSTY");
        }

        if (feedbackDtos.isEmpty()) {
            if (!claimManager.isFeedbackDismissed(ownerUuid, "PRAISE_EXPERIENCE")) {
                feedbackDtos.add(new ZooNetworkPayloads.VisitorFeedbackItemDto("PRAISE_EXPERIENCE", "Kebun binatang ini sangat menyenangkan dan nyaman untuk dikunjungi bersama keluarga!", 1));
            }
            if (animalCount >= 2 && !claimManager.isFeedbackDismissed(ownerUuid, "PRAISE_ANIMALS")) {
                feedbackDtos.add(new ZooNetworkPayloads.VisitorFeedbackItemDto("PRAISE_ANIMALS", "Koleksi satwa terlihat sehat dan aktif bergerak, senang sekali melihatnya!", 1));
            }
            if (ticketPrice <= 15 && !claimManager.isFeedbackDismissed(ownerUuid, "PRAISE_PRICE")) {
                feedbackDtos.add(new ZooNetworkPayloads.VisitorFeedbackItemDto("PRAISE_PRICE", "Harga tiket masuk sangat ramah di kantong dan sebanding dengan fasilitasnya.", 1));
            }
        }
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!this.level().isClientSide() && hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer sp) {
            if (player.isShiftKeyDown()) {
                rotateClockwise();
                this.level().playSound(null, this.blockPosition(), SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.NEUTRAL, 0.9F, 1.1F);
                return InteractionResult.SUCCESS;
            }
            updateStockStatus();
            sendScreenToPlayer(sp);
            return InteractionResult.SUCCESS;
        }
        return super.mobInteract(player, hand);
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource damageSource, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, damageSource, recentlyHit);
        Containers.dropContents(level, this, this.stockInventory);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (ownerUuid != null) {
            tag.putString("OwnerUuid", ownerUuid.toString());
        }
        tag.putString("CashierRole", getCashierRole());
        tag.putInt("FacingDir", this.entityData.get(FACING_DIR));
        tag.putInt("TotalSalesCount", totalSalesCount);
        tag.putLong("LastVisitorSpawnTick", lastVisitorSpawnTick);
        ListTag itemsTag = new ListTag();
        for (int i = 0; i < STOCK_SLOTS; i++) {
            ItemStack stack = this.stockInventory.getItem(i);
            if (!stack.isEmpty()) {
                CompoundTag slotTag = new CompoundTag();
                slotTag.putByte("Slot", (byte) i);
                itemsTag.add(stack.save(this.registryAccess(), slotTag));
            }
        }
        tag.put("StockItems", itemsTag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("OwnerUuid")) {
            try {
                this.ownerUuid = UUID.fromString(tag.getString("OwnerUuid"));
            } catch (Exception ignored) {}
        }
        if (tag.contains("LastVisitorSpawnTick")) {
            lastVisitorSpawnTick = tag.getLong("LastVisitorSpawnTick");
        }
        this.stockInventory.clearContent();
        if (tag.contains("StockItems", Tag.TAG_LIST)) {
            ListTag itemsTag = tag.getList("StockItems", Tag.TAG_COMPOUND);
            for (int i = 0; i < itemsTag.size(); i++) {
                CompoundTag slotTag = itemsTag.getCompound(i);
                int slot = slotTag.getByte("Slot") & 255;
                if (slot < STOCK_SLOTS) {
                    this.stockInventory.setItem(slot, ItemStack.parseOptional(this.registryAccess(), slotTag));
                }
            }
        }
        if (tag.contains("TotalSalesCount")) {
            totalSalesCount = tag.getInt("TotalSalesCount");
        }
        if (tag.contains("FacingDir")) {
            setFacingDirection(Direction.from2DDataValue(tag.getInt("FacingDir")));
        }
        if (tag.contains("CashierRole")) {
            setCashierRole(tag.getString("CashierRole"));
        }
    }
}
