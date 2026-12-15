package com.ultimatecpvp.mod;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import com.ultimatecpvp.bot.BotSettings;
import com.ultimatecpvp.bot.Tier;
import com.ultimatecpvp.bot.TierProfile;
import com.ultimatecpvp.drill.DrillType;
import com.ultimatecpvp.fight.CombatStats;
import com.ultimatecpvp.fight.FightTracker;
import com.ultimatecpvp.fight.LowItemMonitor;
import com.ultimatecpvp.nms.FakeConnection;
import com.ultimatecpvp.nms.FakePacketListener;
import com.ultimatecpvp.stats.PlayerProfile;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Complete 1:1 Mojang-mapped runtime for Fabric (26.x), NeoForge (26.x & 1.21.x), and Forge (26.x & 1.21.x).
 * Matches the Paper plugin's menus, stained glass panes, locked slots, sounds, loadouts, enchants,
 * persistent kit editor, 1vX, all 7 drills, FFA, HUD, rollback, post-fight StatsScreen, and ModBotAgent AI 1:1.
 */
public final class MojangModRuntime implements ModRuntimeBridge {
    private static final int[] TOTEM_PRESETS = {4, 8, 14, 24, 48};
    private static final int[] TOTEM_SLOTS = {10, 11, 12, 13, 14};
    private static final int[] STANDARD_TIER_SLOTS = {10, 11, 12, 13, 14, 15, 16};
    private static final int[] DRILL_SLOTS = {10, 12, 14, 16, 20, 22, 24};
    private static final int[] STATS_DRILL_SLOTS = {28, 29, 30, 31, 32, 33, 34};
    private static final int[] DURATION_PRESETS = {0, 15, 30, 45, 60, 90, 120};

    private static volatile Item cachedBlackPane;
    private static volatile Item cachedGrayPane;

    public enum ClickKind {
        LEFT, RIGHT, SHIFT_LEFT, SHIFT_RIGHT, MIDDLE, RESET;

        public boolean isRight() {
            return this == RIGHT || this == SHIFT_RIGHT;
        }

        public boolean isShift() {
            return this == SHIFT_LEFT || this == SHIFT_RIGHT;
        }

        public boolean isReset() {
            return this == MIDDLE || this == RESET;
        }
    }

    private static final class WorldCombatRuleState {
        int activeSessions = 0;
        Difficulty previousDifficulty = null;
        Boolean previousPvp = null;
    }

    private static final class RecentRollbackGrace {
        final ActiveModSession session;
        int ticksRemaining;

        RecentRollbackGrace(ActiveModSession session, int ticksRemaining) {
            this.session = session;
            this.ticksRemaining = ticksRemaining;
        }
    }

    private static final class PendingInfoRemoval {
        final ServerLevel level;
        final UUID botUuid;
        int delayTicks;

        PendingInfoRemoval(ServerLevel level, UUID botUuid, int delayTicks) {
            this.level = level;
            this.botUuid = botUuid;
            this.delayTicks = delayTicks;
        }
    }

    private static final List<PendingInfoRemoval> PENDING_INFO_REMOVALS = new CopyOnWriteArrayList<>();

    private final UltimateCpvpModEngine engine;
    private final Map<UUID, ActiveModSession> activeSessions = new ConcurrentHashMap<>();
    private final List<RecentRollbackGrace> recentEndedRollbacks = new CopyOnWriteArrayList<>();
    private final Map<ServerLevel, WorldCombatRuleState> worldRuleStates = new IdentityHashMap<>();
    private final Map<UUID, SavedModInventory> savedInventories = new ConcurrentHashMap<>();
    private final Map<UUID, SavedModInventory> kitEditorSnapshots = new ConcurrentHashMap<>();
    private final Set<UUID> kitEditorTransitioning = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Map<Integer, ModKitSlot>> customKitLayouts = new ConcurrentHashMap<>();
    private volatile int lastTickCount = -1;

    public MojangModRuntime(UltimateCpvpModEngine engine) {
        this.engine = engine;
    }

    public static boolean isRuntimeSupported() {
        return ServerPlayer.class != null && CommandSourceStack.class != null;
    }

    @SuppressWarnings("unchecked")
    public void ensureCommandsRegistered(Object rawServer) {
        if (!(rawServer instanceof MinecraftServer server)) return;
        try {
            var commands = server.getCommands();
            if (commands == null) return;
            var disp = commands.getDispatcher();
            if (disp != null && disp.getRoot().getChild("cpvp") == null) {
                engine.registerBrigadierCommands(disp);
                try {
                    for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                        commands.sendCommands(sp);
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    public static ServerPlayer extractPlayer(Object rawSource) {
        if (rawSource instanceof CommandSourceStack css) {
            try {
                return css.getPlayerOrException();
            } catch (Throwable ignored) {
                return css.getPlayer();
            }
        }
        return null;
    }

    public static ServerPlayer extractPlayerFromListener(Object rawListener) {
        if (rawListener instanceof ServerGamePacketListenerImpl listener) {
            return listener.player;
        }
        return null;
    }

    public static void sendSourceMessage(Object rawSource, String msg) {
        if (rawSource instanceof CommandSourceStack css) {
            css.sendSystemMessage(Component.literal(ModText.toLegacy(msg)));
        }
    }

    private static ServerLevel getServerLevel(ServerPlayer player) {
        return ModVersionCompat.getServerLevel(player);
    }

    private static void sendMsg(ServerPlayer player, Component comp) {
        ModVersionCompat.sendSystemMessage(player, comp);
    }

    private static UUID getUuid(Entity entity) {
        return entity.getUUID();
    }

    public static Component nonItalicLiteral(String text) {
        return Component.literal(ModText.toLegacy(text)).withStyle(s -> s.withItalic(false));
    }

    public static void sendTitle(ServerPlayer player, String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        if (player == null || player.connection == null) return;
        try {
            player.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
            player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(ModText.toLegacy(title))));
            player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle != null ? ModText.toLegacy(subtitle) : "")));
        } catch (Throwable ignored) {}
    }

    public static void sendActionBar(ServerPlayer player, String text) {
        if (player == null || player.connection == null) return;
        try {
            player.connection.send(new ClientboundSetActionBarTextPacket(Component.literal(ModText.toLegacy(text))));
        } catch (Throwable ignored) {}
    }

    /**
     * Version-independent sound sender for 1.21..26.3.
     * Looks up {@code BuiltInRegistries.SOUND_EVENT} by path (handling both Identifier in 26.x
     * and ResourceLocation in 1.21.x) and sends {@code ClientboundSoundPacket}.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void playModSound(ServerPlayer player, String soundPath, float volume, float pitch) {
        if (player == null || player.connection == null || soundPath == null) return;
        try {
            Holder<SoundEvent> holder = resolveSoundHolder(soundPath);
            if (holder != null) {
                Entity e = player;
                net.minecraft.world.level.Level lvl = ModVersionCompat.getLevel(e);
                long seed = (lvl != null) ? lvl.getRandom().nextLong() : 0L;
                ClientboundSoundPacket pkt = new ClientboundSoundPacket(
                        holder, SoundSource.MASTER,
                        e.getX(), e.getY(), e.getZ(),
                        volume, pitch, seed
                );
                player.connection.send(pkt);
            }
        } catch (Throwable ignored) {}
    }

    private static final Map<String, Holder<SoundEvent>> SOUND_CACHE = new ConcurrentHashMap<>();

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Holder<SoundEvent> resolveSoundHolder(String soundPath) {
        String cleanPath = soundPath.contains(":") ? soundPath.substring(soundPath.indexOf(':') + 1) : soundPath;
        Holder<SoundEvent> cached = SOUND_CACHE.get(cleanPath);
        if (cached != null) return cached;
        try {
            Object id = createResourceIdentifier("minecraft", cleanPath);
            if (id != null) {
                Object reg = BuiltInRegistries.SOUND_EVENT;
                for (String mName : new String[]{"get", "getHolder", "getValue", "method_40264", "method_10223", "method_63535"}) {
                    for (Method m : reg.getClass().getMethods()) {
                        if (!m.getName().equals(mName) || m.getParameterCount() != 1
                                || !m.getParameterTypes()[0].isAssignableFrom(id.getClass())) {
                            continue;
                        }
                        try {
                            Object res = m.invoke(reg, id);
                            if (res instanceof Optional<?> opt && opt.isPresent() && opt.get() instanceof Holder<?> h) {
                                Holder<SoundEvent> hh = (Holder<SoundEvent>) h;
                                SOUND_CACHE.put(cleanPath, hh);
                                return hh;
                            }
                            if (res instanceof Holder<?> h) {
                                Holder<SoundEvent> hh = (Holder<SoundEvent>) h;
                                SOUND_CACHE.put(cleanPath, hh);
                                return hh;
                            }
                            if (res instanceof SoundEvent se) {
                                Holder<SoundEvent> hh = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(se);
                                SOUND_CACHE.put(cleanPath, hh);
                                return hh;
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object createResourceIdentifier(String namespace, String path) {
        return ModVersionCompat.createResourceIdentifier(namespace, path);
    }

    public static Item resolveStainedGlassPane(boolean blackBorder) {
        return ModVersionCompat.resolveStainedGlassPane(blackBorder);
    }

    public static void syncPlayerInventory(ServerPlayer player) {
        if (player == null || player.connection == null || player.hasDisconnected()) return;
        try {
            if (player.inventoryMenu != null) {
                player.inventoryMenu.broadcastFullState();
            }
            if (player.containerMenu != null && player.containerMenu != player.inventoryMenu) {
                player.containerMenu.broadcastFullState();
            }
        } catch (Throwable ignored) {}
    }

    public void openMenuFromCommand(Object rawSource, Consumer<ServerPlayer> menuOpener) {
        ServerPlayer player = extractPlayer(rawSource);
        if (player == null) {
            sendSourceMessage(rawSource, "§cThis command can only be used by an in-game player.");
            return;
        }
        MinecraftServer server = getServerLevel(player).getServer();
        if (server != null) {
            CompletableFuture.delayedExecutor(60, TimeUnit.MILLISECONDS)
                    .execute(() -> server.execute(() -> {
                        if (((Entity) player).isAlive() && !player.hasDisconnected()) {
                            menuOpener.accept(player);
                        }
                    }));
        } else {
            menuOpener.accept(player);
        }
    }

    // ==================== 1:1 LOCKED NATIVE CHEST GUI FRAMEWORK ====================

    private static final class LockedGuiSlot extends Slot {
        private final ModGuiContainer guiContainer;
        private final boolean isTopGuiSlot;

        public LockedGuiSlot(Container container, int slot, int x, int y, ModGuiContainer guiContainer, boolean isTopGuiSlot) {
            super(container, slot, x, y);
            this.guiContainer = guiContainer;
            this.isTopGuiSlot = isTopGuiSlot;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            if (isTopGuiSlot && guiContainer != null) {
                guiContainer.triggerFallbackSlotClick(getContainerSlot());
            }
            return false;
        }

        @Override
        public boolean allowModification(Player player) {
            return false;
        }

        @Override
        public void setByPlayer(ItemStack stack) {
            // Never overwrite or consume player items into locked GUI slots
        }

        @Override
        public void setByPlayer(ItemStack newStack, ItemStack oldStack) {
            // Never overwrite or consume player items into locked GUI slots
        }

        @Override
        public ItemStack remove(int amount) {
            return ItemStack.EMPTY;
        }

        @Override
        public Optional<ItemStack> tryRemove(int count, int decrement, Player player) {
            if (isTopGuiSlot && guiContainer != null) {
                guiContainer.triggerFallbackSlotClick(getContainerSlot());
            }
            return Optional.empty();
        }

        @Override
        public ItemStack safeTake(int count, int decrement, Player player) {
            if (isTopGuiSlot && guiContainer != null) {
                guiContainer.triggerFallbackSlotClick(getContainerSlot());
            }
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack safeInsert(ItemStack stack) {
            return stack;
        }

        @Override
        public ItemStack safeInsert(ItemStack stack, int increment) {
            return stack;
        }
    }

    static class ModGuiChestMenu extends ChestMenu {
        final ModGuiContainer guiContainer;

        public ModGuiChestMenu(MenuType<?> type, int containerId, Inventory playerInv, ModGuiContainer guiContainer, int rows) {
            super(type, containerId, playerInv, guiContainer, rows);
            this.guiContainer = guiContainer;
            lockMenuSlots();
        }

        private void lockMenuSlots() {
            int topSize = guiContainer.getContainerSize();
            for (int i = 0; i < this.slots.size(); i++) {
                Slot old = this.slots.get(i);
                boolean isTop = i < topSize;
                if (isTop || !guiContainer.isAllowPlayerInventoryEdits()) {
                    LockedGuiSlot locked = new LockedGuiSlot(old.container, old.getContainerSlot(), old.x, old.y, guiContainer, isTop);
                    locked.index = old.index;
                    this.slots.set(i, locked);
                }
            }
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            int topSize = guiContainer.getContainerSize();
            if (index >= 0 && index < topSize) {
                guiContainer.triggerClick(index, ClickKind.RIGHT);
                syncPlayerInventory(guiContainer.viewer);
                return ItemStack.EMPTY;
            }
            if (guiContainer.isAllowPlayerInventoryEdits() && index >= topSize && index < this.slots.size()) {
                // In Kit Editor, shift-clicking inside player's bottom inventory swaps storage (topSize..topSize+26) <-> hotbar (topSize+27..topSize+35)
                Slot clickedSlot = this.slots.get(index);
                if (clickedSlot != null && clickedSlot.hasItem()) {
                    ItemStack stack = clickedSlot.getItem();
                    ItemStack copy = stack.copy();
                    int hotbarStart = topSize + 27;
                    int hotbarEnd = Math.min(this.slots.size(), topSize + 36);
                    boolean moved;
                    if (index < hotbarStart) {
                        moved = this.moveItemStackTo(stack, hotbarStart, hotbarEnd, false);
                    } else {
                        moved = this.moveItemStackTo(stack, topSize, hotbarStart, false);
                    }
                    if (!moved) {
                        return ItemStack.EMPTY;
                    }
                    if (stack.isEmpty()) {
                        clickedSlot.setByPlayer(ItemStack.EMPTY);
                    } else {
                        clickedSlot.setChanged();
                    }
                    syncPlayerInventory(guiContainer.viewer);
                    return copy;
                }
            }
            syncPlayerInventory(guiContainer.viewer);
            return ItemStack.EMPTY;
        }

        @Override
        public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
            if (slot.container == guiContainer || !guiContainer.isAllowPlayerInventoryEdits()) {
                return false;
            }
            return super.canTakeItemForPickAll(stack, slot);
        }

        @Override
        public boolean canDragTo(Slot slot) {
            if (slot.container == guiContainer || !guiContainer.isAllowPlayerInventoryEdits()) {
                return false;
            }
            return super.canDragTo(slot);
        }

        @Override
        public void removed(Player player) {
            // Return any item held on the cursor back into the player's inventory so nothing ever disappears
            try {
                ItemStack carried = this.getCarried();
                if (carried != null && !carried.isEmpty()) {
                    returnCarriedToInventory(player, carried);
                    this.setCarried(ItemStack.EMPTY);
                }
            } catch (Throwable ignored) {}
            super.removed(player);
            if (player instanceof ServerPlayer sp) {
                syncPlayerInventory(sp);
            }
        }
    }

    private static void returnCarriedToInventory(Player player, ItemStack carried) {
        if (player == null || carried == null || carried.isEmpty()) return;
        ItemStack copy = carried.copy();
        if (!player.getInventory().add(copy) && !copy.isEmpty()) {
            for (int i = 0; i < 36; i++) {
                if (player.getInventory().getItem(i).isEmpty()) {
                    player.getInventory().setItem(i, copy);
                    return;
                }
            }
        }
    }

    static class ModGuiContainer extends SimpleContainer {
        private final Map<Integer, Consumer<ClickKind>> clickHandlers = new HashMap<>();
        final ServerPlayer viewer;
        private final int rows;
        private boolean populating = true;
        private boolean allowPlayerInventoryEdits = false;
        private long lastClickTickMillis = 0L;
        private String openTitle = "";

        public ModGuiContainer(ServerPlayer viewer, int rows) {
            super(rows * 9);
            this.viewer = viewer;
            this.rows = rows;
        }

        public void setAllowPlayerInventoryEdits(boolean allow) {
            this.allowPlayerInventoryEdits = allow;
        }

        public boolean isAllowPlayerInventoryEdits() {
            return allowPlayerInventoryEdits;
        }

        public void setButton(int slot, Item item, int count, String title, List<String> loreLines, Consumer<Boolean> onClick) {
            setButton(slot, item, count, false, title, loreLines, onClick);
        }

        public void setButton(int slot, Item item, int count, boolean glint, String title, List<String> loreLines, Consumer<Boolean> onClick) {
            setButtonFull(slot, new ItemStack(item, Math.max(1, Math.min(64, count))), glint, title, loreLines,
                    onClick == null ? null : kind -> onClick.accept(kind.isRight() || kind.isShift()));
        }

        public void setButtonWithMiddle(int slot, Item item, int count, boolean glint, String title, List<String> loreLines, Consumer<ClickKind> onClick) {
            setButtonFull(slot, new ItemStack(item, Math.max(1, Math.min(64, count))), glint, title, loreLines, onClick);
        }

        public void setButtonFull(int slot, ItemStack baseStack, boolean glint, String title, List<String> loreLines, Consumer<ClickKind> onClick) {
            ItemStack stack = baseStack.copy();
            stack.set(DataComponents.CUSTOM_NAME, nonItalicLiteral(title));
            if (glint) {
                try {
                    stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                } catch (Throwable ignored) {}
            }
            if (loreLines != null && !loreLines.isEmpty()) {
                List<Component> comps = new ArrayList<>(loreLines.size());
                for (String line : loreLines) {
                    comps.add(nonItalicLiteral(line));
                }
                stack.set(DataComponents.LORE, new ItemLore(comps));
            }
            super.setItem(slot, stack);
            if (onClick != null) {
                clickHandlers.put(slot, onClick);
            }
        }

        public void finishPopulatingWithBorder() {
            int size = getContainerSize();
            Item blackPane = resolveStainedGlassPane(true);
            Item grayPane = resolveStainedGlassPane(false);
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < 9; c++) {
                    int idx = r * 9 + c;
                    if (idx < size && getItem(idx).isEmpty()) {
                        boolean border = (r == 0 || r == rows - 1 || c == 0 || c == 8);
                        Item pane = border ? blackPane : grayPane;
                        ItemStack stack = new ItemStack(pane, 1);
                        stack.set(DataComponents.CUSTOM_NAME, nonItalicLiteral(" "));
                        super.setItem(idx, stack);
                    }
                }
            }
            this.populating = false;
        }

        public void triggerClick(int slot, ClickKind kind) {
            long now = System.currentTimeMillis();
            if (now - lastClickTickMillis < 35L) return;
            lastClickTickMillis = now;

            Consumer<ClickKind> handler = clickHandlers.get(slot);
            if (handler != null) {
                playModSound(viewer, "ui.button.click", 0.55f, kind == ClickKind.RIGHT ? 1.15f : 1.0f);
                handler.accept(kind);
            }
        }

        public void triggerFallbackSlotClick(int slot) {
            MinecraftServer server = getServerLevel(viewer).getServer();
            if (server != null) {
                server.execute(() -> {
                    triggerClick(slot, ClickKind.LEFT);
                    syncPlayerInventory(viewer);
                });
            }
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            if (!populating) {
                triggerFallbackSlotClick(slot);
                return ItemStack.EMPTY;
            }
            return super.removeItem(slot, amount);
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return populating ? super.removeItemNoUpdate(slot) : ItemStack.EMPTY;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (populating) {
                super.setItem(slot, stack);
            } else {
                syncPlayerInventory(viewer);
            }
        }

        public void copyStateFrom(ModGuiContainer source) {
            this.populating = true;
            try {
                int size = getContainerSize();
                for (int i = 0; i < size; i++) {
                    super.setItem(i, source.getItem(i).copy());
                }
                this.clickHandlers.clear();
                this.clickHandlers.putAll(source.clickHandlers);
                this.openTitle = source.openTitle;
            } finally {
                this.populating = false;
            }
        }

        public void open(String title) {
            finishPopulatingWithBorder();
            String legacyTitle = ModText.toLegacy(title);
            this.openTitle = legacyTitle;

            // Layer 1: Same-menu in-place refresh -> zero OpenScreenPacket, zero flicker, zero mouse snap!
            if (viewer.containerMenu instanceof ModGuiChestMenu existing
                    && existing.guiContainer.rows == this.rows
                    && existing.guiContainer.isAllowPlayerInventoryEdits() == this.allowPlayerInventoryEdits
                    && Objects.equals(existing.guiContainer.openTitle, legacyTitle)) {
                existing.guiContainer.copyStateFrom(this);
                existing.broadcastFullState();
                syncPlayerInventory(viewer);
                return;
            }

            // Return any carried stack on current container before switching to a different menu
            try {
                if (viewer.containerMenu != null) {
                    ItemStack carried = viewer.containerMenu.getCarried();
                    if (carried != null && !carried.isEmpty()) {
                        returnCarriedToInventory(viewer, carried);
                        viewer.containerMenu.setCarried(ItemStack.EMPTY);
                    }
                }
            } catch (Throwable ignored) {}

            // Layer 2: Detach previous screen server-side WITHOUT sending ClientboundContainerClosePacket!
            // Vanilla ServerPlayer.openMenu() calls closeContainer() when containerMenu != inventoryMenu,
            // which closes the client screen and snaps the cursor to screen center before opening the next menu.
            // Detaching via doCloseContainer() matches Paper/CraftBukkit so the cursor stays in place!
            if (viewer.containerMenu != viewer.inventoryMenu) {
                viewer.doCloseContainer();
            }

            MenuType<?> type = switch (rows) {
                case 3 -> MenuType.GENERIC_9x3;
                case 4 -> MenuType.GENERIC_9x4;
                case 6 -> MenuType.GENERIC_9x6;
                default -> MenuType.GENERIC_9x5;
            };
            viewer.openMenu(new SimpleMenuProvider(
                    (id, inv, p) -> new ModGuiChestMenu(type, id, inv, this, rows),
                    Component.literal(legacyTitle)
            ));
            syncPlayerInventory(viewer);
        }
    }

    /**
     * Packet-level container click interceptor called from {@code ServerGamePacketListenerMixin}.
     * Guarantees zero item theft, zero vanishing cursor items, and accurate Left/Right/Shift/Middle/Drop/Swap
     * click detection with normal stack size 1 across all menus.
     */
    private static boolean isOnServerThread(ServerPlayer player) {
        if (player == null) return false;
        ServerLevel lvl = getServerLevel(player);
        MinecraftServer server = (lvl != null) ? lvl.getServer() : null;
        return server == null || server.isSameThread();
    }

    private static ServerPlayer findServerPlayer(MinecraftServer server, UUID uuid) {
        if (server == null || uuid == null) return null;
        ServerPlayer p = server.getPlayerList().getPlayer(uuid);
        if (p != null) return p;
        for (ServerLevel lvl : server.getAllLevels()) {
            Player candidate = lvl.getPlayerByUUID(uuid);
            if (candidate instanceof ServerPlayer sp) {
                return sp;
            }
        }
        return null;
    }

    private static boolean isSwordOrAxe(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Item it = stack.getItem();
        return it == Items.NETHERITE_SWORD || it == Items.DIAMOND_SWORD || it == Items.IRON_SWORD
                || it == Items.GOLDEN_SWORD || it == Items.STONE_SWORD || it == Items.WOODEN_SWORD
                || it == Items.NETHERITE_AXE || it == Items.DIAMOND_AXE || it == Items.IRON_AXE
                || it == Items.GOLDEN_AXE || it == Items.STONE_AXE || it == Items.WOODEN_AXE;
    }

    public boolean onContainerClick(Object rawListener, Object rawPacket) {
        ServerPlayer player = extractPlayerFromListener(rawListener);
        if (player == null || !isOnServerThread(player)) {
            return false;
        }
        if (!(player.containerMenu instanceof ModGuiChestMenu menu)) {
            return false;
        }
        if (!(rawPacket instanceof ServerboundContainerClickPacket pkt)) {
            return false;
        }
        if (ModVersionCompat.extractContainerId(pkt) != menu.containerId) {
            return false;
        }

        int slotNum = ModVersionCompat.extractSlotNum(pkt);
        int buttonNum = ModVersionCompat.extractButtonNum(pkt);
        String clickType = ModVersionCompat.extractClickTypeName(pkt);
        int topSize = menu.guiContainer.getContainerSize();

        ClickKind kind;
        if ("CLONE".equals(clickType) || buttonNum == 2) {
            kind = ClickKind.MIDDLE;
        } else if ("THROW".equals(clickType) || ("SWAP".equals(clickType) && buttonNum == 40)) {
            kind = ClickKind.RESET;
        } else if ("QUICK_MOVE".equals(clickType)) {
            kind = (buttonNum == 1) ? ClickKind.SHIFT_RIGHT : ClickKind.SHIFT_LEFT;
        } else if (buttonNum == 1) {
            kind = ClickKind.RIGHT;
        } else {
            kind = ClickKind.LEFT;
        }

        // 1. Any click inside the top GUI container (0 .. topSize-1) is ALWAYS intercepted
        if (slotNum >= 0 && slotNum < topSize) {
            // In Kit Editor, slots 50 (Offhand drop) and 51 (Trash) inspect the cursor item directly
            if (menu.guiContainer.isAllowPlayerInventoryEdits() && slotNum != 50 && slotNum != 51) {
                ItemStack carried = menu.getCarried();
                if (carried != null && !carried.isEmpty()) {
                    returnCarriedToInventory(player, carried);
                    menu.setCarried(ItemStack.EMPTY);
                }
            }
            menu.guiContainer.triggerClick(slotNum, kind);
            syncPlayerInventory(player);
            return true;
        }

        // 2. For all read-only menus (Main Menu, Tier Menu, Loadout, Enchants, Tuning, Drills, Stats), block all inventory/cursor clicks too
        if (!menu.guiContainer.isAllowPlayerInventoryEdits()) {
            syncPlayerInventory(player);
            return true;
        }

        // 3. In KitEditorMenu: allow rearranging player's own 36 bottom slots, and Shift-Click deletes clicked slot cleanly (1:1 with KitEditorMenu.java)
        if ("QUICK_MOVE".equals(clickType) && slotNum >= topSize && slotNum < menu.slots.size()) {
            Slot s = menu.slots.get(slotNum);
            if (s != null && s.hasItem()) {
                s.setByPlayer(ItemStack.EMPTY);
                playModSound(player, "entity.item.break", 0.4f, 1.4f);
            }
            syncPlayerInventory(player);
            return true;
        }
        if ("PICKUP_ALL".equals(clickType) || "QUICK_CRAFT".equals(clickType)) {
            syncPlayerInventory(player);
            return true;
        }
        return false;
    }

    public void onContainerClose(Object rawListener, Object rawPacket) {
        ServerPlayer player = extractPlayerFromListener(rawListener);
        if (player == null || !isOnServerThread(player)) return;
        UUID uuid = getUuid(player);
        if (kitEditorSnapshots.containsKey(uuid) && !kitEditorTransitioning.contains(uuid)) {
            // Auto-save Kit Editor on ESC close and restore survival inventory BEFORE doCloseContainer runs (1:1 with KitEditorMenu.handleClose)
            persistPlayerInventoryAsCustomKit(player);
            if (player.containerMenu != null) {
                player.containerMenu.setCarried(ItemStack.EMPTY);
            }
            SavedModInventory snap = kitEditorSnapshots.remove(uuid);
            if (snap != null) snap.restore(player);
            playModSound(player, "entity.player.levelup", 0.7f, 1.3f);
            sendMsg(player, Component.literal("§aCustom kit layout saved successfully!"));
        }
        MinecraftServer server = getServerLevel(player).getServer();
        if (server != null) {
            server.execute(() -> syncPlayerInventory(player));
        } else {
            syncPlayerInventory(player);
        }
    }

    private static String extractClickTypeName(ServerboundContainerClickPacket pkt) {
        return ModVersionCompat.extractClickTypeName(pkt);
    }

    // ==================== 1. MAIN MENU (1:1 WITH MainMenu.java) ====================

    public void openMainMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        BotSettings settings = engine.getSettings(uuid);
        PlayerProfile profile = engine.getProfile(uuid, player.getScoreboardName());
        Tier selectedTier = settings.getTier();
        TierProfile tierProfile = engine.getEffectiveTierProfile(selectedTier, settings);

        int elo = profile.getElo(selectedTier);
        int wins = profile.getWins(selectedTier);
        int losses = profile.getLosses(selectedTier);
        String totemLabel = settings.isInfiniteTotems() ? "Infinite" : String.valueOf(settings.getTotemsCount());
        int botCount = settings.getBotCount();
        boolean ranked = (botCount == 1 && selectedTier.isRanked());

        ModGuiContainer gui = new ModGuiContainer(player, 5);

        // Slot 4: Player Summary Badge
        gui.setButton(4, Items.PLAYER_HEAD, 1, "§6§l" + player.getScoreboardName() + " §8• §7Fighter Card",
                List.of(
                        "§7Selected Tier: " + formatTierLegacy(selectedTier) + " §8(" + tierProfile.getBotRating() + " Rating)",
                        "§7Fight Mode: §6§l1v" + botCount,
                        "§7Tier ELO: §e" + elo + " §8(" + wins + "W / " + losses + "L)",
                        "§7Win Streak: §a" + profile.getCurrentStreak() + " §8(Best: " + profile.getBestStreak() + ")",
                        "§7Queue Mode: " + (ranked ? "§aRanked Eligible" : "§6Custom / Unranked"),
                        "",
                        "§eClick to inspect full stats & streaks!"
                ),
                r -> openMyStatsMenu(player));

        // ================= ROW 1 (Slots 11, 13, 15): PRIMARY PLAY MODES =================
        // Slot 11: Select Bot Tier
        gui.setButton(11, getTierIconItem(selectedTier), 1, "§6§lBot Difficulty Tier",
                List.of(
                        "§7Current: " + formatTierLegacy(selectedTier),
                        "§7Bot Rating: §e" + tierProfile.getBotRating(),
                        "§8" + tierProfile.getDescription(),
                        "",
                        "§7Includes §aBeginner§7..§cCompetitive§7,",
                        "§4§l⚡ HACKER§7, §d§l⚙ Custom Bot §7& §f§l🎯 Dummy Bot§7!",
                        "",
                        "§e» Left-Click to switch bot difficulty!",
                        "§a» Right-Click to duel current tier now!"
                ),
                right -> {
                    if (right) {
                        playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f);
                        player.closeContainer();
                        startFight(player, null, 0);
                    } else {
                        openTierMenu(player);
                    }
                });

        // Slot 13: Start Fight
        gui.setButton(13, Items.END_CRYSTAL, 1, true, "§a§l▶ START 1v" + botCount + " DUEL",
                List.of(
                        "§7Opponent: §e" + botCount + "x " + formatTierLegacy(selectedTier),
                        "§7Mode: " + (ranked ? "§aRanked (Affects ELO)" : "§6Unranked (" + (botCount > 1 ? "1v" + botCount : selectedTier.getDisplayName()) + ")"),
                        "§7Armor: §b" + settings.getArmorTier().name() + " §8| §7Sword: §b" + settings.getSwordTier().name() + " S" + settings.getSwordSharpness(),
                        "§7Totems: §e" + totemLabel + " §8| §7Potions: " + onOff(settings.isEnablePotions()),
                        "",
                        "§a§l» Click to start fighting right now!"
                ),
                r -> {
                    playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f);
                    player.closeContainer();
                    startFight(player, null, 0);
                });

        // Slot 15: Dummy Bot Studio
        gui.setButton(15, Items.ARMOR_STAND, 1, "§f§l🎯 Dummy Bot Studio",
                List.of(
                        "§7Configure a customizable passive §fDummy Bot§7!",
                        "§7Movement: §b" + settings.getDummyMovement().getLabel(),
                        "§7Totems: §e" + settings.getDummyTotemMode().getLabel() + " §8(" + settings.getDummyRetotemTicks() + "t)",
                        "§7Supports §b/refill §7during fights!",
                        "",
                        "§e» Left-Click to configure Dummy Bot",
                        "§a» Right-Click to spawn Dummy Bot now!"
                ),
                right -> {
                    if (right) {
                        playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f);
                        player.closeContainer();
                        startFight(player, Tier.DUMMY, 0);
                    } else {
                        openDummyMenu(player);
                    }
                });

        // ================= ROW 2 (Slots 19, 21, 23, 25): CUSTOMIZATION & STUDIOS =================
        // Slot 19: 1vX Multi-Bot Mode
        gui.setButton(19, Items.WITHER_SKELETON_SKULL, Math.max(1, botCount), "§6§l⚔ 1vX Multi-Bot Mode (1v" + botCount + ")",
                List.of(
                        "§7Fight §e1 to 5 bots simultaneously§7!",
                        "§7Practice 1v2, 1v3, 1v4 & 1v5 outplays",
                        "§7against coordinated multi-bot squads.",
                        "",
                        "§7Current Count: §6§l1v" + botCount,
                        "",
                        "§e» Click to configure 1vX Multi-Bot fights!"
                ),
                r -> openMultiBotMenu(player));

        // Slot 21: Custom Bot Studio & HUD
        gui.setButton(21, Items.REPEATER, 1, "§d§l⚙ Custom Bot Studio & HUD",
                List.of(
                        "§7Build your own standalone §d⚙ Custom Bot§7!",
                        "§7Tune reaction ms, CPS, aim, crystal speed,",
                        "§7retotem delay, Speed Boost & Anti-KB",
                        "§7without modifying standard tiers!",
                        "§7Supports §b/refill §7during Custom Bot fights!",
                        "",
                        "§7Live Combat HUD: " + onOff(settings.isEnableCombatHud()),
                        "",
                        "§e» Click to open Custom Bot Studio!"
                ),
                r -> openTuningMenu(player));

        // Slot 23: Loadout & Presets
        gui.setButton(23, Items.TOTEM_OF_UNDYING, 1, "§b§lBot Loadout & Presets",
                List.of(
                        "§7Totems: §e" + totemLabel + " §8| §7Gear: §b" + settings.getArmorTier().name(),
                        "§7Crystals: " + onOff(settings.isEnableCrystals()) + " §8| §7Anchors: " + onOff(settings.isEnableAnchors()),
                        "§7Pearls: " + onOff(settings.isEnablePearls()) + " §8| §7Gapples: " + onOff(settings.isEnableGapples()),
                        "§7Potions: " + onOff(settings.isEnablePotions()) + " §8| §7Mirror Kit: " + onOff(settings.isMirrorKitToPlayer()),
                        "",
                        "§e» Click to edit gear or load 1-click presets!"
                ),
                r -> openLoadoutMenu(player));

        // Slot 25: Personal Kit & Inventory Editor
        gui.setButton(25, Items.ENDER_CHEST, 1, "§e§lPersonal Kit & Inventory Editor",
                List.of(
                        "§7Opens the interactive §6CPVP Kit Studio GUI§7!",
                        "§7Edit your full 36-slot inventory, hotbar & offhand:",
                        " §8• §fCrystals, Pearls, Totems, Obsidian",
                        " §8• §fRespawn Anchors & Glowstone",
                        " §8• §fNormal & Enchanted Golden Apples",
                        " §8• §fIron, Diamond & Netherite Swords",
                        " §8• §bDiamond & Netherite Armor Enchants!",
                        "",
                        "§e» Click to open Kit & Inventory GUI!"
                ),
                r -> openKitEditorMenu(player));

        // ================= ROW 3 (Slots 28, 30, 32, 34): DRILLS, FFA, ENCHANTS & STATS =================
        // Slot 28: Practice Drills
        gui.setButton(28, Items.RESPAWN_ANCHOR, 1, "§6§lPractice Drills (7 Customizable Modes)",
                List.of(
                        "§7Focused micro-skill training arenas:",
                        " §8• §cCrystal Speed §8& §bHit-Crystal Combo",
                        " §8• §6Anchor Trainer §8& §5Hole Fight",
                        " §8• §dPearl & Dodge §8& §aDouble-Hand",
                        " §8• §eTotem Swap §8(" + settings.getDrillTotemRounds() + " Swaps)",
                        "§7Speed: §b" + settings.getDrillIntensity().getLabel() + " §8| §7Timer: §b3s",
                        "",
                        "§e» Click to pick or customize drills!"
                ),
                r -> openDrillMenu(player));

        // Slot 30: Free-For-All (FFA) Sandbox Mode
        gui.setButton(30, Items.BEACON, 1, true, "§b§l▶ FREE-FOR-ALL (FFA) SANDBOX",
                List.of(
                        "§7Test out your custom kit & CPVP skills freely",
                        "§7without a bot! Fight other FFA players or",
                        "§7practice crystals, anchors, and pearl movement.",
                        "",
                        "§7Pre-start Timer: §b3s §8(Pre-placing locked)",
                        "§7Instant Refills: §b/refill §7anytime in FFA!",
                        "§7Arena Reset: §aAll blocks & inventory restore on exit",
                        "",
                        "§a§l» Click to enter FFA Sandbox!"
                ),
                r -> {
                    player.closeContainer();
                    startFfa(player);
                });

        // Slot 32: Direct 1-Click Armor Enchant Studio
        gui.setButton(32, Items.ENCHANTING_TABLE, 1, "§d§l✦ Armor Enchant Studio",
                List.of(
                        "§7Direct 1-click access to armor enchants:",
                        " §8• §bDiamond §8/ §5Netherite §7toggle",
                        " §8• §7Protection IV vs §6Blast Protection IV §7per piece",
                        " §8• §7Swift Sneak III, Feather Falling IV, Thorns & more",
                        "",
                        "§e» Click to open Armor Enchant Studio!"
                ),
                r -> openArmorEnchantMenu(player, false));

        // Slot 34: My Stats & ELO History
        gui.setButton(34, Items.NETHERITE_SWORD, 1, "§a§lMy Stats & ELO History",
                List.of(
                        "§7Check your ELO rating & W/L across all tiers,",
                        "§7win streaks, and drill Personal Bests.",
                        "",
                        "§7Tip: You can quick-launch tiers & drills inside!",
                        "",
                        "§e» Click to view your profile!"
                ),
                r -> openMyStatsMenu(player));

        // ================= ROW 4 (Slots 38, 40, 42): UTILITY BAR =================
        // Slot 38: Global Reset to Flagship Settings (opens Confirmation GUI, 1:1 with Paper ConfirmResetMenu)
        gui.setButton(38, Items.TNT, 1, "§c§l↺ Global Reset (Flagship Settings)",
                List.of(
                        "§7Resets §f§lEVERYTHING §7back to flagship defaults:",
                        " §8• §7Bot Tier, 1v1 Mode & Standard Meta Loadout",
                        " §8• §7Diamond/Netherite Armor Enchants",
                        " §8• §7Personal Kit & Inventory Layout",
                        " §8• §7Custom Bot Studio & Drill Customizations",
                        "",
                        "§e» Click to open Global Reset confirmation!"
                ),
                r -> openConfirmResetMenu(player));

        // Slot 40: Close Menu
        gui.setButton(40, Items.BARRIER, 1, "§c§l✖ Close Menu",
                List.of("§7Exit the CPVP Practice hub."),
                r -> player.closeContainer());

        // Slot 42: Commands & Quick Guide
        gui.setButton(42, Items.BOOK, 1, "§b§lCommands & Quick Guide",
                List.of(
                        "§7Prints clickable menu shortcuts & commands in chat:",
                        " §8• §f/cpvp tiers|loadout|custom|dummy|enchants",
                        " §8• §f/cpvp fight [tier] [count] §8& §f/cpvp 1vx",
                        " §8• §f/refill §8(FFA / Dummy / Custom fights)",
                        " §8• §f/cpvp drill [name|settings] §8& §f/cpvp kit",
                        "",
                        "§e» Click to print clickable guide in chat!"
                ),
                r -> {
                    player.closeContainer();
                    sendHelp(player);
                });

        gui.open("§6§lSuper CPVP Practice");
    }

    /**
     * 1-click Quick-Navigation top bar (slots 0..3 & 5..8, preserving slot 4 for the page header),
     * 1:1 with Paper {@code MenuNav.applyQuickNavBar}.
     */
    private void applyModQuickNavBar(ModGuiContainer gui, ServerPlayer player, String activeTab) {
        addModNavTab(gui, 0, Items.COMPASS, "§6§l« Hub", "§7Return to the Main Menu.", false, () -> openMainMenu(player));
        addModNavTab(gui, 1, Items.IRON_SWORD, "§6§lTiers", "§7Switch Bot Difficulty Tier.", "tiers".equals(activeTab), () -> openTierMenu(player));
        addModNavTab(gui, 2, Items.WITHER_SKELETON_SKULL, "§6§l1vX Multi", "§7Configure 1v1..1v5 Multi-Bot.", "multibot".equals(activeTab), () -> openMultiBotMenu(player));
        addModNavTab(gui, 3, Items.TOTEM_OF_UNDYING, "§b§lLoadout", "§7Totems, gear & 1-click presets.", "loadout".equals(activeTab), () -> openLoadoutMenu(player));
        addModNavTab(gui, 5, Items.REPEATER, "§d§lCustom AI", "§7Tune your standalone Custom Bot.", "custom".equals(activeTab), () -> openTuningMenu(player));
        addModNavTab(gui, 6, Items.ARMOR_STAND, "§f§lDummy Bot", "§7Configure Dummy movement & totems.", "dummy".equals(activeTab), () -> openDummyMenu(player));
        addModNavTab(gui, 7, Items.RESPAWN_ANCHOR, "§b§lDrills", "§77 customizable practice drills.", "drills".equals(activeTab), () -> openDrillMenu(player));
        addModNavTab(gui, 8, Items.ENDER_CHEST, "§e§lKit Editor", "§7Edit full 36-slot inventory & armor.", "kit".equals(activeTab), () -> openKitEditorMenu(player));
    }

    private static void addModNavTab(ModGuiContainer gui, int slot, Item icon, String title, String desc, boolean active, Runnable action) {
        gui.setButton(slot, icon, 1, active,
                (active ? "§a§l▸ " : "") + title,
                List.of(desc, "", active ? "§a§l✔ Viewing Now" : "§e» Click to switch"),
                active ? null : r -> action.run());
    }

    public void openConfirmResetMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        ModGuiContainer gui = new ModGuiContainer(player, 3);

        // Slot 11: Confirm Global Reset
        gui.setButton(11, ModVersionCompat.resolveConcrete(net.minecraft.world.item.DyeColor.LIME), 1,
                "§a§l✔ YES, RESET EVERYTHING",
                List.of(
                        "§7Restores all of your settings & kits to",
                        "§7Super CPVP Practice flagship defaults:",
                        " §8• §7Bot Tier (Intermediate), 1v1 Mode & Standard Meta Loadout",
                        " §8• §7Diamond/Netherite Armor Enchants",
                        " §8• §7Personal Kit & Inventory Layout",
                        " §8• §7Custom Bot Studio & Drill Customizations",
                        "",
                        "§a§l» Click to confirm Global Reset!"
                ),
                r -> {
                    resetPlayerEverything(uuid);
                    playModSound(player, "entity.player.levelup", 0.8f, 1.2f);
                    sendMsg(player, Component.literal("§a§l✔ GLOBAL RESET COMPLETE! §7All kit layouts, enchants, bot settings, custom AI, and drills have been restored to flagship defaults!"));
                    openMainMenu(player);
                });

        // Slot 13: Warning Info
        gui.setButton(13, Items.TNT, 1, "§c§l⚠ Are you sure?",
                List.of(
                        "§7This will reset your saved kit layout,",
                        "§7loadout presets, armor enchants, Custom Bot",
                        "§7Studio sliders, and drill settings.",
                        "",
                        "§a✔ Your ELO, Win Streaks & Drill PBs are SAFE",
                        "§a  and will NOT be erased!"
                ), null);

        // Slot 15: Cancel & Go Back
        gui.setButton(15, ModVersionCompat.resolveConcrete(net.minecraft.world.item.DyeColor.RED), 1,
                "§c§l✖ CANCEL (Go Back)",
                List.of(
                        "§7Keep all of your current settings,",
                        "§7custom kit layout, and tuning.",
                        "",
                        "§e» Click to return to the Main Menu"
                ),
                r -> openMainMenu(player));

        gui.open("§c§l⚠ Confirm Global Reset?");
    }

    public void resetPlayerEverything(UUID uuid) {
        engine.resetPlayerToFlagship(uuid);
        customKitLayouts.remove(uuid);
    }

    // ==================== 2. TIER MENU (1:1 WITH TierMenu.java) ====================

    public void openTierMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        BotSettings settings = engine.getSettings(uuid);
        PlayerProfile profile = engine.getProfile(uuid, player.getScoreboardName());
        Tier selected = settings.getTier();

        ModGuiContainer gui = new ModGuiContainer(player, 5);

        gui.setButton(4, Items.COMPASS, 1, "§6§lDifficulty Selection Guide",
                List.of(
                        "§7Current Tier: " + formatTierLegacy(selected) + " §8| §7Mode: §61v" + settings.getBotCount(),
                        "§7Left-Click a tier to select it.",
                        "§aRight-Click or Shift-Click to select & duel immediately!"
                ), null);

        Tier[] standardTiers = {
                Tier.BEGINNER, Tier.NOVICE, Tier.INTERMEDIATE,
                Tier.ADVANCED, Tier.EXPERT, Tier.COMPETITIVE, Tier.HACKER
        };
        for (int i = 0; i < standardTiers.length; i++) {
            final Tier tier = standardTiers[i];
            TierProfile tp = engine.getEffectiveTierProfile(tier, settings);
            boolean isSelected = (tier == selected);
            int elo = profile.getElo(tier);
            int wins = profile.getWins(tier);
            int losses = profile.getLosses(tier);

            List<String> lore = new ArrayList<>();
            lore.add("§8" + tp.getDescription());
            lore.add("");
            lore.add("§7Bot Rating: §e" + tp.getBotRating() + " §8| §7Your ELO: §b" + elo);
            lore.add("§7Record vs Tier: §a" + wins + "W §8/ §c" + losses + "L");
            lore.add("");
            lore.add("§6§lCombat Profile:");
            lore.add(" §8• §7Reaction Delay: §f" + tp.getReactionMinMs() + "-" + tp.getReactionMaxMs() + "ms");
            lore.add(" §8• §7Click Speed: §f" + tp.getCps() + " CPS §8| §7Aim: §f" + (int) Math.round(tp.getAimAccuracy() * 100) + "%");
            lore.add(" §8• §7Crystal Pace: §f" + tp.getCrystalSpeedTicks() + "t §8| §7Retotem: §f" + tp.getRetotemMinTicks() + "-" + tp.getRetotemMaxTicks() + "t");
            lore.add(" §8• §7Anchors: " + yesNo(tp.isUseAnchors()) + " §8| §7Pearls: " + yesNo(tp.isUsePearls()));
            lore.add(" §8• §7Behavior: §f" + getPlaystyleNote(tier));
            lore.add("");
            lore.add(isSelected ? "§a§l✔ CURRENTLY SELECTED" : "§e» Left-Click to select");
            lore.add("§b» Right / Shift-Click to fight now!");

            gui.setButton(STANDARD_TIER_SLOTS[i], getTierConcreteItem(tier), 1, isSelected,
                    (isSelected ? "§a§l★ " : "") + formatTierLegacy(tier) + " §8(" + tp.getBotRating() + ")",
                    lore,
                    right -> {
                        settings.setTier(tier);
                        engine.saveSettings(uuid);
                        if (right) {
                            playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f);
                            player.closeContainer();
                            startFight(player, tier, 0);
                        } else {
                            playModSound(player, "block.note_block.pling", 0.7f, 1.4f);
                            sendMsg(player, Component.literal("§7Bot difficulty set to " + formatTierLegacy(tier) + "§7."));
                            openTierMenu(player);
                        }
                    });
        }

        // Slot 20: Custom Bot Card
        TierProfile customTp = engine.getEffectiveTierProfile(Tier.CUSTOM, settings);
        boolean customSelected = (selected == Tier.CUSTOM);
        gui.setButtonWithMiddle(20, Items.COMPARATOR, 1, customSelected,
                (customSelected ? "§a§l★ " : "") + formatTierLegacy(Tier.CUSTOM) + " §8(Standalone AI)",
                List.of(
                        "§7Fight your own custom-designed bot!",
                        "§7Does not modify any standard tier.",
                        "",
                        "§6§lCurrent Custom Bot Stats:",
                        " §8• §7Reaction: §f" + customTp.getReactionMinMs() + "ms §8| §7CPS: §f" + customTp.getCps(),
                        " §8• §7Aim: §f" + (int) Math.round(customTp.getAimAccuracy() * 100) + "% §8| §7Crystal: §f" + customTp.getCrystalSpeedTicks() + "t",
                        " §8• §7Retotem: §f" + customTp.getRetotemMinTicks() + "t §8| §7Dummy Mode: §f"
                                + (settings.isCustomBotDummyMode() ? "ON" : "Off"),
                        "",
                        customSelected ? "§a§l✔ CURRENTLY SELECTED" : "§e» Left-Click to select Custom Bot",
                        "§d» Press Q / Middle-Click to open Custom Bot Studio",
                        "§b» Right / Shift-Click to fight Custom Bot now!"
                ),
                kind -> {
                    if (kind.isReset()) {
                        openTuningMenu(player);
                        return;
                    }
                    settings.setTier(Tier.CUSTOM);
                    engine.saveSettings(uuid);
                    if (kind.isRight() || kind.isShift()) {
                        playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f);
                        player.closeContainer();
                        startFight(player, Tier.CUSTOM, 0);
                    } else {
                        playModSound(player, "block.note_block.pling", 0.7f, 1.4f);
                        sendMsg(player, Component.literal("§7Bot opponent set to " + formatTierLegacy(Tier.CUSTOM) + "§7."));
                        openTierMenu(player);
                    }
                });

        // Slot 22: Dummy Bot Card
        boolean dummySelected = (selected == Tier.DUMMY);
        gui.setButtonWithMiddle(22, Items.ARMOR_STAND, 1, dummySelected,
                (dummySelected ? "§a§l★ " : "") + formatTierLegacy(Tier.DUMMY) + " §8(Practice Target)",
                List.of(
                        "§7Passive customizable practice target!",
                        "§7Stand still, wander mindlessly, strafe or",
                        "§7bunny-hop with custom totem & retotem speed.",
                        "",
                        "§6§lCurrent Dummy Settings:",
                        " §8• §7Movement: §b" + settings.getDummyMovement().getLabel(),
                        " §8• §7Totems: §e" + settings.getDummyTotemMode().getLabel() + " §8(" + settings.getDummyRetotemTicks() + "t)",
                        " §8• §7Hole: " + yesNo(settings.isDummySpawnInHole()) + " §8| §7Anti-KB: " + yesNo(settings.isDummyNoKnockback()),
                        "",
                        dummySelected ? "§a§l✔ CURRENTLY SELECTED" : "§e» Left-Click to select Dummy Bot",
                        "§f» Press Q / Middle-Click to open Dummy Bot Studio",
                        "§b» Right / Shift-Click to spawn Dummy Bot now!"
                ),
                kind -> {
                    if (kind.isReset()) {
                        openDummyMenu(player);
                        return;
                    }
                    settings.setTier(Tier.DUMMY);
                    engine.saveSettings(uuid);
                    if (kind.isRight() || kind.isShift()) {
                        playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f);
                        player.closeContainer();
                        startFight(player, Tier.DUMMY, 0);
                    } else {
                        playModSound(player, "block.note_block.pling", 0.7f, 1.4f);
                        sendMsg(player, Component.literal("§7Bot opponent set to " + formatTierLegacy(Tier.DUMMY) + "§7."));
                        openTierMenu(player);
                    }
                });

        // Slot 24: 1vX Multi-Bot Selector
        gui.setButton(24, Items.WITHER_SKELETON_SKULL, Math.max(1, settings.getBotCount()),
                "§6§l⚔ 1vX Multi-Bot Mode: 1v" + settings.getBotCount(),
                List.of(
                        "§7Fight 1 to 5 bots at the same time!",
                        "§7Current Count: §e" + settings.getBotCount() + " Bot" + (settings.getBotCount() == 1 ? "" : "s"),
                        "",
                        "§aLeft-Click: §7Open 1vX Multi-Bot Menu",
                        "§eRight-Click: §7Cycle 1v1 -> 1v5"
                ),
                right -> {
                    if (right) {
                        settings.setBotCount((settings.getBotCount() % 5) + 1);
                        engine.saveSettings(uuid);
                        openTierMenu(player);
                    } else {
                        openMultiBotMenu(player);
                    }
                });

        gui.setButton(39, Items.ARROW, 1, "§e§l« Back to Main Menu", List.of("§7Return to the hub."), r -> openMainMenu(player));
        gui.setButton(41, Items.END_CRYSTAL, 1, true, "§a§l▶ Start 1v" + settings.getBotCount() + " (" + selected.getDisplayName() + ")",
                List.of("§7Launch a duel with the selected tier."),
                r -> {
                    playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f);
                    player.closeContainer();
                    startFight(player, null, 0);
                });

        applyModQuickNavBar(gui, player, "tiers");
        gui.open("§6§lSelect Bot Difficulty Tier");
    }

    // ==================== 3. 1vX MULTI-BOT MENU (1:1 WITH MultiBotMenu.java) ====================

    public void openMultiBotMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        BotSettings settings = engine.getSettings(uuid);
        int currentCount = settings.getBotCount();
        Tier tier = settings.getTier();
        TierProfile tp = engine.getEffectiveTierProfile(tier, settings);
        String totemLabel = settings.isInfiniteTotems() ? "Infinite" : String.valueOf(settings.getTotemsCount());

        ModGuiContainer gui = new ModGuiContainer(player, 5);

        gui.setButton(4, Items.WITHER_SKELETON_SKULL, 1, "§6§l1vX Multi-Bot Gauntlet Mode",
                List.of(
                        "§7Fight up to §c§l5 bots simultaneously §7in one arena!",
                        "§7Bots spread out in an arc, flank from multiple",
                        "§7angles, and avoid friendly-fire crystal pops.",
                        "",
                        "§7Current Setup: §6§l1v" + currentCount + " §7vs " + formatTierLegacy(tier),
                        "§7Totems per Bot: §e" + totemLabel
                ), null);

        String[] titles = {"1v1 Standard Duel", "1v2 Twin Assault", "1v3 Triple Threat", "1v4 Quad Gank", "1v5 Five-Bot Gauntlet"};
        Item[] mats = {Items.IRON_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD, Items.END_CRYSTAL, Items.DRAGON_HEAD};
        int[] countSlots = {11, 12, 13, 14, 15};

        for (int i = 0; i < 5; i++) {
            final int count = i + 1;
            boolean selected = (currentCount == count);
            gui.setButton(countSlots[i], mats[i], count, selected,
                    (selected ? "§a§l★ " : "§6§l") + titles[i],
                    List.of(
                            "§7Spawns §e" + count + " " + formatTierLegacy(tier) + " §7bot" + (count == 1 ? "" : "s") + " at once.",
                            count == 1 ? "§aRanked ELO eligible (on standard tiers)." : "§bUnranked multi-bot survival & clutch training!",
                            "",
                            selected ? "§a§l✔ CURRENTLY SELECTED" : "§e» Left-Click to select 1v" + count,
                            "§b» Right / Shift-Click to start 1v" + count + " now!"
                    ),
                    right -> {
                        settings.setBotCount(count);
                        engine.saveSettings(uuid);
                        if (right) {
                            player.closeContainer();
                            startFight(player, null, count);
                        } else {
                            openMultiBotMenu(player);
                        }
                    });
        }

        gui.setButton(20, Items.COMPASS, 1, "§6§lBot Tier: " + formatTierLegacy(tier),
                List.of(
                        "§7Rating: §e" + tp.getBotRating() + " §8| §7CPS: §f" + tp.getCps(),
                        "§8" + tp.getDescription(),
                        "",
                        "§aLeft-Click: §7Next Tier",
                        "§cRight-Click: §7Open Full Tier Menu"
                ),
                right -> {
                    if (right) {
                        openTierMenu(player);
                    } else {
                        Tier[] vals = Tier.values();
                        settings.setTier(vals[(tier.ordinal() + 1) % vals.length]);
                        engine.saveSettings(uuid);
                        openMultiBotMenu(player);
                    }
                });

        gui.setButtonWithMiddle(22, Items.TOTEM_OF_UNDYING, 1, false, "§e§lTotems Per Bot: " + totemLabel,
                List.of(
                        "§7Tip: Lower totems per bot (e.g. 4-8) makes",
                        "§71v3 and 1v4 fights fast-paced & winnable!",
                        "",
                        "§aLeft-Click: §7+2 Totems §8(Shift: +8)",
                        "§cRight-Click: §7-2 Totems §8(Shift: -8)",
                        "§bPress Q / Middle-Click: §7Toggle Infinite Totems"
                ),
                kind -> {
                    if (kind.isReset()) {
                        settings.setInfiniteTotems(!settings.isInfiniteTotems());
                    } else {
                        settings.setInfiniteTotems(false);
                        int step = kind.isShift() ? 8 : 2;
                        settings.setTotemsCount(settings.getTotemsCount() + (kind.isRight() ? -step : step));
                    }
                    engine.saveSettings(uuid);
                    openMultiBotMenu(player);
                });

        gui.setButton(24, Items.REPEATER, 1, "§d§l⚙ Custom Bot Studio",
                List.of(
                        "§7Design your own custom AI bot and",
                        "§7fight a squad of Custom Bots in 1vX!",
                        "",
                        "§e» Click to open Custom Bot Studio"
                ),
                r -> openTuningMenu(player));

        gui.setButton(38, Items.ARROW, 1, "§e§l« Back to Main Menu", List.of("§7Return to the CPVP hub."), r -> openMainMenu(player));
        gui.setButton(40, Items.END_CRYSTAL, 1, true, "§a§l▶ START 1v" + currentCount + " FIGHT NOW",
                List.of(
                        "§7Opponent: §e" + currentCount + "x " + formatTierLegacy(tier),
                        "§7Totems per Bot: §e" + totemLabel,
                        "",
                        "§a§l» Click to launch battle!"
                ),
                r -> {
                    playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f);
                    player.closeContainer();
                    startFight(player, null, 0);
                });

        applyModQuickNavBar(gui, player, "multibot");
        gui.open("§6§l1vX Multi-Bot Arena");
    }

    // ==================== 4. BOT LOADOUT & PRESETS MENU (6 ROWS, 1:1 WITH LoadoutMenu.java) ====================

    public void openLoadoutMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        BotSettings settings = engine.getSettings(uuid);
        String totemLabel = settings.isInfiniteTotems() ? "Infinite" : String.valueOf(settings.getTotemsCount());

        ModGuiContainer gui = new ModGuiContainer(player, 6);

        gui.setButton(4, Items.ARMOR_STAND, 1, "§b§lCurrent Bot Equipment",
                List.of(
                        "§7Tier: " + formatTierLegacy(settings.getTier()) + " §8| §7Totems: §e" + totemLabel,
                        "§7Armor: §b" + settings.getArmorTier().name() + " §8| §7Sword: §b" + settings.getSwordTier().name() + " S" + settings.getSwordSharpness(),
                        "",
                        "§8Loadout changes save automatically."
                ), null);

        for (int i = 0; i < TOTEM_PRESETS.length; i++) {
            final int count = TOTEM_PRESETS[i];
            boolean sel = !settings.isInfiniteTotems() && settings.getTotemsCount() == count;
            gui.setButton(TOTEM_SLOTS[i], Items.TOTEM_OF_UNDYING, count, sel,
                    (sel ? "§a§l✔ " : "§e") + count + " Totems",
                    List.of("§7Sets bot inventory to §f" + count + " §7totems.", "", sel ? "§aCurrently selected" : "§e» Click to apply"),
                    r -> {
                        settings.setInfiniteTotems(false);
                        settings.setTotemsCount(count);
                        engine.saveSettings(uuid);
                        openLoadoutMenu(player);
                    });
        }

        gui.setButtonWithMiddle(15, Items.NAME_TAG, 1, false, "§6§lCustom Totems: " + totemLabel,
                List.of("§7Set any custom amount from §f0 §7to §f64§7.", "",
                        "§aLeft-Click: §7+1 §8| §cRight-Click: §7-1",
                        "§aShift-Left: §7+4 §8| §cShift-Right: §7-4"),
                kind -> {
                    settings.setInfiniteTotems(false);
                    int delta = kind.isShift() ? 4 : 1;
                    settings.setTotemsCount(settings.getTotemsCount() + (kind.isRight() ? -delta : delta));
                    engine.saveSettings(uuid);
                    openLoadoutMenu(player);
                });

        boolean inf = settings.isInfiniteTotems();
        gui.setButton(16, Items.NETHER_STAR, 1, inf,
                inf ? "§a§l✔ Infinite Totems: ON" : "§7§lInfinite Totems: OFF",
                List.of("§7Bot replenishes offhand totems endlessly.", "§7Great for practicing combos & high-speed pops!", "", "§e» Click to toggle"),
                r -> {
                    settings.setInfiniteTotems(!settings.isInfiniteTotems());
                    engine.saveSettings(uuid);
                    openLoadoutMenu(player);
                });

        // Row 2: Armor (19), Armor Enchants (20), Sword (21), Sharpness (23), Axe (25)
        gui.setButton(19, getArmorIconItem(settings.getArmorTier()), 1, "§b§lArmor Material: " + settings.getArmorTier().name(),
                List.of("§7Adjust bot armor durability & protection.", "", "§aLeft-Click: §7Next tier", "§cRight-Click: §7Previous tier"),
                right -> {
                    settings.setArmorTier(right ? settings.getArmorTier().previous() : settings.getArmorTier().next());
                    engine.saveSettings(uuid);
                    openLoadoutMenu(player);
                });

        gui.setButton(20, Items.ENCHANTING_TABLE, 1, "§d§l✦ Diamond/Netherite Armor Enchants",
                List.of(
                        "§7Customize Protection IV vs Blast Protection IV,",
                        "§7Unbreaking III, Mending, Feather Falling IV,",
                        "§7Depth Strider III & Swift Sneak III per piece.",
                        "",
                        "§a» Click to open Armor Enchant Studio"
                ),
                r -> openArmorEnchantMenu(player, false));

        gui.setButton(21, getSwordIconItem(settings.getSwordTier()), 1, "§b§lSword Material: " + settings.getSwordTier().name(),
                List.of("§7Choose the sword tier held by the bot.", "", "§aLeft-Click: §7Next tier", "§cRight-Click: §7Previous tier"),
                right -> {
                    settings.setSwordTier(right ? settings.getSwordTier().previous() : settings.getSwordTier().next());
                    engine.saveSettings(uuid);
                    openLoadoutMenu(player);
                });

        gui.setButton(23, Items.ENCHANTED_BOOK, 1, "§d§lSword Sharpness: Level " + settings.getSwordSharpness(),
                List.of("§7Enchantment level on the bot's sword §f(0 - 5)§7.", "", "§aLeft-Click: §7+1 Sharpness", "§cRight-Click: §7-1 Sharpness"),
                right -> {
                    int cur = settings.getSwordSharpness();
                    settings.setSwordSharpness(right ? (cur <= 0 ? 5 : cur - 1) : (cur >= 5 ? 0 : cur + 1));
                    engine.saveSettings(uuid);
                    openLoadoutMenu(player);
                });

        gui.setButton(25, Items.NETHERITE_AXE, 1, settings.isEnableAxe(),
                "§e§lShield-Break Axe: " + onOff(settings.isEnableAxe()),
                List.of("§7Allows the bot to swap to an axe to", "§7disable your shield when blocking.", "", "§e» Click to toggle"),
                r -> {
                    settings.setEnableAxe(!settings.isEnableAxe());
                    engine.saveSettings(uuid);
                    openLoadoutMenu(player);
                });

        // Row 3: Toggles (28..33)
        gui.setButton(28, Items.END_CRYSTAL, 1, settings.isEnableCrystals(), "§f§lEnd Crystals: " + onOff(settings.isEnableCrystals()),
                List.of("§7Enables obsidian + crystal combat & chaining.", "", "§e» Click to toggle"),
                r -> { settings.setEnableCrystals(!settings.isEnableCrystals()); engine.saveSettings(uuid); openLoadoutMenu(player); });

        gui.setButton(29, Items.ENCHANTED_GOLDEN_APPLE, 1, settings.isEnableGapples(), "§f§lEnchanted Gapples: " + onOff(settings.isEnableGapples()),
                List.of("§7Gives the bot God Apples for healing & fire res.", "", "§e» Click to toggle"),
                r -> { settings.setEnableGapples(!settings.isEnableGapples()); engine.saveSettings(uuid); openLoadoutMenu(player); });

        gui.setButton(30, Items.RESPAWN_ANCHOR, 1, settings.isEnableAnchors(), "§f§lRespawn Anchors: " + onOff(settings.isEnableAnchors()),
                List.of("§7Enables anchor + glowstone blasting (Intermediate+).", "", "§e» Click to toggle"),
                r -> { settings.setEnableAnchors(!settings.isEnableAnchors()); engine.saveSettings(uuid); openLoadoutMenu(player); });

        gui.setButton(31, Items.SPLASH_POTION, 1, settings.isEnablePotions(), "§6§lCombat Potions: " + onOff(settings.isEnablePotions()),
                List.of("§7Equips §bSpeed II §7& §cStrength II §7splash potions.", "", "§e» Click to toggle"),
                r -> { settings.setEnablePotions(!settings.isEnablePotions()); engine.saveSettings(uuid); openLoadoutMenu(player); });

        gui.setButton(32, Items.ENDER_PEARL, 1, settings.isEnablePearls(), "§f§lEnder Pearls: " + onOff(settings.isEnablePearls()),
                List.of("§7Enables aggro chasing & defensive pearl escapes.", "", "§e» Click to toggle"),
                r -> { settings.setEnablePearls(!settings.isEnablePearls()); engine.saveSettings(uuid); openLoadoutMenu(player); });

        gui.setButton(33, Items.ENDER_CHEST, 1, settings.isMirrorKitToPlayer(), "§f§lMirror Player Kit: " + onOff(settings.isMirrorKitToPlayer()),
                List.of("§7Matches your own CPVP armor & loadout scale.", "", "§e» Click to toggle"),
                r -> { settings.setMirrorKitToPlayer(!settings.isMirrorKitToPlayer()); engine.saveSettings(uuid); openLoadoutMenu(player); });

        // Row 4: Presets (38, 39, 41, 42)
        gui.setButton(38, Items.NETHERITE_CHESTPLATE, 1, "§6§l★ Preset: Standard Meta",
                List.of("§7Full Netherite (Sharp V), §e24 Totems§7,", "§7Crystals, Anchors, Pearls, Gapples & Potions.", "", "§e» Click to load preset"),
                r -> { settings.applyStandardMetaPreset(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.2f); openLoadoutMenu(player); });

        gui.setButton(39, Items.OBSIDIAN, 1, "§d§l★ Preset: Flat Crystal Only",
                List.of("§7Standard Meta kit (§e24 Totems§7) with", "§cAnchors disabled §7— pure crystal + pearl.", "", "§e» Click to load preset"),
                r -> { settings.applyFlatCrystalPreset(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.2f); openLoadoutMenu(player); });

        gui.setButton(41, Items.APPLE, 1, "§a§l★ Preset: Endurance Marathon",
                List.of("§7Standard Meta gear with §e48 Totems", "§7for extended drain & stamina training.", "", "§e» Click to load preset"),
                r -> { settings.applyEndurancePreset(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.2f); openLoadoutMenu(player); });

        gui.setButton(42, Items.DIAMOND_SWORD, 1, "§b§l★ Preset: Sword & Pearl",
                List.of("§7Full Diamond (Sharp V), §e8 Totems§7,", "§7Pearls, Gapples & Potions — §cno Crystals/Anchors§7.", "", "§e» Click to load preset"),
                r -> { settings.applySwordPearlPreset(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.2f); openLoadoutMenu(player); });

        // Bottom Controls: 47 (Back), 49 (Global Reset -> Confirmation), 51 (Start Fight)
        gui.setButton(47, Items.ARROW, 1, "§e§l« Back to Main Menu", List.of("§7Return to the hub."), r -> openMainMenu(player));
        gui.setButton(49, Items.TNT, 1, "§c§l↺ Global Reset (Flagship Settings)",
                List.of("§7Resets §feverything §7back to flagship defaults!", "", "§e» Click to open Global Reset confirmation!"),
                r -> openConfirmResetMenu(player));
        gui.setButton(51, Items.END_CRYSTAL, 1, true, "§a§l▶ Start Fight",
                List.of("§7Fight with this loadout immediately!"),
                r -> { player.closeContainer(); startFight(player, null, 0); });

        applyModQuickNavBar(gui, player, "loadout");
        gui.open("§b§lBot Loadout & Presets");
    }

    // ==================== 5. ARMOR ENCHANT MENU (6 ROWS, 1:1 WITH ArmorEnchantMenu.java) ====================

    public void openArmorEnchantMenu(ServerPlayer player, boolean returnToKitEditor) {
        UUID uuid = getUuid(player);
        BotSettings settings = engine.getSettings(uuid);
        BotSettings.ArmorTier displayTier = (settings.getArmorTier() == BotSettings.ArmorTier.DIAMOND
                || settings.getArmorTier() == BotSettings.ArmorTier.NETHERITE)
                ? settings.getArmorTier() : BotSettings.ArmorTier.NETHERITE;
        boolean diamond = (displayTier == BotSettings.ArmorTier.DIAMOND);

        ModGuiContainer gui = new ModGuiContainer(player, 6);

        gui.setButton(4, diamond ? Items.DIAMOND_CHESTPLATE : Items.NETHERITE_CHESTPLATE, 1,
                "§b§lArmor Material: " + displayTier.name(),
                List.of("§7Switch between §bDIAMOND §7and §5NETHERITE", "§7armor for your kit & bot loadouts.", "", "§e» Click to switch Diamond / Netherite"),
                r -> {
                    settings.setArmorTier(diamond ? BotSettings.ArmorTier.NETHERITE : BotSettings.ArmorTier.DIAMOND);
                    engine.saveSettings(uuid);
                    if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings);
                    openArmorEnchantMenu(player, returnToKitEditor);
                });

        gui.setButton(10, diamond ? Items.DIAMOND_HELMET : Items.NETHERITE_HELMET, 1, true,
                "§f§l" + displayTier.name() + " Helmet",
                armorPieceLore(settings.isBlastProtHelmet(), settings),
                r -> { settings.setBlastProtHelmet(!settings.isBlastProtHelmet()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        gui.setButton(12, diamond ? Items.DIAMOND_CHESTPLATE : Items.NETHERITE_CHESTPLATE, 1, true,
                "§f§l" + displayTier.name() + " Chestplate",
                armorPieceLore(settings.isBlastProtChestplate(), settings),
                r -> { settings.setBlastProtChestplate(!settings.isBlastProtChestplate()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        gui.setButton(14, diamond ? Items.DIAMOND_LEGGINGS : Items.NETHERITE_LEGGINGS, 1, true,
                "§f§l" + displayTier.name() + " Leggings",
                armorPieceLore(settings.isBlastProtLeggings(), settings),
                r -> { settings.setBlastProtLeggings(!settings.isBlastProtLeggings()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        gui.setButton(16, diamond ? Items.DIAMOND_BOOTS : Items.NETHERITE_BOOTS, 1, true,
                "§f§l" + displayTier.name() + " Boots",
                armorPieceLore(settings.isBlastProtBoots(), settings),
                r -> { settings.setBlastProtBoots(!settings.isBlastProtBoots()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        // Row 2: Secondary Enchants (19..25)
        gui.setButton(19, settings.isHelmetAquaRespiration() ? Items.ENCHANTED_BOOK : Items.BOOK, 1,
                "§d§lHelmet: Aqua Affinity & Respiration III: " + onOff(settings.isHelmetAquaRespiration()),
                List.of("§7Adds §bAqua Affinity I §7& §bRespiration III §7to Helmet.", "", "§e» Click to toggle"),
                r -> { settings.setHelmetAquaRespiration(!settings.isHelmetAquaRespiration()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        gui.setButton(20, settings.isArmorUnbreaking() ? Items.ENCHANTED_BOOK : Items.BOOK, 1,
                "§d§lAll Pieces: Unbreaking III: " + onOff(settings.isArmorUnbreaking()),
                List.of("§7Adds §bUnbreaking III §7to all 4 armor pieces.", "", "§e» Click to toggle"),
                r -> { settings.setArmorUnbreaking(!settings.isArmorUnbreaking()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        gui.setButton(21, settings.isArmorMending() ? Items.ENCHANTED_BOOK : Items.BOOK, 1,
                "§d§lAll Pieces: Mending: " + onOff(settings.isArmorMending()),
                List.of("§7Adds §bMending I §7to repair armor with XP bottles.", "", "§e» Click to toggle"),
                r -> { settings.setArmorMending(!settings.isArmorMending()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        gui.setButton(22, settings.isLeggingsSwiftSneak() ? Items.ENCHANTED_BOOK : Items.BOOK, 1,
                "§d§lLeggings: Swift Sneak III: " + onOff(settings.isLeggingsSwiftSneak()),
                List.of("§7Adds §bSwift Sneak III §7for fast crouch-crystal movement.", "", "§e» Click to toggle"),
                r -> { settings.setLeggingsSwiftSneak(!settings.isLeggingsSwiftSneak()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        gui.setButton(23, settings.isBootsFeatherFalling() ? Items.ENCHANTED_BOOK : Items.BOOK, 1,
                "§d§lBoots: Feather Falling IV: " + onOff(settings.isBootsFeatherFalling()),
                List.of("§7Adds §bFeather Falling IV §7to reduce pearl & fall damage.", "", "§e» Click to toggle"),
                r -> { settings.setBootsFeatherFalling(!settings.isBootsFeatherFalling()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        gui.setButton(24, settings.isBootsDepthStrider() ? Items.ENCHANTED_BOOK : Items.BOOK, 1,
                "§d§lBoots: Depth Strider III: " + onOff(settings.isBootsDepthStrider()),
                List.of("§7Adds §bDepth Strider III §7for water mobility.", "", "§e» Click to toggle"),
                r -> { settings.setBootsDepthStrider(!settings.isBootsDepthStrider()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        gui.setButton(25, settings.isArmorThorns() ? Items.ENCHANTED_BOOK : Items.BOOK, 1,
                "§d§lAll Pieces: Thorns III: " + onOff(settings.isArmorThorns()),
                List.of("§7Toggles §bThorns III §7on all armor pieces.", "", "§e» Click to toggle"),
                r -> { settings.setArmorThorns(!settings.isArmorThorns()); engine.saveSettings(uuid); if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings); openArmorEnchantMenu(player, returnToKitEditor); });

        // Row 3: Protection Presets (29, 31, 33)
        gui.setButton(29, Items.TOTEM_OF_UNDYING, 1, "§6§l★ Preset: Standard CPVP Meta",
                List.of("§7Prot IV Helmet, Chestplate & Boots", "§7+ §6Blast Protection IV Leggings", "§7+ Max utility enchantments (No Thorns).", "", "§e» Click to apply preset"),
                r -> {
                    settings.setBlastProtHelmet(false);
                    settings.setBlastProtChestplate(false);
                    settings.setBlastProtLeggings(true);
                    settings.setBlastProtBoots(false);
                    settings.setArmorUnbreaking(true);
                    settings.setArmorMending(true);
                    settings.setBootsFeatherFalling(true);
                    settings.setBootsDepthStrider(true);
                    settings.setLeggingsSwiftSneak(true);
                    settings.setHelmetAquaRespiration(true);
                    settings.setArmorThorns(false);
                    engine.saveSettings(uuid);
                    if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings);
                    playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.2f);
                    openArmorEnchantMenu(player, returnToKitEditor);
                });

        gui.setButton(31, Items.END_CRYSTAL, 1, "§c§l★ Preset: Double Blast Prot (2/2)",
                List.of("§7Prot IV Helmet & Chestplate", "§7+ §6Blast Protection IV Leggings & Boots§7.", "", "§e» Click to apply preset"),
                r -> {
                    settings.setBlastProtHelmet(false);
                    settings.setBlastProtChestplate(false);
                    settings.setBlastProtLeggings(true);
                    settings.setBlastProtBoots(true);
                    engine.saveSettings(uuid);
                    if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings);
                    playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.2f);
                    openArmorEnchantMenu(player, returnToKitEditor);
                });

        gui.setButton(33, Items.DIAMOND_SWORD, 1, "§b§l★ Preset: Full Protection IV (4/4)",
                List.of("§7Protection IV on all 4 armor pieces", "§7for maximum sword & melee damage reduction.", "", "§e» Click to apply preset"),
                r -> {
                    settings.setBlastProtHelmet(false);
                    settings.setBlastProtChestplate(false);
                    settings.setBlastProtLeggings(false);
                    settings.setBlastProtBoots(false);
                    engine.saveSettings(uuid);
                    if (isPlayerInKitEditor(player)) refreshKitEditorArmor(player, settings);
                    playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.2f);
                    openArmorEnchantMenu(player, returnToKitEditor);
                });

        gui.setButton(49, Items.ARROW, 1, "§e§l« Back to " + (returnToKitEditor ? "Kit & Inventory Editor" : "Loadout Menu"),
                List.of("§7Return with your saved armor enchantments."),
                r -> {
                    if (returnToKitEditor) {
                        kitEditorTransitioning.add(uuid);
                        openKitEditorMenu(player);
                    } else {
                        openLoadoutMenu(player);
                    }
                });

        if (!returnToKitEditor) {
            applyModQuickNavBar(gui, player, "");
        }
        if (returnToKitEditor) kitEditorTransitioning.add(uuid);
        try {
            gui.open("§b§lDiamond & Netherite Armor Enchants");
        } finally {
            if (returnToKitEditor) kitEditorTransitioning.remove(uuid);
        }
    }

    private List<String> armorPieceLore(boolean blastProt, BotSettings settings) {
        return List.of(
                "§7Primary Enchant: " + (blastProt ? "§6Blast Protection IV" : "§bProtection IV"),
                "§7Unbreaking III: " + onOff(settings.isArmorUnbreaking()) + " §8| §7Mending: " + onOff(settings.isArmorMending()),
                "",
                "§e» Click to toggle Protection IV / Blast Protection IV"
        );
    }

    // ==================== 6. KIT & INVENTORY EDITOR MENU (6 ROWS, 1:1 WITH KitEditorMenu.java & KitEditorSession.java) ====================

    public boolean isPlayerInKitEditor(ServerPlayer player) {
        return player != null && kitEditorSnapshots.containsKey(getUuid(player));
    }

    public Map<Integer, ModKitSlot> getOrLoadCustomKitLayout(UUID uuid) {
        Map<Integer, ModKitSlot> mem = customKitLayouts.get(uuid);
        if (mem != null) return mem;
        String raw = engine.loadCustomKitData(uuid);
        if (raw == null || raw.isEmpty()) return null;
        Map<Integer, ModKitSlot> parsed = new HashMap<>();
        for (String part : raw.split(";")) {
            String[] kv = part.split(":");
            if (kv.length == 2) {
                try {
                    parsed.put(Integer.parseInt(kv[0]), ModKitSlot.valueOf(kv[1]));
                } catch (Exception ignored) {}
            }
        }
        if (!parsed.isEmpty()) {
            customKitLayouts.put(uuid, parsed);
            return parsed;
        }
        return null;
    }

    private void persistPlayerInventoryAsCustomKit(ServerPlayer player) {
        UUID uuid = getUuid(player);
        Map<Integer, ModKitSlot> layout = new HashMap<>();
        Inventory inv = player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack st = inv.getItem(i);
            layout.put(i, classifyModItem(st));
        }
        ItemStack off = ((LivingEntity) player).getOffhandItem();
        layout.put(ModKitSlot.OFFHAND_SLOT, classifyModItem(off));

        customKitLayouts.put(uuid, layout);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, ModKitSlot> e : layout.entrySet()) {
            if (sb.length() > 0) sb.append(";");
            sb.append(e.getKey()).append(":").append(e.getValue().name());
        }
        engine.saveCustomKitData(uuid, sb.toString());
    }

    private static ModKitSlot classifyModItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return ModKitSlot.EMPTY;
        Item it = stack.getItem();
        if (it == Items.IRON_SWORD) return ModKitSlot.IRON_SWORD;
        if (it == Items.DIAMOND_SWORD) return ModKitSlot.DIAMOND_SWORD;
        if (it == Items.NETHERITE_SWORD) return ModKitSlot.NETHERITE_SWORD;
        if (it == Items.WOODEN_SWORD || it == Items.STONE_SWORD || it == Items.GOLDEN_SWORD) return ModKitSlot.SWORD;
        if (it == Items.NETHERITE_AXE || it == Items.DIAMOND_AXE) return ModKitSlot.AXE;
        if (it == Items.END_CRYSTAL) return ModKitSlot.CRYSTAL;
        if (it == Items.OBSIDIAN) return ModKitSlot.OBSIDIAN;
        if (it == Items.ENCHANTED_GOLDEN_APPLE) return ModKitSlot.GAPPLE;
        if (it == Items.GOLDEN_APPLE) return ModKitSlot.GOLDEN_APPLE;
        if (it == Items.ENDER_PEARL) return ModKitSlot.PEARL;
        if (it == Items.RESPAWN_ANCHOR) return ModKitSlot.ANCHOR;
        if (it == Items.GLOWSTONE) return ModKitSlot.GLOWSTONE;
        if (it == Items.EXPERIENCE_BOTTLE) return ModKitSlot.XP_BOTTLE;
        if (it == Items.TOTEM_OF_UNDYING) return ModKitSlot.TOTEM;
        if (it == Items.SPLASH_POTION) {
            try {
                PotionContents pc = ModVersionCompat.getDataComponent(stack, DataComponents.POTION_CONTENTS);
                Holder<net.minecraft.world.item.alchemy.Potion> strPot = ModVersionCompat.getStrongStrengthPotion();
                if (pc != null && strPot != null && pc.is(strPot)) {
                    return ModKitSlot.POTION_STRENGTH;
                }
            } catch (Throwable ignored) {}
            return ModKitSlot.POTION_SPEED;
        }
        return ModKitSlot.EMPTY;
    }

    public void saveKitEditorFromCommand(ServerPlayer player) {
        UUID uuid = getUuid(player);
        if (!kitEditorSnapshots.containsKey(uuid)) {
            sendMsg(player, Component.literal("§cYou are not in a kit editing session. Run /cpvp kit edit first."));
            return;
        }
        kitEditorTransitioning.add(uuid);
        try {
            persistPlayerInventoryAsCustomKit(player);
            if (player.containerMenu != null) player.containerMenu.setCarried(ItemStack.EMPTY);
            SavedModInventory snap = kitEditorSnapshots.remove(uuid);
            player.closeContainer();
            if (snap != null) snap.restore(player);
            syncPlayerInventory(player);
            playModSound(player, "entity.player.levelup", 0.75f, 1.25f);
            sendMsg(player, Component.literal("§aCustom kit layout saved successfully!"));
        } finally {
            kitEditorTransitioning.remove(uuid);
        }
    }

    public void cancelKitEditorFromCommand(ServerPlayer player) {
        UUID uuid = getUuid(player);
        if (!kitEditorSnapshots.containsKey(uuid)) {
            sendMsg(player, Component.literal("§cYou are not in a kit editing session."));
            return;
        }
        kitEditorTransitioning.add(uuid);
        try {
            if (player.containerMenu != null) player.containerMenu.setCarried(ItemStack.EMPTY);
            SavedModInventory snap = kitEditorSnapshots.remove(uuid);
            player.closeContainer();
            if (snap != null) snap.restore(player);
            syncPlayerInventory(player);
            playModSound(player, "block.note_block.bass", 0.7f, 0.9f);
            sendMsg(player, Component.literal("§eKit editing cancelled. Inventory restored."));
        } finally {
            kitEditorTransitioning.remove(uuid);
        }
    }

    public void resetCustomKitOnly(ServerPlayer player) {
        UUID uuid = getUuid(player);
        customKitLayouts.remove(uuid);
        engine.saveCustomKitData(uuid, null);
        if (kitEditorSnapshots.containsKey(uuid)) {
            equipKitOnNmsPlayer(player, engine.getSettings(uuid), null, true, true);
        }
        playModSound(player, "entity.experience_orb.pickup", 0.7f, 1.1f);
        sendMsg(player, Component.literal("§eKit layout reset to default."));
    }

    private void refreshKitEditorArmor(ServerPlayer player, BotSettings s) {
        HolderGetter<Enchantment> enchLookup = ModVersionCompat.getEnchantmentLookup(player);
        BotSettings.ArmorTier aTier = (s.getArmorTier() != null && s.getArmorTier() != BotSettings.ArmorTier.NONE)
                ? s.getArmorTier() : BotSettings.ArmorTier.NETHERITE;
        player.setItemSlot(EquipmentSlot.HEAD, createArmorPiece(aTier, EquipmentSlot.HEAD, s.isBlastProtHelmet(), s, enchLookup));
        player.setItemSlot(EquipmentSlot.CHEST, createArmorPiece(aTier, EquipmentSlot.CHEST, s.isBlastProtChestplate(), s, enchLookup));
        player.setItemSlot(EquipmentSlot.LEGS, createArmorPiece(aTier, EquipmentSlot.LEGS, s.isBlastProtLeggings(), s, enchLookup));
        player.setItemSlot(EquipmentSlot.FEET, createArmorPiece(aTier, EquipmentSlot.FEET, s.isBlastProtBoots(), s, enchLookup));
        syncPlayerInventory(player);
    }

    public void openKitEditorMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        if (activeSessions.containsKey(uuid)) {
            sendMsg(player, Component.literal("§cCannot open Kit Editor during an active fight, drill, or FFA session!"));
            return;
        }
        BotSettings settings = engine.getSettings(uuid);
        int sharp = settings.getSwordSharpness();

        if (!kitEditorSnapshots.containsKey(uuid)) {
            kitEditorSnapshots.put(uuid, new SavedModInventory(player));
            equipKitOnNmsPlayer(player, settings, getOrLoadCustomKitLayout(uuid), true, true);
        }

        ModGuiContainer gui = new ModGuiContainer(player, 6);
        gui.setAllowPlayerInventoryEdits(true);

        gui.setButton(4, Items.ENDER_CHEST, 1, "§6§lInteractive Kit & Inventory Editor",
                List.of(
                        "§71. Click any §bCPVP Palette Item §7below to grab it",
                        "§7   (or §eShift-Click §7to add straight to your inventory).",
                        "§72. Freely drag & arrange items in your §fHotbar & Inventory §7below!",
                        "§73. Customize §bDiamond / Netherite Armor Enchants §7in Row 4.",
                        "§74. Click §a§l✔ Save Kit & Exit §7(or close menu) to save!"
                ), null);

        HolderGetter<Enchantment> enchLookup = ModVersionCompat.getEnchantmentLookup(player);

        // Row 1: Core CPVP Items Palette (10..16)
        addKitPaletteStackButton(gui, player, 10, new ItemStack(Items.END_CRYSTAL, 64), "§d§lEnd Crystals (x64)", "§7Primary CPVP explosive.");
        addKitPaletteStackButton(gui, player, 11, new ItemStack(Items.OBSIDIAN, 64), "§5§lObsidian (x64)", "§7Crystal base & blast-shield surround block.");
        addKitPaletteStackButton(gui, player, 12, new ItemStack(Items.RESPAWN_ANCHOR, 64), "§6§lRespawn Anchors (x64)", "§7Overworld high-damage anchor explosive.");
        addKitPaletteStackButton(gui, player, 13, new ItemStack(Items.GLOWSTONE, 64), "§e§lGlowstone Blocks (x64)", "§7Used to charge Respawn Anchors.");
        addKitPaletteStackButton(gui, player, 14, new ItemStack(Items.ENDER_PEARL, 16), "§3§lEnder Pearls (x16)", "§7Essential for aggressive gap-closing & escapes.");
        addKitPaletteStackButton(gui, player, 15, new ItemStack(Items.TOTEM_OF_UNDYING, 1), "§e§lTotem of Undying", "§7Click to grab or use §6Fill Totems §7below.");
        addKitPaletteStackButton(gui, player, 16, new ItemStack(Items.GOLDEN_APPLE, 64), "§e§lNormal Golden Apples (x64)", "§7Standard Golden Apples for absorption & regen.");

        // Row 2: Swords, Gapples & Utility Palette (19..25 — slot 26 stays black glass border 1:1 with Paper KitEditorMenu!)
        addKitPaletteStackButton(gui, player, 19, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 64), "§d§lEnchanted Golden Apples (x64)", "§7God Apples with Resistance, Fire Res & Regen II.");
        addKitPaletteStackButton(gui, player, 20, buildConfiguredStack(Items.IRON_SWORD, settings, enchLookup), "§f§lIron Sword (Sharpness " + sharp + ")", "§7Unbreakable Iron Sword with your Sharpness level.");
        addKitPaletteStackButton(gui, player, 21, buildConfiguredStack(Items.DIAMOND_SWORD, settings, enchLookup), "§b§lDiamond Sword (Sharpness " + sharp + ")", "§7Unbreakable Diamond Sword with your Sharpness level.");
        addKitPaletteStackButton(gui, player, 22, buildConfiguredStack(Items.NETHERITE_SWORD, settings, enchLookup), "§5§lNetherite Sword (Sharpness " + sharp + ")", "§7Unbreakable Netherite Sword with your Sharpness level.");
        addKitPaletteStackButton(gui, player, 23, buildConfiguredStack(Items.NETHERITE_AXE, settings, enchLookup), "§6§lNetherite Axe (Eff V)", "§7Disables opponent shields on hit.");
        addKitPaletteStackButton(gui, player, 24, new ItemStack(Items.EXPERIENCE_BOTTLE, 64), "§a§lBottles o' Enchanting (x64)", "§7Mends armor durability mid-fight.");
        gui.setButtonFull(25, createModSplashPotion(true), false, "§b§lSplash Potions (Speed II / Strength II)",
                List.of(
                        "§7Grab combat splash potions for your inventory:",
                        "§aLeft-Click: §7Splash Speed II",
                        "§cRight-Click: §7Splash Strength II",
                        "§eShift-Click: §7Add directly to inventory"
                ),
                kind -> giveKitPaletteItem(player, createModSplashPotion(!kind.isRight()), kind.isShift()));

        // Row 3: Diamond & Netherite Armor & Enchants (28..34)
        BotSettings.ArmorTier aTier = (settings.getArmorTier() == BotSettings.ArmorTier.DIAMOND
                || settings.getArmorTier() == BotSettings.ArmorTier.NETHERITE)
                ? settings.getArmorTier() : BotSettings.ArmorTier.NETHERITE;
        boolean diamond = (aTier == BotSettings.ArmorTier.DIAMOND);

        gui.setButton(28, diamond ? Items.DIAMOND : Items.NETHERITE_INGOT, 1, "§b§lArmor Tier: " + aTier.name(),
                List.of("§7Switch between §bDIAMOND §7and §5NETHERITE §7armor.", "", "§e» Click to switch tier"),
                r -> {
                    settings.setArmorTier(diamond ? BotSettings.ArmorTier.NETHERITE : BotSettings.ArmorTier.DIAMOND);
                    engine.saveSettings(uuid);
                    refreshKitEditorArmor(player, settings);
                    openKitEditorMenu(player);
                });

        gui.setButton(29, diamond ? Items.DIAMOND_HELMET : Items.NETHERITE_HELMET, 1, true, "§f§l" + aTier.name() + " Helmet",
                armorPieceLore(settings.isBlastProtHelmet(), settings),
                right -> {
                    if (right) openArmorEnchantMenu(player, true);
                    else { settings.setBlastProtHelmet(!settings.isBlastProtHelmet()); engine.saveSettings(uuid); refreshKitEditorArmor(player, settings); openKitEditorMenu(player); }
                });

        gui.setButton(30, diamond ? Items.DIAMOND_CHESTPLATE : Items.NETHERITE_CHESTPLATE, 1, true, "§f§l" + aTier.name() + " Chestplate",
                armorPieceLore(settings.isBlastProtChestplate(), settings),
                right -> {
                    if (right) openArmorEnchantMenu(player, true);
                    else { settings.setBlastProtChestplate(!settings.isBlastProtChestplate()); engine.saveSettings(uuid); refreshKitEditorArmor(player, settings); openKitEditorMenu(player); }
                });

        gui.setButton(31, diamond ? Items.DIAMOND_LEGGINGS : Items.NETHERITE_LEGGINGS, 1, true, "§f§l" + aTier.name() + " Leggings",
                armorPieceLore(settings.isBlastProtLeggings(), settings),
                right -> {
                    if (right) openArmorEnchantMenu(player, true);
                    else { settings.setBlastProtLeggings(!settings.isBlastProtLeggings()); engine.saveSettings(uuid); refreshKitEditorArmor(player, settings); openKitEditorMenu(player); }
                });

        gui.setButton(32, diamond ? Items.DIAMOND_BOOTS : Items.NETHERITE_BOOTS, 1, true, "§f§l" + aTier.name() + " Boots",
                armorPieceLore(settings.isBlastProtBoots(), settings),
                right -> {
                    if (right) openArmorEnchantMenu(player, true);
                    else { settings.setBlastProtBoots(!settings.isBlastProtBoots()); engine.saveSettings(uuid); refreshKitEditorArmor(player, settings); openKitEditorMenu(player); }
                });

        gui.setButton(33, Items.ENCHANTING_TABLE, 1, "§d§l✦ Customize Armor Enchantments",
                List.of("§7Configure Protection IV vs Blast Protection IV,", "§7Unbreaking III, Mending, Feather Falling IV,", "§7Depth Strider III, Swift Sneak III & Thorns III!", "", "§a» Click to open Armor Enchantment Studio"),
                r -> openArmorEnchantMenu(player, true));

        gui.setButton(34, Items.ENCHANTED_BOOK, 1, "§6§lSword Sharpness: Level " + sharp,
                List.of("§7Adjust Sharpness §f(0 - 5) §7on swords.", "", "§aLeft-Click: §7+1 §8| §cRight-Click: §7-1"),
                right -> {
                    settings.setSwordSharpness(right ? (sharp <= 0 ? 5 : sharp - 1) : (sharp >= 5 ? 0 : sharp + 1));
                    engine.saveSettings(uuid);
                    openKitEditorMenu(player);
                });

        // Bottom Controls: 45 (Cancel), 47 (Reset Default), 48 (Fill Totems), 50 (Offhand), 51 (Trash/Clear), 53 (Save & Exit)
        gui.setButton(45, ModVersionCompat.resolveTerracotta(net.minecraft.world.item.DyeColor.RED), 1, "§c§l✖ Cancel & Discard",
                List.of("§7Discard unsaved changes and restore", "§7your original survival inventory."),
                r -> cancelKitEditorFromCommand(player));

        gui.setButton(47, Items.CLOCK, 1, "§e§l↺ Reset to Default Kit",
                List.of("§7Resets your inventory & hotbar to the", "§7standard CPVP meta layout."),
                r -> {
                    resetCustomKitOnly(player);
                    openKitEditorMenu(player);
                });

        gui.setButton(48, Items.TOTEM_OF_UNDYING, 1, true, "§6§l⚡ Fill Empty Slots with Totems",
                List.of("§7Instantly fills every empty slot in your", "§7inventory, hotbar & offhand with Totems!"),
                r -> {
                    for (int i = 0; i < 36; i++) {
                        if (player.getInventory().getItem(i).isEmpty()) {
                            player.getInventory().setItem(i, new ItemStack(Items.TOTEM_OF_UNDYING));
                        }
                    }
                    if (((LivingEntity) player).getOffhandItem().isEmpty()) {
                        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                    }
                    playModSound(player, "item.armor.equip_gold", 0.8f, 1.3f);
                    openKitEditorMenu(player);
                });

        Item curOff = ((LivingEntity) player).getOffhandItem().isEmpty() ? Items.TOTEM_OF_UNDYING : ((LivingEntity) player).getOffhandItem().getItem();
        String offhandLabel = formatOffhandItemName(curOff);
        gui.setButtonWithMiddle(50, curOff, 1, false, "§b§lOffhand Slot: " + offhandLabel,
                List.of(
                        "§7Click to cycle your Offhand item between:",
                        "§e• Totem of Undying",
                        "§d• Enchanted Golden Apple",
                        "§e• Normal Golden Apple",
                        "§d• End Crystal",
                        "§7Or drop any item onto this button to set offhand!"
                ),
                kind -> {
                    ItemStack carried = player.containerMenu != null ? player.containerMenu.getCarried() : ItemStack.EMPTY;
                    if (carried != null && !carried.isEmpty()) {
                        player.setItemSlot(EquipmentSlot.OFFHAND, carried.copy());
                        player.containerMenu.setCarried(ItemStack.EMPTY);
                    } else {
                        ItemStack nextOff;
                        if (curOff == Items.TOTEM_OF_UNDYING) nextOff = new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 64);
                        else if (curOff == Items.ENCHANTED_GOLDEN_APPLE) nextOff = new ItemStack(Items.GOLDEN_APPLE, 64);
                        else if (curOff == Items.GOLDEN_APPLE) nextOff = new ItemStack(Items.END_CRYSTAL, 64);
                        else nextOff = new ItemStack(Items.TOTEM_OF_UNDYING, 1);
                        player.setItemSlot(EquipmentSlot.OFFHAND, nextOff);
                    }
                    playModSound(player, "item.armor.equip_generic", 0.7f, 1.2f);
                    openKitEditorMenu(player);
                });

        gui.setButtonWithMiddle(51, Items.LAVA_BUCKET, 1, false, "§c§l🗑 Trash / Clear Item",
                List.of(
                        "§7• Click with an item on your cursor to §cdelete it§7.",
                        "§7• §eShift-Right-Click §7with empty cursor to clear all",
                        "§7  inventory slots so you can build from scratch!"
                ),
                kind -> {
                    ItemStack carried = player.containerMenu != null ? player.containerMenu.getCarried() : ItemStack.EMPTY;
                    if (carried != null && !carried.isEmpty()) {
                        player.containerMenu.setCarried(ItemStack.EMPTY);
                        playModSound(player, "block.lava.extinguish", 0.5f, 1.4f);
                        syncPlayerInventory(player);
                    } else if (kind == ClickKind.SHIFT_RIGHT || kind == ClickKind.SHIFT_LEFT) {
                        for (int i = 0; i < 36; i++) {
                            player.getInventory().setItem(i, ItemStack.EMPTY);
                        }
                        playModSound(player, "item.bucket.empty_lava", 0.6f, 1.1f);
                        syncPlayerInventory(player);
                    }
                });

        gui.setButton(53, ModVersionCompat.resolveTerracotta(net.minecraft.world.item.DyeColor.LIME), 1, "§a§l✔ Save Kit & Exit",
                List.of("§7Saves your exact 36-slot inventory, hotbar,", "§7offhand, and Diamond/Netherite armor enchants!", "", "§a» Click to save and return"),
                r -> saveKitEditorFromCommand(player));

        kitEditorTransitioning.add(uuid);
        try {
            gui.open("§6§lCPVP Kit & Inventory Editor");
        } finally {
            kitEditorTransitioning.remove(uuid);
        }
    }

    private static String formatOffhandItemName(Item item) {
        if (item == Items.ENCHANTED_GOLDEN_APPLE) return "§dEnchanted Golden Apple";
        if (item == Items.GOLDEN_APPLE) return "§eGolden Apple";
        if (item == Items.END_CRYSTAL) return "§dEnd Crystal";
        return "§eTotem of Undying";
    }

    private void addKitPaletteStackButton(ModGuiContainer gui, ServerPlayer player, int slot, ItemStack prototype, String title, String desc) {
        gui.setButtonFull(slot, prototype, false, title,
                List.of(desc, "",
                        "§a» Click: §7Pick up on cursor to place in any slot",
                        "§e» Shift-Click: §7Add directly to your inventory"),
                kind -> giveKitPaletteItem(player, prototype.copy(), kind.isShift()));
    }

    private static void giveKitPaletteItem(ServerPlayer player, ItemStack cleanItem, boolean directToInv) {
        if (directToInv) {
            Inventory inv = player.getInventory();
            for (int i = 0; i < 36; i++) {
                if (inv.getItem(i).isEmpty()) {
                    inv.setItem(i, cleanItem);
                    break;
                }
            }
            playModSound(player, "entity.item.pickup", 0.5f, 1.3f);
        } else if (player.containerMenu != null) {
            player.containerMenu.setCarried(cleanItem);
            playModSound(player, "ui.button.click", 0.5f, 1.25f);
        }
        syncPlayerInventory(player);
    }

    // ==================== 7. CUSTOM BOT STUDIO & HUD (6 ROWS, 1:1 WITH TuningMenu.java) ====================

    public void openTuningMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        BotSettings s = engine.getSettings(uuid);
        int react = s.getCustomReactionMs() != null ? s.getCustomReactionMs() : 140;
        int cps = s.getCustomCps() != null ? s.getCustomCps() : 12;
        int acc = s.getCustomAccuracy() != null ? (int) Math.round(s.getCustomAccuracy() * 100) : 88;
        int cSpeed = s.getCustomCrystalSpeedTicks() != null ? s.getCustomCrystalSpeedTicks() : 2;
        int retotem = s.getCustomRetotemDelayTicks() != null ? s.getCustomRetotemDelayTicks() : 3;

        ModGuiContainer gui = new ModGuiContainer(player, 6);

        gui.setButton(4, Items.COMPARATOR, 1, "§d§lStandalone Custom Bot Studio",
                List.of(
                        "§7Build your own §d§l⚙ Custom Bot §7without modifying",
                        "§7any standard difficulty tier (§aBeginner§7..§4Hacker§7)!",
                        "",
                        "§aLeft-Click: §7Increase §8| §cRight-Click: §7Decrease",
                        "§bMiddle-Click or Reset Torch: §7Restore default value!"
                ), null);

        gui.setButtonWithMiddle(10, Items.CLOCK, 1, false, "§e§lReaction Delay: " + react + "ms",
                List.of("§aLeft: +25ms §8(Shift: +100ms)", "§cRight: -25ms §8(Shift: -100ms)", "§bMiddle-Click / Q / F or Reset below: §7Restore 140ms"),
                kind -> {
                    if (kind.isReset()) s.setCustomReactionMs(null);
                    else {
                        int step = kind.isShift() ? 100 : 25;
                        s.setCustomReactionMs(Math.max(0, Math.min(1000, react + (kind.isRight() ? -step : step))));
                    }
                    engine.saveSettings(uuid);
                    openTuningMenu(player);
                });
        gui.setButton(19, Items.REDSTONE_TORCH, 1, "§6§l↺ Reset Reaction (140ms)", List.of(),
                r -> { s.setCustomReactionMs(null); engine.saveSettings(uuid); openTuningMenu(player); });

        gui.setButtonWithMiddle(11, Items.BLAZE_ROD, 1, false, "§6§lClick Speed: " + cps + " CPS",
                List.of("§aLeft: +1 CPS §8(Shift: +3)", "§cRight: -1 CPS §8(Shift: -3)", "§bMiddle-Click / Q / F or Reset below: §7Restore 12 CPS"),
                kind -> {
                    if (kind.isReset()) s.setCustomCps(null);
                    else {
                        int step = kind.isShift() ? 3 : 1;
                        s.setCustomCps(Math.max(1, Math.min(20, cps + (kind.isRight() ? -step : step))));
                    }
                    engine.saveSettings(uuid);
                    openTuningMenu(player);
                });
        gui.setButton(20, Items.REDSTONE_TORCH, 1, "§6§l↺ Reset CPS (12 CPS)", List.of(),
                r -> { s.setCustomCps(null); engine.saveSettings(uuid); openTuningMenu(player); });

        gui.setButtonWithMiddle(12, Items.TARGET, 1, false, "§c§lAim Accuracy: " + acc + "%",
                List.of("§aLeft: +5% §8(Shift: +15%)", "§cRight: -5% §8(Shift: -15%)", "§bMiddle-Click / Q / F or Reset below: §7Restore 88%"),
                kind -> {
                    if (kind.isReset()) {
                        s.setCustomAccuracy(null);
                    } else {
                        double cur = s.getCustomAccuracy() != null ? s.getCustomAccuracy() : 0.88;
                        double step = kind.isShift() ? 0.15 : 0.05;
                        s.setCustomAccuracy(Math.max(0.10, Math.min(1.0, cur + (kind.isRight() ? -step : step))));
                    }
                    engine.saveSettings(uuid);
                    openTuningMenu(player);
                });
        gui.setButton(21, Items.REDSTONE_TORCH, 1, "§6§l↺ Reset Accuracy (88%)", List.of(),
                r -> { s.setCustomAccuracy(null); engine.saveSettings(uuid); openTuningMenu(player); });

        gui.setButtonWithMiddle(13, Items.END_CRYSTAL, 1, false, "§b§lCrystal Interval: " + cSpeed + " ticks",
                List.of("§aLeft: +1t §8(Shift: +3)", "§cRight: -1t §8(Shift: -3)", "§bMiddle-Click / Q / F or Reset below: §7Restore 2 ticks"),
                kind -> {
                    if (kind.isReset()) s.setCustomCrystalSpeedTicks(null);
                    else {
                        int step = kind.isShift() ? 3 : 1;
                        s.setCustomCrystalSpeedTicks(Math.max(0, Math.min(40, cSpeed + (kind.isRight() ? -step : step))));
                    }
                    engine.saveSettings(uuid);
                    openTuningMenu(player);
                });
        gui.setButton(22, Items.REDSTONE_TORCH, 1, "§6§l↺ Reset Crystal Interval (2t)", List.of(),
                r -> { s.setCustomCrystalSpeedTicks(null); engine.saveSettings(uuid); openTuningMenu(player); });

        gui.setButtonWithMiddle(14, Items.TOTEM_OF_UNDYING, 1, false, "§6§lRetotem Delay: " + retotem + " ticks",
                List.of("§aLeft: +1t §8(Shift: +3)", "§cRight: -1t §8(Shift: -3)", "§bMiddle-Click / Q / F or Reset below: §7Restore 3 ticks"),
                kind -> {
                    if (kind.isReset()) s.setCustomRetotemDelayTicks(null);
                    else {
                        int step = kind.isShift() ? 3 : 1;
                        s.setCustomRetotemDelayTicks(Math.max(0, Math.min(40, retotem + (kind.isRight() ? -step : step))));
                    }
                    engine.saveSettings(uuid);
                    openTuningMenu(player);
                });
        gui.setButton(23, Items.REDSTONE_TORCH, 1, "§6§l↺ Reset Retotem (3t)", List.of(),
                r -> { s.setCustomRetotemDelayTicks(null); engine.saveSettings(uuid); openTuningMenu(player); });

        boolean customSel = (s.getTier() == Tier.CUSTOM);
        gui.setButton(16, Items.COMMAND_BLOCK, 1, customSel,
                (customSel ? "§a§l★ " : "") + "§d§l⚙ Custom Bot Mode",
                List.of("§7Your Custom Bot is a standalone opponent!", "§7Standard tiers stay 100% unmodified.", "",
                        customSel ? "§a§l✔ ACTIVE OPPONENT: CUSTOM BOT" : "§e» Click to set active opponent to Custom Bot"),
                r -> { s.setTier(Tier.CUSTOM); engine.saveSettings(uuid); openTuningMenu(player); });

        // Row 3: Speed Boost (28), Anti-KB (30), Dummy Bot Mode / Studio (32), Live Combat HUD (34)
        gui.setButton(28, s.isCustomSpeedBoost() ? Items.SUGAR : Items.GUNPOWDER, 1, s.isCustomSpeedBoost(),
                "§b§lCustom Bot Speed Boost: " + onOff(s.isCustomSpeedBoost()),
                List.of("§7Gives your Custom Bot extra movement speed.", "", "§e» Click to toggle"),
                r -> { s.setCustomSpeedBoost(!s.isCustomSpeedBoost()); engine.saveSettings(uuid); openTuningMenu(player); });

        gui.setButton(30, s.isCustomNoKnockback() ? Items.ANVIL : Items.FEATHER, 1, s.isCustomNoKnockback(),
                "§c§lCustom Bot Anti-Knockback: " + onOff(s.isCustomNoKnockback()),
                List.of("§7Gives your Custom Bot Hacker-style velocity reduction.", "", "§e» Click to toggle"),
                r -> { s.setCustomNoKnockback(!s.isCustomNoKnockback()); engine.saveSettings(uuid); openTuningMenu(player); });

        gui.setButton(32, Items.ARMOR_STAND, 1, s.isCustomBotDummyMode(),
                "§f§l🎯 Dummy Bot Mode: " + onOff(s.isCustomBotDummyMode()),
                List.of(
                        "§7Turn your §dCustom Bot §7into a passive Dummy,",
                        "§7or open the dedicated §fDummy Bot Studio§7!",
                        "§7Movement: §b" + s.getDummyMovement().getLabel() + " §8| §7Totems: §e" + s.getDummyTotemMode().getLabel(),
                        "",
                        "§aLeft-Click: §7Open Dummy Bot Studio",
                        "§eRight-Click: §7Toggle Dummy Mode on Custom Bot"
                ),
                right -> {
                    if (right) {
                        s.setCustomBotDummyMode(!s.isCustomBotDummyMode());
                        engine.saveSettings(uuid);
                        openTuningMenu(player);
                    } else {
                        openDummyMenu(player);
                    }
                });

        gui.setButton(34, s.isEnableCombatHud() ? Items.SPYGLASS : Items.TINTED_GLASS, 1, s.isEnableCombatHud(),
                "§b§lLive Combat HUD: " + onOff(s.isEnableCombatHud()),
                List.of("§7Shows a clean live ActionBar HUD during", "§7duels with bot HP, totems left & match time.", "", "§e» Click to toggle"),
                r -> { s.setEnableCombatHud(!s.isEnableCombatHud()); engine.saveSettings(uuid); openTuningMenu(player); });

        // Bottom Bar: 47 (Back), 49 (Reset All Custom Bot Dials), 51 (Fight Custom Bot Now)
        gui.setButton(47, Items.ARROW, 1, "§e§l« Back to Main Menu", List.of("§7Return to the hub."), r -> openMainMenu(player));
        gui.setButton(49, Items.REDSTONE, 1, "§c§l↺ Reset All Custom Bot Dials",
                List.of("§7Resets all 5 Custom Bot AI dials, Speed Boost,", "§7and Anti-KB back to Custom Bot defaults."),
                r -> { s.resetCustomTuning(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.2f); openTuningMenu(player); });
        gui.setButton(51, Items.END_CRYSTAL, 1, true, "§a§l▶ Fight Custom Bot Now!",
                List.of("§7Selects §d⚙ Custom Bot §7and immediately", "§7starts a fight against your custom AI!"),
                r -> { player.closeContainer(); startFight(player, Tier.CUSTOM, 0); });

        applyModQuickNavBar(gui, player, "custom");
        gui.open("§d§lCustom Bot Studio & HUD");
    }

    // ==================== 7B. DUMMY BOT STUDIO (6 ROWS, 1:1 WITH DummyMenu.java) ====================

    public void openDummyMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        BotSettings s = engine.getSettings(uuid);
        BotSettings.DummyMovement move = s.getDummyMovement();
        BotSettings.DummyTotemMode totMode = s.getDummyTotemMode();
        int retotem = s.getDummyRetotemTicks();

        ModGuiContainer gui = new ModGuiContainer(player, 6);

        gui.setButton(4, Items.ARMOR_STAND, 1, "§f§l🎯 Dummy Bot Configuration",
                List.of(
                        "§7Build a passive practice target that §fnever fights back§7!",
                        "§7Perfect for testing crystal combos, anchor timing,",
                        "§7double-pops, hit-crystal rhythm & damage numbers.",
                        "",
                        "§7Movement: §b" + move.getLabel(),
                        "§7Totems: §e" + totMode.getLabel() + " §8| §7Retotem: §6" + retotem + "t",
                        "§7Custom Bot Dummy Mode: " + onOff(s.isCustomBotDummyMode())
                ), null);

        // Row 1 (Slots 10..16): Core Dummy Settings
        Item moveIcon = switch (move) {
            case STAND_STILL -> Items.ARMOR_STAND;
            case WANDER -> Items.LEATHER_BOOTS;
            case STRAFE -> Items.FEATHER;
            case BUNNY_HOP -> Items.RABBIT_FOOT;
        };
        gui.setButtonWithMiddle(10, moveIcon, 1, false, "§b§lMovement: " + move.getLabel(),
                List.of(
                        "§7" + move.getDescription(),
                        "",
                        "§7Modes:",
                        dummyMoveLine(move, BotSettings.DummyMovement.STAND_STILL),
                        dummyMoveLine(move, BotSettings.DummyMovement.WANDER),
                        dummyMoveLine(move, BotSettings.DummyMovement.STRAFE),
                        dummyMoveLine(move, BotSettings.DummyMovement.BUNNY_HOP),
                        "",
                        "§aLeft-Click: §7Next §8| §cRight-Click: §7Previous",
                        "§bPress Q / Middle-Click: §7Reset to Stand Still"
                ),
                kind -> {
                    if (kind.isReset()) s.setDummyMovement(BotSettings.DummyMovement.STAND_STILL);
                    else s.setDummyMovement(kind.isRight() ? move.previous() : move.next());
                    engine.saveSettings(uuid);
                    openDummyMenu(player);
                });

        Item totIcon = totMode == BotSettings.DummyTotemMode.NONE ? Items.BARRIER
                : (totMode == BotSettings.DummyTotemMode.INFINITE ? Items.NETHER_STAR : Items.TOTEM_OF_UNDYING);
        gui.setButtonWithMiddle(11, totIcon, 1, false, "§6§lTotems: " + totMode.getLabel(),
                List.of(
                        "§7" + totMode.getDescription(),
                        "",
                        "§7Modes:",
                        dummyTotemLine(totMode, BotSettings.DummyTotemMode.NONE),
                        dummyTotemLine(totMode, BotSettings.DummyTotemMode.USE_LOADOUT),
                        dummyTotemLine(totMode, BotSettings.DummyTotemMode.INFINITE),
                        "",
                        "§aLeft-Click: §7Next §8| §cRight-Click: §7Previous",
                        "§bPress Q / Middle-Click: §7Reset to Infinite"
                ),
                kind -> {
                    if (kind.isReset()) s.setDummyTotemMode(BotSettings.DummyTotemMode.INFINITE);
                    else s.setDummyTotemMode(kind.isRight() ? totMode.previous() : totMode.next());
                    engine.saveSettings(uuid);
                    openDummyMenu(player);
                });

        String speedDesc = retotem == 0 ? "§c0 ticks (Instant Auto-Totem)"
                : (retotem <= 3 ? "§6" + retotem + " ticks (Competitive Speed)"
                : (retotem <= 10 ? "§e" + retotem + " ticks (Human Speed)"
                : "§a" + retotem + " ticks (Slow / Easy Double-Pop)"));
        gui.setButtonWithMiddle(12, Items.CLOCK, 1, false, "§e§lRetotem Speed: " + retotem + " ticks",
                List.of(
                        "§7Exact delay after popping before the dummy",
                        "§7equips a new totem into its offhand.",
                        "§7Current: " + speedDesc + " §8(" + (retotem * 50) + "ms)",
                        "",
                        "§aLeft-Click: §7+1t §8(Shift: +5)",
                        "§cRight-Click: §7-1t §8(Shift: -5)",
                        "§bPress Q / Middle-Click: §7Reset to 4t"
                ),
                kind -> {
                    if (kind.isReset()) s.setDummyRetotemTicks(4);
                    else {
                        int step = kind.isShift() ? 5 : 1;
                        s.setDummyRetotemTicks(retotem + (kind.isRight() ? -step : step));
                    }
                    engine.saveSettings(uuid);
                    openDummyMenu(player);
                });

        gui.setButton(13, s.isDummyLookAtPlayer() ? Items.ENDER_EYE : Items.ENDER_PEARL, 1, s.isDummyLookAtPlayer(),
                "§f§lLook at Player: " + onOff(s.isDummyLookAtPlayer()),
                List.of("§7Dummy smoothly turns its head to face you.", "", "§e» Click to toggle"),
                r -> { s.setDummyLookAtPlayer(!s.isDummyLookAtPlayer()); engine.saveSettings(uuid); openDummyMenu(player); });

        gui.setButton(14, s.isDummyAutoHeal() ? Items.GLISTERING_MELON_SLICE : Items.MELON_SLICE, 1, s.isDummyAutoHeal(),
                "§f§lAuto-Heal (2s Idle): " + onOff(s.isDummyAutoHeal()),
                List.of("§7Restores dummy to full HP after 2 seconds", "§7without taking damage — ideal for burst testing!", "", "§e» Click to toggle"),
                r -> { s.setDummyAutoHeal(!s.isDummyAutoHeal()); engine.saveSettings(uuid); openDummyMenu(player); });

        gui.setButton(15, s.isDummyEatGapples() ? Items.ENCHANTED_GOLDEN_APPLE : Items.APPLE, 1, s.isDummyEatGapples(),
                "§f§lEat Golden Apples: " + onOff(s.isDummyEatGapples()),
                List.of("§7Dummy eats Enchanted Gapples when low HP", "§7to test damage vs Resistance & Absorption.", "", "§e» Click to toggle"),
                r -> { s.setDummyEatGapples(!s.isDummyEatGapples()); engine.saveSettings(uuid); openDummyMenu(player); });

        gui.setButton(16, s.isDummySpawnInHole() ? Items.OBSIDIAN : Items.COBBLESTONE, 1, s.isDummySpawnInHole(),
                "§f§lSpawn in 1x1 Obsidian Hole: " + onOff(s.isDummySpawnInHole()),
                List.of("§7Builds a 1x1 obsidian hole around the dummy", "§7for anchor & hole-crystal practice (auto-rolls back!).", "", "§e» Click to toggle"),
                r -> { s.setDummySpawnInHole(!s.isDummySpawnInHole()); engine.saveSettings(uuid); openDummyMenu(player); });

        // Row 2 (Slots 20, 22, 24): Physics & Custom Bot Studio Integration
        gui.setButton(20, s.isDummySpeedBoost() ? Items.SUGAR : Items.GUNPOWDER, 1, s.isDummySpeedBoost(),
                "§f§lDummy Speed Boost: " + onOff(s.isDummySpeedBoost()),
                List.of("§7Gives the moving dummy Speed II acceleration", "§7for fast moving-target tracking practice.", "", "§e» Click to toggle"),
                r -> { s.setDummySpeedBoost(!s.isDummySpeedBoost()); engine.saveSettings(uuid); openDummyMenu(player); });

        gui.setButton(22, s.isDummyNoKnockback() ? Items.ANVIL : Items.FEATHER, 1, s.isDummyNoKnockback(),
                "§f§lDummy Anti-Knockback: " + onOff(s.isDummyNoKnockback()),
                List.of("§7Keeps the dummy planted in place so your", "§7crystals & swords don't launch it away.", "", "§e» Click to toggle"),
                r -> { s.setDummyNoKnockback(!s.isDummyNoKnockback()); engine.saveSettings(uuid); openDummyMenu(player); });

        int customRet = s.getCustomRetotemDelayTicks() != null ? s.getCustomRetotemDelayTicks() : 3;
        gui.setButtonWithMiddle(24, Items.COMPARATOR, 1, false, "§d§l⚙ Custom Bot Studio Sync",
                List.of(
                        "§7Integrates directly with §dCustom Bot Studio§7:",
                        " §8• §7Custom Retotem: §f" + customRet + "t",
                        " §8• §7Custom Speed Boost: " + onOff(s.isCustomSpeedBoost()),
                        " §8• §7Custom Anti-KB: " + onOff(s.isCustomNoKnockback()),
                        " §8• §7Custom Bot Dummy Mode: " + onOff(s.isCustomBotDummyMode()),
                        "",
                        "§aLeft-Click: §7Import Retotem, Speed & Anti-KB from Custom Studio",
                        "§eRight-Click: §7Open Custom Bot Studio",
                        "§bShift-Click: §7Toggle Dummy Mode on Custom Bot"
                ),
                kind -> {
                    if (kind.isShift()) {
                        s.setCustomBotDummyMode(!s.isCustomBotDummyMode());
                        engine.saveSettings(uuid);
                        sendMsg(player, Component.literal("§dCustom Bot Dummy Mode: " + onOff(s.isCustomBotDummyMode())));
                        openDummyMenu(player);
                    } else if (kind.isRight()) {
                        openTuningMenu(player);
                    } else {
                        s.syncDummyFromCustomStudio();
                        engine.saveSettings(uuid);
                        playModSound(player, "entity.experience_orb.pickup", 0.7f, 1.3f);
                        sendMsg(player, Component.literal("§aSynced Retotem (" + s.getDummyRetotemTicks() + "t), Speed Boost & Anti-KB from Custom Bot Studio!"));
                        openDummyMenu(player);
                    }
                });

        // Row 3 (Slots 29, 30, 32, 33): 1-Click Presets
        gui.setButton(29, Items.HAY_BLOCK, 1, "§6§l★ Preset: Pure Punching Bag",
                List.of("§7Stand Still, §dInfinite Totems§7, §e2t Retotem§7,", "§7Look at Player ON, §aAnti-KB ON§7.", "", "§e» Click to load preset"),
                r -> { s.applyDummyPunchingBagPreset(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.7f, 1.3f); openDummyMenu(player); });

        gui.setButton(30, Items.LEATHER_BOOTS, 1, "§b§l★ Preset: Mindless Moving Target",
                List.of("§bMindless Wander§7, §dInfinite Totems§7, §e6t Retotem§7,", "§7Look OFF, Normal Knockback.", "", "§e» Click to load preset"),
                r -> { s.applyDummyMindlessTargetPreset(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.7f, 1.3f); openDummyMenu(player); });

        gui.setButton(32, Items.IRON_SWORD, 1, "§c§l★ Preset: No-Totem Damage Tester",
                List.of("§7Stand Still, §cNo Totems§7, §aAuto-Heal (2s) ON§7,", "§aAnti-KB ON §7— test crystal/sword damage cleanly!", "", "§e» Click to load preset"),
                r -> { s.applyDummyDamageTesterPreset(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.7f, 1.3f); openDummyMenu(player); });

        gui.setButton(33, Items.RESPAWN_ANCHOR, 1, "§5§l★ Preset: Hole Anchor Dummy",
                List.of("§7Stand Still inside a §51x1 Obsidian Hole§7,", "§dInfinite Totems§7, §e4t Retotem§7, §aAnti-KB ON§7.", "", "§e» Click to load preset"),
                r -> { s.applyDummyHoleAnchorPreset(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.7f, 1.3f); openDummyMenu(player); });

        // Bottom Bar: 47 (Back), 49 (Reset Dummy Settings), 51 (Spawn & Practice on Dummy Bot)
        gui.setButton(47, Items.ARROW, 1, "§e§l« Back to Main Menu", List.of("§7Return to the hub."), r -> openMainMenu(player));
        gui.setButton(49, Items.REDSTONE, 1, "§c§l↺ Reset Dummy Settings",
                List.of("§7Restores Dummy Bot settings to defaults", "§7(Stand Still, Infinite Totems, 4t Retotem)."),
                r -> { s.resetDummySettings(); engine.saveSettings(uuid); playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.1f); openDummyMenu(player); });
        gui.setButton(51, Items.END_CRYSTAL, 1, true, "§a§l▶ Spawn & Practice on Dummy Bot!",
                List.of("§7Selects §f§l🎯 Dummy Bot §7and launches a", "§71v" + s.getBotCount() + " practice session immediately!"),
                r -> { playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f); player.closeContainer(); startFight(player, Tier.DUMMY, 0); });

        applyModQuickNavBar(gui, player, "dummy");
        gui.open("§f§l🎯 Dummy Bot Studio");
    }

    private static String dummyMoveLine(BotSettings.DummyMovement current, BotSettings.DummyMovement option) {
        return (current == option ? " §a▸ " : " §8• §7") + option.getLabel() + (current == option ? " (Active)" : "");
    }

    private static String dummyTotemLine(BotSettings.DummyTotemMode current, BotSettings.DummyTotemMode option) {
        return (current == option ? " §a▸ " : " §8• §7") + option.getLabel() + (current == option ? " (Active)" : "");
    }

    // ==================== 8. DRILLS & DRILL SETTINGS MENUS (1:1 WITH DrillMenu & DrillSettingsMenu) ====================

    public void openDrillMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        BotSettings settings = engine.getSettings(uuid);
        int customSecs = settings.getDrillCustomSeconds();

        ModGuiContainer gui = new ModGuiContainer(player, 5);

        gui.setButton(4, Items.CLOCK, 1, "§b§lDrill Arena Info & Settings",
                List.of(
                        "§7Train specific CPVP mechanics without ELO risk.",
                        "§7Bot Tier: " + formatTierLegacy(settings.getDrillBotTier()) + " §8| §7Speed: §b" + settings.getDrillIntensity().getLabel(),
                        "§7Pre-start Timer: §b3s §8(Blocks & health restore on exit)",
                        "",
                        "§eTip: Right-Click any drill (or click Customize below) to tune!"
                ),
                r -> openDrillSettingsMenu(player));

        DrillType[] types = DrillType.values();
        Item[] icons = {
                Items.END_CRYSTAL, Items.RESPAWN_ANCHOR, Items.ENDER_PEARL,
                Items.TOTEM_OF_UNDYING, Items.NETHERITE_SWORD, Items.OBSIDIAN, Items.SHIELD
        };
        for (int i = 0; i < types.length && i < DRILL_SLOTS.length; i++) {
            final DrillType dt = types[i];
            int effectiveSecs = customSecs > 0 ? customSecs : dt.getDefaultSeconds();
            String durationText = dt.getDefaultSeconds() > 0
                    ? effectiveSecs + " seconds" + (customSecs > 0 ? " §6(Custom)" : "")
                    : settings.getDrillTotemRounds() + " Reaction Swaps";
            double pb = engine.getDrillHighScore(uuid, dt);

            gui.setButton(DRILL_SLOTS[i], icons[i], 1, "§b§l" + dt.getTitle(),
                    List.of(
                            "§7" + dt.getDescription(),
                            "",
                            "§7Length: §f" + durationText,
                            "§7Speed: §b" + settings.getDrillIntensity().getLabel() + " §8| §7Bot: " + formatTierLegacy(settings.getDrillBotTier()),
                            "§7Personal Best: §6" + formatDrillScore(dt, pb),
                            "",
                            "§a» Left-Click to start this drill!",
                            "§e» Right-Click to customize drill settings!"
                    ),
                    right -> {
                        if (right) {
                            openDrillSettingsMenu(player);
                        } else {
                            player.closeContainer();
                            startDrill(player, dt);
                        }
                    });
        }

        gui.setButton(39, Items.ARROW, 1, "§e§l« Back to Main Menu", List.of("§7Return to the hub."), r -> openMainMenu(player));
        gui.setButton(41, Items.COMPARATOR, 1, true, "§b§l⚙ Customize Drill Settings",
                List.of("§7Customize drill duration, sparring bot tier,", "§7speed intensity, and Totem Swap rounds!", "", "§a» Click to open Drill Customizer"),
                r -> openDrillSettingsMenu(player));

        applyModQuickNavBar(gui, player, "drills");
        gui.open("§b§lCPVP Practice Drills");
    }

    public void openDrillSettingsMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        BotSettings settings = engine.getSettings(uuid);
        int curSecs = settings.getDrillCustomSeconds();
        Tier drillTier = settings.getDrillBotTier();
        BotSettings.DrillIntensity intensity = settings.getDrillIntensity();
        int rounds = settings.getDrillTotemRounds();
        boolean infTotems = settings.isDrillInfiniteTotems();

        ModGuiContainer gui = new ModGuiContainer(player, 5);

        gui.setButton(4, Items.COMPARATOR, 1, "§b§lDrill Customization Studio",
                List.of(
                        "§7Tailor every practice drill to your exact",
                        "§7training goals: duration, bot tier, speed,",
                        "§7totem swap rounds & auto-refill totems!",
                        "",
                        "§7Duration: §e" + (curSecs == 0 ? "Drill Default" : curSecs + "s") + " §8| §7Bot Tier: " + formatTierLegacy(drillTier),
                        "§7Speed: §b" + intensity.getLabel() + " §8| §7Swap Rounds: §6" + rounds
                ), null);

        for (int i = 0; i < DURATION_PRESETS.length; i++) {
            final int secs = DURATION_PRESETS[i];
            boolean sel = (curSecs == secs);
            String label = secs == 0 ? "Default Length" : (secs + " Seconds");
            gui.setButton(10 + i, secs == 0 ? Items.CLOCK : Items.RECOVERY_COMPASS, 1, sel,
                    (sel ? "§a§l✔ " : "§e§l") + label,
                    List.of(secs == 0 ? "§7Uses each drill's standard timer (30s-60s)." : "§7Sets timed drills to §f" + secs + " seconds§7.",
                            "", sel ? "§aCurrently selected" : "§e» Click to select"),
                    r -> {
                        settings.setDrillCustomSeconds(secs);
                        engine.saveSettings(uuid);
                        openDrillSettingsMenu(player);
                    });
        }

        gui.setButtonWithMiddle(20, Items.NETHERITE_SWORD, 1, false, "§6§lDrill Bot Tier: " + formatTierLegacy(drillTier),
                List.of("§7Controls the AI skill of sparring bots in", "§bPearl & Dodge §7and §5Hole Fight§7.", "",
                        "§aLeft-Click: §7Next Tier", "§cRight-Click: §7Previous Tier", "§bPress Q / Middle-Click: §7Reset to Expert"),
                kind -> {
                    if (kind.isReset()) {
                        settings.setDrillBotTier(Tier.EXPERT);
                    } else {
                        Tier[] vals = Tier.values();
                        int idx = drillTier.ordinal();
                        int dir = kind.isRight() ? -1 : 1;
                        Tier next;
                        do {
                            idx = (idx + dir + vals.length) % vals.length;
                            next = vals[idx];
                        } while (next == Tier.DUMMY);
                        settings.setDrillBotTier(next);
                    }
                    engine.saveSettings(uuid);
                    openDrillSettingsMenu(player);
                });

        gui.setButtonWithMiddle(21, Items.SUGAR, 1, false, "§b§lDrill Speed / Intensity: " + intensity.getLabel(),
                List.of("§7Scales dummy strafe speed, Totem Swap", "§7pop frequency & Double-Hand burst speed!", "",
                        "§aLeft-Click: §7Faster", "§cRight-Click: §7Slower", "§bPress Q / Middle-Click: §7Reset to Normal (1.0x)"),
                kind -> {
                    if (kind.isReset()) {
                        settings.setDrillIntensity(BotSettings.DrillIntensity.NORMAL);
                    } else {
                        settings.setDrillIntensity(kind.isRight() ? intensity.previous() : intensity.next());
                    }
                    engine.saveSettings(uuid);
                    openDrillSettingsMenu(player);
                });

        gui.setButtonWithMiddle(23, Items.TOTEM_OF_UNDYING, Math.max(1, rounds), false, "§e§lTotem Swap Rounds: " + rounds + " Swaps",
                List.of("§7Number of reaction pops in the", "§eTotem Swap §7reaction drill.", "",
                        "§aLeft-Click: §7+1 Round §8(Shift: +5)", "§cRight-Click: §7-1 Round §8(Shift: -5)", "§bPress Q / Middle-Click: §7Reset to 5 Rounds"),
                kind -> {
                    if (kind.isReset()) {
                        settings.setDrillTotemRounds(5);
                    } else {
                        int step = kind.isShift() ? 5 : 1;
                        settings.setDrillTotemRounds(rounds + (kind.isRight() ? -step : step));
                    }
                    engine.saveSettings(uuid);
                    openDrillSettingsMenu(player);
                });

        gui.setButton(24, infTotems ? Items.NETHER_STAR : Items.GLASS_BOTTLE, 1, infTotems,
                "§d§lAuto-Refill Player Totems: " + onOff(infTotems),
                List.of("§7When enabled, your inventory totems", "§7automatically refill during drills.", "", "§e» Click to toggle"),
                r -> {
                    settings.setDrillInfiniteTotems(!infTotems);
                    engine.saveSettings(uuid);
                    openDrillSettingsMenu(player);
                });

        gui.setButton(38, Items.ARROW, 1, "§e§l« Back to Practice Drills", List.of("§7Return to the 7 drill modes."), r -> openDrillMenu(player));
        gui.setButton(40, Items.REDSTONE, 1, "§c§l↺ Reset Drill Settings to Default",
                List.of("§7Restores default drill timers, Expert bot,", "§7Normal 1.0x speed, and 5 Totem Swap rounds."),
                r -> {
                    settings.resetDrillSettings();
                    engine.saveSettings(uuid);
                    playModSound(player, "entity.experience_orb.pickup", 0.6f, 1.2f);
                    openDrillSettingsMenu(player);
                });

        applyModQuickNavBar(gui, player, "drills");
        gui.open("§b§lCustomize Practice Drills");
    }

    // ==================== 9. MY STATS MENU & POST-FIGHT STATS SCREEN (1:1 WITH MyStatsMenu & StatsScreen) ====================

    public void openMyStatsMenu(ServerPlayer player) {
        UUID uuid = getUuid(player);
        PlayerProfile profile = engine.getProfile(uuid, player.getScoreboardName());
        BotSettings settings = engine.getSettings(uuid);
        Tier selectedTier = settings.getTier();

        int totalWins = 0, totalLosses = 0;
        for (Tier t : Tier.values()) {
            totalWins += profile.getWins(t);
            totalLosses += profile.getLosses(t);
        }
        int totalFights = totalWins + totalLosses;
        double overallWr = totalFights > 0 ? (totalWins * 100.0 / totalFights) : 0.0;

        ModGuiContainer gui = new ModGuiContainer(player, 5);

        gui.setButton(4, Items.PLAYER_HEAD, 1, "§6§l" + player.getScoreboardName() + " §8• §7Career Overview",
                List.of(
                        "§7Selected Tier: " + formatTierLegacy(selectedTier),
                        "§7Total Record: §a" + totalWins + "W §8/ §c" + totalLosses + "L §8(" + String.format("%.1f%%", overallWr) + ")",
                        "§7Current Win Streak: §a§l" + profile.getCurrentStreak(),
                        "§7Best Win Streak: §6§l" + profile.getBestStreak()
                ), null);

        Tier[] rankedTiers = {
                Tier.BEGINNER, Tier.NOVICE, Tier.INTERMEDIATE,
                Tier.ADVANCED, Tier.EXPERT, Tier.COMPETITIVE, Tier.HACKER
        };
        Item[] medals = {
                Items.COAL, Items.COPPER_INGOT, Items.IRON_INGOT,
                Items.GOLD_INGOT, Items.DIAMOND, Items.NETHERITE_INGOT, Items.NETHER_STAR
        };
        for (int i = 0; i < rankedTiers.length; i++) {
            final Tier tier = rankedTiers[i];
            TierProfile tp = engine.getEffectiveTierProfile(tier, settings);
            int elo = profile.getElo(tier);
            int wins = profile.getWins(tier);
            int losses = profile.getLosses(tier);
            int fights = wins + losses;
            double wr = fights > 0 ? (wins * 100.0 / fights) : 0.0;
            boolean active = (tier == selectedTier);

            gui.setButton(STANDARD_TIER_SLOTS[i], medals[i], 1, active,
                    (active ? "§a§l★ " : "") + formatTierLegacy(tier),
                    List.of(
                            "§7Bot Rating: §e" + tp.getBotRating(),
                            "§7Your ELO: §b§l" + elo,
                            "§7Record: §a" + wins + "W §8/ §c" + losses + "L §8(" + String.format("%.1f%%", wr) + ")",
                            "",
                            active ? "§a✔ Active Tier" : "§e» Left-Click to select tier",
                            "§b» Right-Click to fight now!"
                    ),
                    right -> {
                        settings.setTier(tier);
                        engine.saveSettings(uuid);
                        if (right) {
                            player.closeContainer();
                            startFight(player, tier, 0);
                        } else {
                            openMyStatsMenu(player);
                        }
                    });
        }

        DrillType[] drills = DrillType.values();
        Item[] drillIcons = {
                Items.END_CRYSTAL, Items.RESPAWN_ANCHOR, Items.ENDER_PEARL,
                Items.TOTEM_OF_UNDYING, Items.NETHERITE_SWORD, Items.OBSIDIAN, Items.SHIELD
        };
        for (int i = 0; i < drills.length && i < STATS_DRILL_SLOTS.length; i++) {
            final DrillType dt = drills[i];
            double pb = engine.getDrillHighScore(uuid, dt);
            gui.setButton(STATS_DRILL_SLOTS[i], drillIcons[i], 1, "§b§l" + dt.getTitle(),
                    List.of(
                            "§8" + dt.getDescription(),
                            "§7Personal Best: §6" + formatDrillScore(dt, pb),
                            "",
                            "§a» Click to start this drill!"
                    ),
                    r -> {
                        player.closeContainer();
                        startDrill(player, dt);
                    });
        }

        gui.setButton(40, Items.ARROW, 1, "§e§l« Back to Main Menu", List.of("§7Return to the hub."), r -> openMainMenu(player));
        applyModQuickNavBar(gui, player, "");
        gui.open("§a§lMy Stats & ELO History");
    }

    private static String formatDrillScore(DrillType dt, double score) {
        if (score <= 0.0 || (dt == DrillType.TOTEM_SWAP && score >= 9000.0)) {
            return "None yet";
        }
        return switch (dt) {
            case CRYSTAL_SPEED -> String.format("%.0f Crystals", score);
            case ANCHOR_TRAINER -> String.format("%.0f Anchors", score);
            case PEARL_DODGE -> String.format("%.0f Dodges", score);
            case TOTEM_SWAP -> String.format("%.0f ms", score);
            case HIT_CRYSTAL -> String.format("%.0f Combos", score);
            case HOLE_FIGHT -> String.format("%.0f Pops", score);
            case DOUBLE_HAND -> String.format("%.0f Bursts", score);
        };
    }

    public void openPostFightStatsScreen(ServerPlayer player, FightTracker tracker, TierProfile profile, int eloChange, boolean ranked) {
        UUID uuid = getUuid(player);
        PlayerProfile playerProfile = engine.getProfile(uuid, player.getScoreboardName());
        FightTracker.Result result = tracker.getResult();
        int currentElo = playerProfile.getElo(profile.getTier());
        int currentStreak = playerProfile.getCurrentStreak();
        int bestStreak = playerProfile.getBestStreak();

        String eloText = !ranked ? "§6Unranked Match"
                : (eloChange > 0 ? "§a+" + eloChange : (eloChange < 0 ? "§c" + eloChange : "§70"));

        Item bannerItem = switch (result) {
            case PLAYER_WON -> Items.EMERALD_BLOCK;
            case BOT_WON -> Items.REDSTONE_BLOCK;
            case FORFEIT, TIMEOUT -> ModVersionCompat.resolveConcrete(net.minecraft.world.item.DyeColor.YELLOW);
        };
        String titleText = switch (result) {
            case PLAYER_WON -> "§a§l✔ VICTORY!";
            case BOT_WON -> "§c§l✖ DEFEAT";
            case FORFEIT -> "§e§l⚑ FORFEIT";
            case TIMEOUT -> "§6§l⏱ TIME EXPIRED";
        };

        ModGuiContainer gui = new ModGuiContainer(player, 4);

        int dur = tracker.getDurationSeconds();
        String durFormatted = dur >= 60 ? String.format("%dm %02ds", dur / 60, dur % 60) : (dur + "s");

        gui.setButton(4, bannerItem, 1, titleText + " §8• " + formatTierLegacy(profile.getTier()),
                List.of(
                        "§7Opponent: " + ModText.toLegacy(profile.getName()),
                        "§7Duration: §e" + durFormatted,
                        "§7ELO Change: " + eloText + " §8(New ELO: §b" + currentElo + "§8)",
                        "§7Win Streak: §a" + currentStreak + " §8(Best: §6" + bestStreak + "§8)"
                ), null);

        CombatStats pStats = tracker.getPlayerStats();
        CombatStats bStats = tracker.getBotStats();

        gui.setButton(11, Items.TOTEM_OF_UNDYING, 1, "§6§lTotems & Survival",
                List.of(
                        "§7Bot Totems Popped: §a" + bStats.getTotemsPopped(),
                        "§7Your Totems Popped: §c" + pStats.getTotemsPopped(),
                        "§7Gapples Eaten: §e" + pStats.getGapplesEaten(),
                        "§7Bot Gapples Eaten: §f" + bStats.getGapplesEaten()
                ), null);

        gui.setButton(13, Items.NETHERITE_SWORD, 1, "§c§lDamage & Sword Accuracy",
                List.of(
                        "§7Damage Dealt: §a" + String.format("%.1f HP", pStats.getDamageDealt()),
                        "§7Damage Taken: §c" + String.format("%.1f HP", bStats.getDamageDealt()),
                        "§7Melee Hit Accuracy: §b" + String.format("%.1f%% (%d/%d)", pStats.getHitAccuracyPercentage(), pStats.getMeleeHits(), pStats.getMeleeSwings()),
                        "§7Bot Melee Accuracy: §f" + String.format("%.1f%% (%d/%d)", bStats.getHitAccuracyPercentage(), bStats.getMeleeHits(), bStats.getMeleeSwings())
                ), null);

        gui.setButton(15, Items.END_CRYSTAL, 1, "§d§lCrystals, Anchors & Pearls",
                List.of(
                        "§7Crystals Placed: §f" + pStats.getCrystalsPlaced() + " §8| §7Broken: §f" + pStats.getCrystalsBroken(),
                        "§7Bot Crystals: §f" + bStats.getCrystalsPlaced() + " §8| §7Broken: §f" + bStats.getCrystalsBroken(),
                        "§7Anchors Detonated: §6" + pStats.getAnchorsDetonated() + " §8(Bot: " + bStats.getAnchorsDetonated() + ")",
                        "§7Pearls Thrown: §3" + pStats.getPearlsThrown() + " §8(Bot: " + bStats.getPearlsThrown() + ")"
                ), null);

        gui.setButton(29, Items.END_CRYSTAL, 1, true, "§a§l↻ Rematch Bot",
                List.of("§7Queue another fight immediately", "§7against " + formatTierLegacy(profile.getTier()) + "§7."),
                r -> {
                    playModSound(player, "entity.enderman.teleport", 0.7f, 1.2f);
                    player.closeContainer();
                    startFight(player, profile.getTier(), 0);
                });

        gui.setButton(31, Items.COMPASS, 1, "§6§l☰ Main Menu",
                List.of("§7Change tier, edit loadout or start drills."),
                r -> openMainMenu(player));

        gui.setButton(33, Items.BARRIER, 1, "§c§l✖ Close",
                List.of("§7Dismiss combat summary."),
                r -> player.closeContainer());

        gui.open("§6§lPost-Fight Combat Stats");
    }

    // ==================== 10. FIGHT, 1vX, 7 DRILLS & FFA SESSION ENGINE ====================

    private static class ActiveModSession {
        enum Mode { FIGHT, DRILL, FFA }
        final ServerPlayer player;
        final ServerLevel level;
        final Mode mode;
        final DrillType drillType;
        final BotSettings settings;
        final TierProfile profile;
        final FightTracker tracker = new FightTracker();
        final LowItemMonitor lowItemMonitor = new LowItemMonitor();
        final List<ModBotAgent> botAgents = new ArrayList<>();
        final Map<ModBotAgent, Float> lastBotEffectiveHp = new IdentityHashMap<>();
        final Map<BlockPos, BlockState> originalBlocks = new LinkedHashMap<>();
        final Vec3 startPos;
        boolean worldRulesAcquired = false;
        volatile boolean ending = false;

        int minX, maxX, minY, maxY, minZ, maxZ;
        boolean hasBounds = false;

        int ticks = 0;
        int initialCountdownTicks = 60;
        int countdownTicks = 60; // 100 ticks (5s) for FIGHT, 60 ticks (3s) for DRILL & FFA
        int maxDurationTicks = 600 * 20;
        float lastPlayerEffectiveHp = 20.0f;

        // Drill-specific state (1:1 with CrystalSpeedDrill, AnchorDrill, PearlDodgeDrill, TotemSwapDrill, HitCrystalDrill, HoleFightDrill, DoubleHandDrill)
        double drillScore = 0.0;
        int drillBotPops = 0;
        int drillPlayerPops = 0;
        int lastMeleeHitOnDummyTick = -100;
        int lastPlayerSwingTick = -100;

        // Totem Swap Drill state
        int totemSwapRound = 0;
        int totemSwapTotalRounds = 5;
        boolean totemSwapWaitingForPlayer = false;
        long totemSwapPopTimeMs = 0L;
        long totemSwapTotalReactionMs = 0L;
        long totemSwapFastestMs = Long.MAX_VALUE;
        int totemSwapNextPopTick = 30;

        // Double-Hand Drill state
        int doubleHandPhase = 0; // 0 = waiting for warning, 1 = warning active, 2 = between blast 1 and blast 2
        int doubleHandNextEventTick = 40;

        ActiveModSession(ServerPlayer player, Mode mode, DrillType drillType, BotSettings settings, TierProfile profile) {
            this.player = player;
            this.level = getServerLevel(player);
            this.mode = mode;
            this.drillType = drillType;
            this.settings = settings.clone();
            this.profile = profile;
            this.startPos = ModVersionCompat.getPosition(player);
            this.initialCountdownTicks = (mode == Mode.FIGHT) ? 100 : 60;
            this.countdownTicks = this.initialCountdownTicks;
            if (mode == Mode.DRILL && drillType != null) {
                int secs = settings.getDrillCustomSeconds() > 0 ? settings.getDrillCustomSeconds() : Math.max(30, drillType.getDefaultSeconds());
                this.maxDurationTicks = (drillType == DrillType.TOTEM_SWAP) ? 300 * 20 : secs * 20;
                this.totemSwapTotalRounds = Math.max(1, settings.getDrillTotemRounds());
            }
        }

        void expandBounds(BlockPos p) {
            int x = p.getX(), y = p.getY(), z = p.getZ();
            if (!hasBounds) {
                minX = maxX = x;
                minY = maxY = y;
                minZ = maxZ = z;
                hasBounds = true;
            } else {
                if (x < minX) minX = x;
                if (x > maxX) maxX = x;
                if (y < minY) minY = y;
                if (y > maxY) maxY = y;
                if (z < minZ) minZ = z;
                if (z > maxZ) maxZ = z;
            }
        }

        boolean isPosInDynamicArena(BlockPos pos) {
            if (pos == null) return false;
            double px = pos.getX() + 0.5, py = pos.getY() + 0.5, pz = pos.getZ() + 0.5;
            if (startPos.distanceToSqr(px, py, pz) <= 96.0 * 96.0) {
                return true;
            }
            if (((Entity) player).isAlive() && ModVersionCompat.getPosition(player).distanceToSqr(px, py, pz) <= 56.0 * 56.0) {
                return true;
            }
            for (ModBotAgent agent : botAgents) {
                ServerPlayer b = agent.getBot();
                if (b != null && ((Entity) b).isAlive() && ModVersionCompat.getPosition(b).distanceToSqr(px, py, pz) <= 56.0 * 56.0) {
                    return true;
                }
            }
            return false;
        }

        void recordOriginalBlock(BlockPos pos) {
            if (pos == null || level == null) return;
            BlockPos immutable = pos.immutable();
            BlockState st = level.getBlockState(immutable);
            if (!originalBlocks.containsKey(immutable)) {
                originalBlocks.put(immutable, st);
                expandBounds(immutable);
            }
            // Capture dependent surface plants, tall vegetation, gravity blocks, and wall attachments
            if (!st.isAir() && !st.liquid() && !st.getCollisionShape(level, immutable).isEmpty()) {
                for (int dy = 1; dy <= 3; dy++) {
                    BlockPos above = immutable.above(dy);
                    BlockState ast = level.getBlockState(above);
                    if (ast.isAir()) break;
                    if (ast.getCollisionShape(level, above).isEmpty() || ast.getBlock() == Blocks.SAND
                            || ast.getBlock() == Blocks.RED_SAND || ast.getBlock() == Blocks.GRAVEL) {
                        if (!originalBlocks.containsKey(above)) {
                            originalBlocks.put(above, ast);
                            expandBounds(above);
                        }
                    } else {
                        break;
                    }
                }
                for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                    BlockPos side = immutable.relative(d);
                    BlockState sst = level.getBlockState(side);
                    if (!sst.isAir() && !sst.liquid() && sst.getCollisionShape(level, side).isEmpty()) {
                        if (!originalBlocks.containsKey(side)) {
                            originalBlocks.put(side, sst);
                            expandBounds(side);
                        }
                    }
                }
            }
        }

        void snapshotArenaRadius(int radius) {
            BlockPos center = BlockPos.containing(startPos.x, startPos.y, startPos.z);
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -6; dy <= 8; dy++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        BlockPos p = center.offset(dx, dy, dz).immutable();
                        if (!originalBlocks.containsKey(p)) {
                            originalBlocks.put(p, level.getBlockState(p));
                            expandBounds(p);
                        }
                    }
                }
            }
        }

        void setArenaBlock(BlockPos pos, BlockState state) {
            recordOriginalBlock(pos);
            level.setBlockAndUpdate(pos, state);
        }
    }

    private static final class SavedModInventory {
        final ServerPlayer owner;
        final ServerLevel capturedLevel;
        final ItemStack[] main = new ItemStack[36];
        final ItemStack head;
        final ItemStack chest;
        final ItemStack legs;
        final ItemStack feet;
        final ItemStack offhand;
        final float health;
        final int foodLevel;
        final float saturation;
        final int xpLevel;
        final float xpProgress;
        final GameType gameMode;
        final List<MobEffectInstance> effects = new ArrayList<>();

        SavedModInventory(ServerPlayer p) {
            this.owner = p;
            this.capturedLevel = getServerLevel(p);
            for (int i = 0; i < 36; i++) {
                ItemStack it = p.getInventory().getItem(i);
                main[i] = it == null ? ItemStack.EMPTY : it.copy();
            }
            head = ((LivingEntity) p).getItemBySlot(EquipmentSlot.HEAD).copy();
            chest = ((LivingEntity) p).getItemBySlot(EquipmentSlot.CHEST).copy();
            legs = ((LivingEntity) p).getItemBySlot(EquipmentSlot.LEGS).copy();
            feet = ((LivingEntity) p).getItemBySlot(EquipmentSlot.FEET).copy();
            offhand = ((LivingEntity) p).getItemBySlot(EquipmentSlot.OFFHAND).copy();
            health = Math.max(1.0f, ((LivingEntity) p).getHealth());
            foodLevel = ((Player) p).getFoodData().getFoodLevel();
            saturation = ((Player) p).getFoodData().getSaturationLevel();
            xpLevel = ((Player) p).experienceLevel;
            xpProgress = ((Player) p).experienceProgress;
            gameMode = p.gameMode.getGameModeForPlayer();
            for (MobEffectInstance eff : ((LivingEntity) p).getActiveEffects()) {
                effects.add(new MobEffectInstance(eff));
            }
        }

        void restore(ServerPlayer p) {
            if (p == null) return;
            try {
                if (p.containerMenu != null) {
                    p.containerMenu.setCarried(ItemStack.EMPTY);
                }
            } catch (Throwable ignored) {}
            p.getInventory().clearContent();
            p.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            for (int i = 0; i < 36; i++) {
                p.getInventory().setItem(i, main[i] == null ? ItemStack.EMPTY : main[i].copy());
            }
            p.setItemSlot(EquipmentSlot.HEAD, head.copy());
            p.setItemSlot(EquipmentSlot.CHEST, chest.copy());
            p.setItemSlot(EquipmentSlot.LEGS, legs.copy());
            p.setItemSlot(EquipmentSlot.FEET, feet.copy());
            p.setItemSlot(EquipmentSlot.OFFHAND, offhand.copy());

            ((LivingEntity) p).removeAllEffects();
            for (MobEffectInstance eff : effects) {
                ((LivingEntity) p).addEffect(new MobEffectInstance(eff));
            }
            ((LivingEntity) p).setAbsorptionAmount(0.0f);
            ((LivingEntity) p).setHealth(Math.min(health, ((LivingEntity) p).getMaxHealth()));
            ((Player) p).getFoodData().setFoodLevel(foodLevel);
            ((Player) p).getFoodData().setSaturation(saturation);
            ((Entity) p).clearFire();
            ModVersionCompat.resetFallDistance((Entity) p);
            ((Player) p).experienceLevel = xpLevel;
            ((Player) p).experienceProgress = xpProgress;
            if (gameMode != null && p.gameMode.getGameModeForPlayer() != gameMode) {
                p.setGameMode(gameMode);
            }
            syncPlayerInventory(p);
        }
    }

    private void exitKitEditorBeforeSessionIfActive(ServerPlayer player) {
        UUID uuid = getUuid(player);
        SavedModInventory editorSnap = kitEditorSnapshots.remove(uuid);
        if (editorSnap != null) {
            editorSnap.restore(player);
        }
    }

    private void capturePlayerInventory(ServerPlayer player) {
        exitKitEditorBeforeSessionIfActive(player);
        savedInventories.put(getUuid(player), new SavedModInventory(player));
    }

    private void restorePlayerInventory(ServerPlayer player) {
        SavedModInventory snap = savedInventories.remove(getUuid(player));
        if (snap != null) {
            snap.restore(player);
        }
    }

    private synchronized boolean acquireCombatWorldRules(ServerLevel level, ServerPlayer notifyPlayer) {
        if (level == null) return false;
        WorldCombatRuleState state = worldRuleStates.computeIfAbsent(level, k -> new WorldCombatRuleState());
        state.activeSessions++;
        if (state.activeSessions == 1) {
            try {
                if (!ModVersionCompat.isLevelPvpAllowed(level)) {
                    state.previousPvp = Boolean.FALSE;
                    ModVersionCompat.setLevelPvpAllowed(level, true);
                    if (notifyPlayer != null) {
                        sendMsg(notifyPlayer, Component.literal("§eWorld PvP gamerule temporarily enabled for CPVP practice (will restore on exit)."));
                    }
                }
            } catch (Throwable ignored) {}
            try {
                if (level.getDifficulty() == Difficulty.PEACEFUL) {
                    MinecraftServer server = level.getServer();
                    if (server != null) {
                        state.previousDifficulty = Difficulty.PEACEFUL;
                        applyServerDifficulty(server, Difficulty.HARD);
                        if (notifyPlayer != null) {
                            sendMsg(notifyPlayer, Component.literal("§eWorld difficulty temporarily raised from Peaceful to Hard so crystals and anchors deal damage."));
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return true;
    }

    private synchronized void releaseCombatWorldRules(ServerLevel level) {
        if (level == null) return;
        WorldCombatRuleState state = worldRuleStates.get(level);
        if (state == null) return;
        state.activeSessions--;
        if (state.activeSessions <= 0) {
            worldRuleStates.remove(level);
            if (state.previousDifficulty != null) {
                try {
                    applyServerDifficulty(level.getServer(), state.previousDifficulty);
                } catch (Throwable ignored) {}
            }
            if (state.previousPvp != null) {
                try {
                    ModVersionCompat.setLevelPvpAllowed(level, state.previousPvp);
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void applyServerDifficulty(MinecraftServer server, Difficulty target) {
        if (server == null || target == null) return;
        try {
            server.getWorldData().setDifficulty(target);
        } catch (Throwable ignored) {}
        try {
            Method m = MinecraftServer.class.getMethod("setDifficulty", Difficulty.class, boolean.class);
            m.invoke(server, target, true);
        } catch (Throwable ignored) {}
    }

    public boolean hasActiveSessions() {
        return !activeSessions.isEmpty();
    }

    public static boolean isRefillAllowedForTier(Tier tier) {
        return tier == Tier.DUMMY || tier == Tier.CUSTOM;
    }

    public boolean refillActiveSessionKit(ServerPlayer player) {
        UUID uuid = getUuid(player);
        ActiveModSession s = activeSessions.get(uuid);
        if (s == null || s.mode == ActiveModSession.Mode.DRILL) {
            sendMsg(player, Component.literal("§c/refill can only be used during FFA Sandbox, Dummy Bot fights, or Custom Bot fights!"));
            return false;
        }
        if (s.countdownTicks > 0) {
            sendMsg(player, Component.literal("§eWait for the countdown to finish before using /refill!"));
            return false;
        }
        boolean allowed = (s.mode == ActiveModSession.Mode.FFA)
                || (s.mode == ActiveModSession.Mode.FIGHT && s.profile != null && isRefillAllowedForTier(s.profile.getTier()));
        if (!allowed) {
            sendMsg(player, Component.literal("§c/refill can only be used during FFA Sandbox, Dummy Bot fights, or Custom Bot fights!"));
            return false;
        }
        BotSettings settings = engine.getSettings(uuid);
        equipKitOnNmsPlayer(player, settings, getOrLoadCustomKitLayout(uuid), true, true);
        s.lowItemMonitor.captureBaseline(countModPlayerConsumables(player), settings.isInfiniteTotems());
        s.lastPlayerEffectiveHp = ((LivingEntity) player).getHealth() + ((LivingEntity) player).getAbsorptionAmount();
        playModSound(player, "item.armor.equip_netherite", 0.8f, 1.25f);
        sendMsg(player, Component.literal("§a§l✔ KIT REFILLED! §7Your kit, totems & health have been restored."));
        return true;
    }

    public static Map<LowItemMonitor.TrackedItem, Integer> countModPlayerConsumables(ServerPlayer player) {
        Map<LowItemMonitor.TrackedItem, Integer> counts = new EnumMap<>(LowItemMonitor.TrackedItem.class);
        if (player == null) return counts;
        Inventory inv = player.getInventory();
        for (int i = 0; i < 36; i++) {
            addModTrackedConsumable(counts, inv.getItem(i));
        }
        addModTrackedConsumable(counts, ((LivingEntity) player).getOffhandItem());
        return counts;
    }

    private static void addModTrackedConsumable(Map<LowItemMonitor.TrackedItem, Integer> counts, ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() <= 0) return;
        Item it = stack.getItem();
        LowItemMonitor.TrackedItem tracked = null;
        if (it == Items.END_CRYSTAL) tracked = LowItemMonitor.TrackedItem.END_CRYSTAL;
        else if (it == Items.OBSIDIAN) tracked = LowItemMonitor.TrackedItem.OBSIDIAN;
        else if (it == Items.ENDER_PEARL) tracked = LowItemMonitor.TrackedItem.ENDER_PEARL;
        else if (it == Items.GOLDEN_APPLE) tracked = LowItemMonitor.TrackedItem.GOLDEN_APPLE;
        else if (it == Items.ENCHANTED_GOLDEN_APPLE) tracked = LowItemMonitor.TrackedItem.ENCHANTED_GOLDEN_APPLE;
        else if (it == Items.RESPAWN_ANCHOR) tracked = LowItemMonitor.TrackedItem.RESPAWN_ANCHOR;
        else if (it == Items.GLOWSTONE) tracked = LowItemMonitor.TrackedItem.GLOWSTONE;
        else if (it == Items.EXPERIENCE_BOTTLE) tracked = LowItemMonitor.TrackedItem.EXPERIENCE_BOTTLE;
        else if (it == Items.TOTEM_OF_UNDYING) tracked = LowItemMonitor.TrackedItem.TOTEM;
        else if (it == Items.SPLASH_POTION) tracked = LowItemMonitor.TrackedItem.SPLASH_POTION;
        if (tracked != null) {
            counts.merge(tracked, stack.getCount(), Integer::sum);
        }
    }

    public static void sendLowItemRefillReminder(ServerPlayer player) {
        if (player == null || player.hasDisconnected()) return;
        playModSound(player, "block.note_block.chime", 0.45f, 1.35f);
        try {
            MutableComponent msg = Component.literal("§8▸ §eLooks like your running low on items! Type ")
                    .append(buildClickableBadge("§b§l/refill", "/refill", "§bClick to run /refill"))
                    .append(Component.literal(" §eto get a restock!"));
            sendMsg(player, msg);
        } catch (Throwable ignored) {
            sendMsg(player, Component.literal("§8▸ §e" + LowItemMonitor.LOW_ITEM_MESSAGE));
        }
    }

    public void refillFfaKit(ServerPlayer player) {
        UUID uuid = getUuid(player);
        ActiveModSession s = activeSessions.get(uuid);
        if (s == null || s.mode != ActiveModSession.Mode.FFA) {
            sendMsg(player, Component.literal("§c/cpvp ffa refill can only be used during an active FFA Sandbox session!"));
            return;
        }
        refillActiveSessionKit(player);
    }

    public void startFight(ServerPlayer player, Tier overrideTier, int overrideCount) {
        UUID uuid = getUuid(player);
        if (activeSessions.containsKey(uuid)) {
            sendMsg(player, Component.literal("§cYou are already in an active session! Run /cpvp leave first."));
            return;
        }
        BotSettings s = engine.getSettings(uuid);
        if (overrideTier != null) s.setTier(overrideTier);
        if (overrideCount > 0) s.setBotCount(overrideCount);
        engine.saveSettings(uuid);

        TierProfile tp = engine.getEffectiveTierProfile(s.getTier(), s);
        ActiveModSession session = new ActiveModSession(player, ActiveModSession.Mode.FIGHT, null, s, tp);
        session.worldRulesAcquired = acquireCombatWorldRules(session.level, player);
        session.snapshotArenaRadius(18);
        clearNearbyHostileMobs(session.level, session.startPos);

        capturePlayerInventory(player);
        if (player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
            player.setGameMode(GameType.SURVIVAL);
        }
        equipKitOnNmsPlayer(player, s, getOrLoadCustomKitLayout(uuid), true, false);
        session.lastPlayerEffectiveHp = ((LivingEntity) player).getHealth() + ((LivingEntity) player).getAbsorptionAmount();

        int count = Math.max(1, Math.min(5, s.getBotCount()));
        Vec3 pPos = ModVersionCompat.getPosition(player);
        double yawRad = Math.toRadians(((Entity) player).getYRot());
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double span = count <= 1 ? 0.0 : Math.min(140.0, (count - 1) * 36.0);

        BotSettings botKitSettings = s.createBotKitSettingsForTier(tp.getTier());
        boolean isDummySession = tp.getTier() == Tier.DUMMY || (tp.getTier() == Tier.CUSTOM && s.isCustomBotDummyMode());

        for (int i = 0; i < count; i++) {
            double deg = count <= 1 ? 0.0 : (-span / 2.0 + (span * i / (count - 1)));
            double rad = Math.toRadians(deg);
            double rx = fx * Math.cos(rad) - fz * Math.sin(rad);
            double rz = fx * Math.sin(rad) + fz * Math.cos(rad);
            Vec3 rawSpawn = new Vec3(pPos.x + rx * 8.0, pPos.y, pPos.z + rz * 8.0);
            Vec3 safeSpawn = findSafeSurfacePos(session.level, rawSpawn);
            if (isDummySession && s.isDummySpawnInHole()) {
                BlockPos holeFeet = BlockPos.containing(safeSpawn.x, safeSpawn.y, safeSpawn.z);
                session.setArenaBlock(holeFeet.below(), Blocks.OBSIDIAN.defaultBlockState());
                session.setArenaBlock(holeFeet, Blocks.AIR.defaultBlockState());
                session.setArenaBlock(holeFeet.above(), Blocks.AIR.defaultBlockState());
                session.setArenaBlock(holeFeet.above(2), Blocks.AIR.defaultBlockState());
                for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                    session.setArenaBlock(holeFeet.relative(d), Blocks.OBSIDIAN.defaultBlockState());
                }
                safeSpawn = new Vec3(holeFeet.getX() + 0.5, holeFeet.getY() + 0.05, holeFeet.getZ() + 0.5);
            }
            String name = tp.getTier().getBotEntityName(i + 1, count);
            ServerPlayer botEntity = createModFakePlayer(session.level, name, safeSpawn.x, safeSpawn.y, safeSpawn.z, ((Entity) player).getYRot() + 180.0f, 0.0f);
            assignModBotTierColor(botEntity, tp.getTier());
            equipKitOnNmsPlayer(botEntity, botKitSettings, null, false, true);
            broadcastModEquipment(botEntity);
            ModBotAgent agent = new ModBotAgent(botEntity, player, session.level, s, tp, session.tracker, session.originalBlocks);
            agent.setArenaCenter(session.startPos);
            session.botAgents.add(agent);
            session.lastBotEffectiveHp.put(agent, ((LivingEntity) botEntity).getHealth() + ((LivingEntity) botEntity).getAbsorptionAmount());
        }
        for (ModBotAgent agent : session.botAgents) {
            agent.setTeammates(session.botAgents);
        }

        activeSessions.put(uuid, session);
        engine.ensureTickSchedulerRunning(session.level.getServer());
        String cleanTierName = ModText.toLegacy(tp.getName());
        playModSound(player, "block.note_block.pling", 1.0f, 1.0f);
        String sub = count > 1 ? ("§71v" + count + " Multi-Bot Fight starting soon...") : "§7Fight starting soon...";
        sendTitle(player, "§e5", sub, 2, 14, 4);
        sendMsg(player, Component.literal("§a§lFIGHT STARTING! §7(1v" + count + " vs " + cleanTierName + "§7)"));
    }

    public void startDrill(ServerPlayer player, DrillType type) {
        UUID uuid = getUuid(player);
        if (activeSessions.containsKey(uuid)) {
            sendMsg(player, Component.literal("§cYou are already in an active session! Run /cpvp leave first."));
            return;
        }
        BotSettings s = engine.getSettings(uuid);
        TierProfile tp = engine.getEffectiveTierProfile(s.getDrillBotTier(), s);
        ActiveModSession session = new ActiveModSession(player, ActiveModSession.Mode.DRILL, type, s, tp);
        session.worldRulesAcquired = acquireCombatWorldRules(session.level, player);
        session.snapshotArenaRadius(16);
        clearNearbyHostileMobs(session.level, session.startPos);

        capturePlayerInventory(player);
        if (player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
            player.setGameMode(GameType.SURVIVAL);
        }

        setupDrillArenaAndKit(session);
        session.lastPlayerEffectiveHp = ((LivingEntity) player).getHealth() + ((LivingEntity) player).getAbsorptionAmount();

        activeSessions.put(uuid, session);
        engine.ensureTickSchedulerRunning(session.level.getServer());
        playModSound(player, "block.note_block.pling", 1.0f, 1.0f);
        sendTitle(player, "§b§l3", "§fDrill: " + type.getTitle(), 2, 18, 2);
        sendMsg(player, Component.literal("§b§lDRILL STARTING: §f" + type.getTitle() + " §7(" + type.getDescription() + ")"));
    }

    private void setupDrillArenaAndKit(ActiveModSession session) {
        ServerPlayer player = session.player;
        BotSettings s = session.settings;
        DrillType type = session.drillType;
        double intensityMult = s.getDrillIntensity().getMultiplier();

        // Start with player's armor & base settings
        equipKitOnNmsPlayer(player, s, getOrLoadCustomKitLayout(getUuid(player)), true, true);
        Inventory inv = player.getInventory();
        HolderGetter<Enchantment> enchLookup = ModVersionCompat.getEnchantmentLookup(player);

        Vec3 pPos = ModVersionCompat.getPosition(player);
        double yawRad = Math.toRadians(((Entity) player).getYRot());
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);

        switch (type) {
            case CRYSTAL_SPEED -> {
                inv.clearContent();
                inv.setItem(0, buildConfiguredStack(getSwordIconItem(s.getSwordTier()), s, enchLookup));
                inv.setItem(1, new ItemStack(Items.END_CRYSTAL, 64));
                inv.setItem(2, new ItemStack(Items.OBSIDIAN, 64));
                inv.setItem(3, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 64));
                player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));

                // Place obsidian base 2 blocks ahead and dummy 3.5 blocks ahead
                BlockPos obsBase = BlockPos.containing(pPos.x + fx * 2.2, pPos.y, pPos.z + fz * 2.2);
                session.setArenaBlock(obsBase, Blocks.OBSIDIAN.defaultBlockState());

                ServerPlayer botEntity = createModFakePlayer(session.level, "CrystalDummy",
                        pPos.x + fx * 3.6, pPos.y, pPos.z + fz * 3.6, ((Entity) player).getYRot() + 180.0f, 0.0f);
                assignModBotTierColor(botEntity, session.profile.getTier());
                equipKitOnNmsPlayer(botEntity, s, null, false, true);
                broadcastModEquipment(botEntity);
                ModBotAgent agent = new ModBotAgent(botEntity, player, session.level, s, session.profile, session.tracker, session.originalBlocks);
                agent.setPassive(true);
                agent.setDrillMode(DrillType.CRYSTAL_SPEED, intensityMult);
                session.botAgents.add(agent);
            }
            case ANCHOR_TRAINER -> {
                inv.clearContent();
                inv.setItem(0, new ItemStack(Items.RESPAWN_ANCHOR, 64));
                inv.setItem(1, new ItemStack(Items.GLOWSTONE, 64));
                inv.setItem(2, buildConfiguredStack(getSwordIconItem(s.getSwordTier()), s, enchLookup));
                inv.setItem(3, new ItemStack(Items.END_CRYSTAL, 64));
                inv.setItem(4, new ItemStack(Items.OBSIDIAN, 64));
                player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));

                // Build 1x1 Obsidian Hole 3 blocks in front of player (1:1 with AnchorDrill.java)
                BlockPos dummyFeet = BlockPos.containing(pPos.x + fx * 3.0, pPos.y, pPos.z + fz * 3.0);
                session.setArenaBlock(dummyFeet.below(), Blocks.OBSIDIAN.defaultBlockState());
                session.setArenaBlock(dummyFeet, Blocks.AIR.defaultBlockState());
                session.setArenaBlock(dummyFeet.above(), Blocks.AIR.defaultBlockState());
                session.setArenaBlock(dummyFeet.above(2), Blocks.AIR.defaultBlockState());
                for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                    session.setArenaBlock(dummyFeet.relative(d), Blocks.OBSIDIAN.defaultBlockState());
                }

                ServerPlayer botEntity = createModFakePlayer(session.level, "AnchorDummy",
                        dummyFeet.getX() + 0.5, dummyFeet.getY() + 0.05, dummyFeet.getZ() + 0.5,
                        ((Entity) player).getYRot() + 180.0f, 0.0f);
                assignModBotTierColor(botEntity, session.profile.getTier());
                equipKitOnNmsPlayer(botEntity, s, null, false, true);
                broadcastModEquipment(botEntity);
                ModBotAgent agent = new ModBotAgent(botEntity, player, session.level, s, session.profile, session.tracker, session.originalBlocks);
                agent.setPassive(true);
                agent.setDrillMode(DrillType.ANCHOR_TRAINER, intensityMult);
                session.botAgents.add(agent);
            }
            case PEARL_DODGE -> {
                inv.clearContent();
                inv.setItem(0, new ItemStack(Items.ENDER_PEARL, 16));
                inv.setItem(1, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 64));
                inv.setItem(2, new ItemStack(Items.ENDER_PEARL, 16));
                inv.setItem(3, buildConfiguredStack(getSwordIconItem(s.getSwordTier()), s, enchLookup));
                inv.setItem(4, new ItemStack(Items.OBSIDIAN, 64));
                for (int i = 5; i < 36; i++) {
                    inv.setItem(i, new ItemStack(Items.TOTEM_OF_UNDYING));
                }
                player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));

                BotSettings aggroSettings = s.clone();
                aggroSettings.setInfiniteTotems(true);
                ServerPlayer botEntity = createModFakePlayer(session.level, "PearlDodgeBot",
                        pPos.x + fx * 8.0, pPos.y, pPos.z + fz * 8.0, ((Entity) player).getYRot() + 180.0f, 0.0f);
                assignModBotTierColor(botEntity, session.profile.getTier());
                equipKitOnNmsPlayer(botEntity, aggroSettings, null, false, true);
                broadcastModEquipment(botEntity);
                ModBotAgent agent = new ModBotAgent(botEntity, player, session.level, aggroSettings, session.profile, session.tracker, session.originalBlocks);
                agent.setPassive(false);
                agent.setDrillMode(DrillType.PEARL_DODGE, intensityMult);
                session.botAgents.add(agent);
            }
            case TOTEM_SWAP -> {
                populateTotemSwapInventory(player, s, enchLookup);
                session.totemSwapRound = 0;
                session.totemSwapWaitingForPlayer = false;
                session.totemSwapTotalReactionMs = 0L;
                session.totemSwapFastestMs = Long.MAX_VALUE;
                session.totemSwapNextPopTick = Math.max(12, (int) Math.round((40 + new Random().nextInt(60)) / intensityMult));
            }
            case HIT_CRYSTAL -> {
                inv.clearContent();
                inv.setItem(0, buildConfiguredStack(getSwordIconItem(s.getSwordTier()), s, enchLookup));
                inv.setItem(1, new ItemStack(Items.END_CRYSTAL, 64));
                inv.setItem(2, new ItemStack(Items.OBSIDIAN, 64));
                inv.setItem(3, new ItemStack(Items.ENDER_PEARL, 16));
                inv.setItem(4, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 64));
                player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));

                ServerPlayer botEntity = createModFakePlayer(session.level, "HitCrystalDummy",
                        pPos.x + fx * 3.5, pPos.y, pPos.z + fz * 3.5, ((Entity) player).getYRot() + 180.0f, 0.0f);
                assignModBotTierColor(botEntity, session.profile.getTier());
                equipKitOnNmsPlayer(botEntity, s, null, false, true);
                broadcastModEquipment(botEntity);
                ModBotAgent agent = new ModBotAgent(botEntity, player, session.level, s, session.profile, session.tracker, session.originalBlocks);
                agent.setPassive(true);
                agent.setDrillMode(DrillType.HIT_CRYSTAL, intensityMult);
                session.botAgents.add(agent);
            }
            case HOLE_FIGHT -> {
                // Build a 3x3 interior Obsidian Pit (5x5 outer walls, 2 blocks high — 1:1 with HoleFightDrill.java)
                BlockPos center = BlockPos.containing(pPos.x, pPos.y, pPos.z);
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        session.setArenaBlock(center.offset(dx, -1, dz), Blocks.OBSIDIAN.defaultBlockState());
                        boolean wall = (Math.abs(dx) == 2 || Math.abs(dz) == 2);
                        for (int dy = 0; dy <= 1; dy++) {
                            session.setArenaBlock(center.offset(dx, dy, dz),
                                    wall ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState());
                        }
                    }
                }
                if (player.connection != null) {
                    player.connection.teleport(center.getX() - 0.5, center.getY() + 0.05, center.getZ() + 0.5, -90.0f, 10.0f);
                } else {
                    ((Entity) player).setPos(center.getX() - 0.5, center.getY() + 0.05, center.getZ() + 0.5);
                }
                BotSettings holeBotSettings = s.clone();
                holeBotSettings.setInfiniteTotems(true);
                ServerPlayer botEntity = createModFakePlayer(session.level, "HoleFightBot",
                        center.getX() + 1.5, center.getY() + 0.05, center.getZ() + 0.5, 90.0f, 10.0f);
                assignModBotTierColor(botEntity, session.profile.getTier());
                equipKitOnNmsPlayer(botEntity, holeBotSettings, null, false, true);
                broadcastModEquipment(botEntity);
                ModBotAgent agent = new ModBotAgent(botEntity, player, session.level, holeBotSettings, session.profile, session.tracker, session.originalBlocks);
                agent.setPassive(false);
                agent.setDrillMode(DrillType.HOLE_FIGHT, intensityMult);
                session.botAgents.add(agent);
            }
            case DOUBLE_HAND -> {
                inv.clearContent();
                inv.setItem(0, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 64));
                for (int i = 1; i < 36; i++) {
                    inv.setItem(i, new ItemStack(Items.TOTEM_OF_UNDYING));
                }
                player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                session.doubleHandPhase = 0;
                session.doubleHandNextEventTick = Math.max(20, (int) Math.round(55.0 / intensityMult));
            }
        }
        syncPlayerInventory(player);
    }

    private void populateTotemSwapInventory(ServerPlayer player, BotSettings s, HolderGetter<Enchantment> enchLookup) {
        Inventory inv = player.getInventory();
        inv.clearContent();
        for (int i = 0; i < 36; i++) {
            inv.setItem(i, new ItemStack(Items.TOTEM_OF_UNDYING));
        }
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        syncPlayerInventory(player);
    }

    public void startFfa(ServerPlayer player) {
        UUID uuid = getUuid(player);
        if (activeSessions.containsKey(uuid)) {
            sendMsg(player, Component.literal("§cYou are already in an active session! Run /cpvp leave first."));
            return;
        }
        BotSettings s = engine.getSettings(uuid);
        ActiveModSession session = new ActiveModSession(player, ActiveModSession.Mode.FFA, null, s, engine.getEffectiveTierProfile(s.getTier(), s));
        session.worldRulesAcquired = acquireCombatWorldRules(session.level, player);
        session.snapshotArenaRadius(18);
        clearNearbyHostileMobs(session.level, session.startPos);

        capturePlayerInventory(player);
        if (player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
            player.setGameMode(GameType.SURVIVAL);
        }
        equipKitOnNmsPlayer(player, s, getOrLoadCustomKitLayout(uuid), true, true);
        session.lastPlayerEffectiveHp = ((LivingEntity) player).getHealth() + ((LivingEntity) player).getAbsorptionAmount();

        activeSessions.put(uuid, session);
        engine.ensureTickSchedulerRunning(session.level.getServer());
        playModSound(player, "block.note_block.pling", 1.0f, 1.0f);
        sendTitle(player, "§e§l3", "§7FFA Sandbox starting in §b3s§7...", 2, 14, 4);
        sendMsg(player, Component.literal("§a§lFFA SANDBOX STARTING! §73-second countdown (/cpvp ffa refill or /cpvp leave)."));
    }

    public void leaveSession(ServerPlayer player) {
        ActiveModSession session = activeSessions.remove(getUuid(player));
        if (session == null) {
            sendMsg(player, Component.literal("§cYou are not in a fight, drill, or FFA session."));
            return;
        }
        session.tracker.finish(FightTracker.Result.FORFEIT);
        playModSound(player, "block.note_block.bass", 0.8f, 0.9f);
        cleanupSession(session, "§eYou left the session. Arena & inventory restored!");
    }

    @Override
    public void onPlayerDisconnect(Object rawPlayer) {
        if (rawPlayer instanceof ServerPlayer sp) {
            handlePlayerDisconnect(sp);
        }
    }

    @Override
    public void onPlayerListenerDisconnect(Object rawListener) {
        ServerPlayer sp = extractPlayerFromListener(rawListener);
        if (sp != null) {
            handlePlayerDisconnect(sp);
        }
    }

    public void handlePlayerDisconnect(ServerPlayer player) {
        if (player == null) return;
        UUID uuid = getUuid(player);

        // 1. Immediately end any active Fight / Drill / FFA and restore original inventory BEFORE PlayerList.save()
        ActiveModSession s = activeSessions.remove(uuid);
        if (s != null) {
            s.ending = true;
            s.tracker.finish(FightTracker.Result.FORFEIT);
            cleanupSession(s, null, true);
        }

        // 2. Restore Kit Editor inventory snapshot if player disconnected while editing kit
        kitEditorTransitioning.remove(uuid);
        SavedModInventory editorSnap = kitEditorSnapshots.remove(uuid);
        if (editorSnap != null) {
            try {
                editorSnap.restore(player);
            } catch (Throwable t) {
                System.err.println("[SuperCPVP] Error restoring kit editor inventory on disconnect: " + t.getMessage());
            }
        }

        // 3. Safety net: restore any stray combat inventory snapshot still mapped to this player
        SavedModInventory straySnap = savedInventories.remove(uuid);
        if (straySnap != null) {
            try {
                straySnap.restore(player);
            } catch (Throwable t) {
                System.err.println("[SuperCPVP] Error restoring stray combat snapshot on disconnect: " + t.getMessage());
            }
        }
    }

    public void stopAllSessions() {
        for (ActiveModSession s : new ArrayList<>(activeSessions.values())) {
            s.ending = true;
            s.tracker.finish(FightTracker.Result.FORFEIT);
            cleanupSession(s, "§eSession stopped.", true);
        }
        activeSessions.clear();
        if (!PENDING_INFO_REMOVALS.isEmpty()) {
            for (PendingInfoRemoval p : new ArrayList<>(PENDING_INFO_REMOVALS)) {
                sendPlayerInfoRemoveNow(p.level, p.botUuid);
            }
            PENDING_INFO_REMOVALS.clear();
        }
        // Restore EVERY active Kit Editor snapshot (previously dropped without restoring!)
        for (Map.Entry<UUID, SavedModInventory> e : new ArrayList<>(kitEditorSnapshots.entrySet())) {
            SavedModInventory snap = kitEditorSnapshots.remove(e.getKey());
            kitEditorTransitioning.remove(e.getKey());
            if (snap != null && snap.owner != null) {
                try {
                    snap.restore(snap.owner);
                } catch (Throwable ignored) {}
            }
        }
        // Safety net: restore any stray saved combat snapshots
        for (Map.Entry<UUID, SavedModInventory> e : new ArrayList<>(savedInventories.entrySet())) {
            SavedModInventory snap = savedInventories.remove(e.getKey());
            if (snap != null && snap.owner != null) {
                try {
                    snap.restore(snap.owner);
                } catch (Throwable ignored) {}
            }
        }
    }

    private void rollbackSessionBlocks(ActiveModSession s, boolean clearHistory) {
        if (s == null || s.level == null) return;
        if (!s.originalBlocks.isEmpty()) {
            List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(s.originalBlocks.entrySet());
            entries.sort(Comparator.comparingInt(e -> e.getKey().getY()));

            // Pass 1: Restore solid blocks bottom-up so foundations exist before plants/air (1:1 with BlockRollback.java)
            for (Map.Entry<BlockPos, BlockState> entry : entries) {
                BlockState orig = entry.getValue();
                if (!orig.isAir() && !orig.liquid() && !orig.getCollisionShape(s.level, entry.getKey()).isEmpty()) {
                    if (!s.level.getBlockState(entry.getKey()).equals(orig)) {
                        s.level.setBlockAndUpdate(entry.getKey(), orig);
                    }
                }
            }

            // Pass 2: Restore non-solid / air / plant / liquid blocks (clears obsidian, anchors, fire, water)
            for (Map.Entry<BlockPos, BlockState> entry : entries) {
                BlockState orig = entry.getValue();
                if (orig.isAir() || orig.liquid() || orig.getCollisionShape(s.level, entry.getKey()).isEmpty()) {
                    if (!s.level.getBlockState(entry.getKey()).equals(orig)) {
                        s.level.setBlockAndUpdate(entry.getKey(), orig);
                    }
                }
            }

            // Pass 3: Extinguish any stray Respawn Anchor fire directly above restored blocks
            for (Map.Entry<BlockPos, BlockState> entry : entries) {
                BlockPos above = entry.getKey().above();
                Block bAbove = s.level.getBlockState(above).getBlock();
                if (bAbove == Blocks.FIRE || bAbove == Blocks.SOUL_FIRE) {
                    BlockState origAbove = s.originalBlocks.get(above);
                    if (origAbove == null || (origAbove.getBlock() != Blocks.FIRE && origAbove.getBlock() != Blocks.SOUL_FIRE)) {
                        s.level.setBlockAndUpdate(above, Blocks.AIR.defaultBlockState());
                    }
                }
            }

            if (clearHistory) {
                s.originalBlocks.clear();
            }
        }

        // Sweep leftover EndCrystals, dropped items, XP orbs, and in-flight pearls/projectiles
        try {
            sweepEntitiesInBox(s.level, new AABB(
                    s.startPos.x - 80.0, s.startPos.y - 40.0, s.startPos.z - 80.0,
                    s.startPos.x + 80.0, s.startPos.y + 40.0, s.startPos.z + 80.0
            ));
            if (s.hasBounds) {
                sweepEntitiesInBox(s.level, new AABB(
                        s.minX - 16.0, s.minY - 12.0, s.minZ - 16.0,
                        s.maxX + 16.0, s.maxY + 12.0, s.maxZ + 16.0
                ));
            }
        } catch (Throwable ignored) {}
    }

    private static void sweepEntitiesInBox(ServerLevel level, AABB box) {
        for (EndCrystal ec : level.getEntitiesOfClass(EndCrystal.class, box)) {
            ((Entity) ec).discard();
        }
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box)) {
            ((Entity) item).discard();
        }
        for (ExperienceOrb orb : level.getEntitiesOfClass(ExperienceOrb.class, box)) {
            ((Entity) orb).discard();
        }
        for (Projectile proj : level.getEntitiesOfClass(Projectile.class, box)) {
            ((Entity) proj).discard();
        }
    }

    private void cleanupSession(ActiveModSession s, String msg) {
        cleanupSession(s, msg, false);
    }

    private void cleanupSession(ActiveModSession s, String msg, boolean immediateRollback) {
        if (s == null) return;
        s.ending = true;

        try {
            for (ModBotAgent agent : new ArrayList<>(s.botAgents)) {
                if (agent != null) {
                    agent.markEliminated();
                    despawnModFakePlayer(agent.getBot());
                }
            }
        } catch (Throwable t) {
            System.err.println("[SuperCPVP] Error despawning bots during cleanup: " + t.getMessage());
        }
        s.botAgents.clear();
        s.lastBotEffectiveHp.clear();

        // Roll back immediately (when disconnecting/stopping, clear history synchronously; otherwise also queue follow-up sweep)
        try {
            rollbackSessionBlocks(s, immediateRollback);
            if (!immediateRollback) {
                recentEndedRollbacks.add(new RecentRollbackGrace(s, 5));
            }
        } catch (Throwable t) {
            System.err.println("[SuperCPVP] Error rolling back arena blocks: " + t.getMessage());
        }

        if (s.worldRulesAcquired) {
            s.worldRulesAcquired = false;
            try {
                releaseCombatWorldRules(s.level);
            } catch (Throwable t) {
                System.err.println("[SuperCPVP] Error restoring combat world rules: " + t.getMessage());
            }
        }

        // ALWAYS restore player's original inventory & strip Super CPVP items even if disconnecting or switching dimensions!
        try {
            restorePlayerInventory(s.player);
        } catch (Throwable t) {
            System.err.println("[SuperCPVP] Error restoring player inventory: " + t.getMessage());
        }

        try {
            if (s.player != null && ((Entity) s.player).isAlive()) {
                boolean sameDimension = (getServerLevel(s.player) == s.level);
                if (sameDimension) {
                    Vec3 safe = findSafeSurfacePos(s.level, s.startPos);
                    ((Entity) s.player).setDeltaMovement(Vec3.ZERO);
                    ModVersionCompat.resetFallDistance((Entity) s.player);
                    ((Entity) s.player).clearFire();
                    if (!s.player.hasDisconnected() && s.player.connection != null) {
                        s.player.connection.teleport(safe.x, safe.y, safe.z, ((Entity) s.player).getYRot(), ((Entity) s.player).getXRot());
                    } else {
                        ((Entity) s.player).setPos(safe.x, safe.y, safe.z);
                    }
                }
                if (!s.player.hasDisconnected()) {
                    syncPlayerInventory(s.player);
                    if (msg != null) {
                        sendMsg(s.player, Component.literal(ModText.toLegacy(msg)));
                    }
                }
            }
        } catch (Throwable t) {
            System.err.println("[SuperCPVP] Error teleporting/notifying player after cleanup: " + t.getMessage());
        }
    }

    private static Vec3 findSafeSurfacePos(ServerLevel level, Vec3 origin) {
        BlockPos base = BlockPos.containing(origin.x, origin.y, origin.z);
        for (int dy = 0; dy <= 32; dy++) {
            BlockPos candidate = base.above(dy);
            if (ModBotAgent.isPassable(level, candidate) && ModBotAgent.isPassable(level, candidate.above())
                    && ModBotAgent.isSolidFloor(level, candidate.below())) {
                return new Vec3(candidate.getX() + 0.5, candidate.getY() + 0.05, candidate.getZ() + 0.5);
            }
        }
        for (int dy = 1; dy <= 16; dy++) {
            BlockPos candidate = base.below(dy);
            if (ModBotAgent.isPassable(level, candidate) && ModBotAgent.isPassable(level, candidate.above())
                    && ModBotAgent.isSolidFloor(level, candidate.below())) {
                return new Vec3(candidate.getX() + 0.5, candidate.getY() + 0.05, candidate.getZ() + 0.5);
            }
        }
        return new Vec3(origin.x, origin.y + 0.1, origin.z);
    }

    private static void clearNearbyHostileMobs(ServerLevel level, Vec3 center) {
        try {
            AABB box = new AABB(center.x - 40.0, center.y - 24.0, center.z - 40.0,
                    center.x + 40.0, center.y + 24.0, center.z + 40.0);
            for (Mob mob : level.getEntitiesOfClass(Mob.class, box)) {
                if (mob instanceof Enemy) {
                    ((Entity) mob).discard();
                }
            }
        } catch (Throwable ignored) {}
    }

    // ==================== MIXIN COMBAT, EXPLOSION & INTERACTION HOOKS ====================

    @SuppressWarnings("unchecked")
    public void onExplosionBlocks(Object rawLevel, Object rawCenter, Object rawBlocks, boolean isFire) {
        if (!(rawLevel instanceof ServerLevel level) || !(rawBlocks instanceof List<?> list) || list.isEmpty()) return;
        Vec3 centerVec = (rawCenter instanceof Vec3 v) ? v : null;

        List<ActiveModSession> candidates = new ArrayList<>(activeSessions.values());
        for (RecentRollbackGrace g : recentEndedRollbacks) {
            candidates.add(g.session);
        }
        if (candidates.isEmpty()) return;

        for (ActiveModSession s : candidates) {
            if (s.level != level) continue;
            BlockPos checkPos = centerVec != null
                    ? BlockPos.containing(centerVec.x, centerVec.y, centerVec.z)
                    : (list.get(0) instanceof BlockPos bp ? bp : null);
            if (checkPos != null && !s.isPosInDynamicArena(checkPos)) continue;
            for (Object obj : list) {
                if (obj instanceof BlockPos bp) {
                    s.recordOriginalBlock(bp);
                    if (isFire) {
                        s.recordOriginalBlock(bp.above());
                    }
                }
            }
        }
    }

    @Override
    public void onServerExplosionBlocks(Object rawExplosion, Object rawBlocks, boolean isFire) {
        if (rawExplosion == null || rawBlocks == null) return;
        Object lvl = ModVersionCompat.extractServerExplosionLevel(rawExplosion);
        Object ctr = ModVersionCompat.extractServerExplosionCenter(rawExplosion);
        onExplosionBlocks(lvl, ctr, rawBlocks, isFire);
    }

    @Override
    public boolean onPreDestroyBlockFromGameMode(Object rawGameMode, Object rawPos) {
        if (rawGameMode == null || rawPos == null) return false;
        Object p = ModVersionCompat.extractGameModePlayer(rawGameMode);
        Object lvl = ModVersionCompat.extractGameModeLevel(rawGameMode);
        return onPreDestroyBlock(p, lvl, rawPos);
    }

    public boolean onPreDestroyBlock(Object rawPlayer, Object rawLevel, Object rawPos) {
        if (!(rawPos instanceof BlockPos pos) || !(rawLevel instanceof ServerLevel level)) return false;
        if (rawPlayer instanceof ServerPlayer sp) {
            if (isPlayerInKitEditor(sp)) {
                syncPlayerInventory(sp);
                return true;
            }
            ActiveModSession s = activeSessions.get(getUuid(sp));
            if (s != null) {
                if (s.countdownTicks > 0) {
                    syncPlayerInventory(sp);
                    return true;
                }
                s.recordOriginalBlock(pos);
                return false;
            }
        }
        for (ActiveModSession s : activeSessions.values()) {
            if (s.level == level && s.isPosInDynamicArena(pos)) {
                s.recordOriginalBlock(pos);
            }
        }
        return false;
    }

    public boolean onUseItemOn(Object rawListener, Object rawPacket) {
        ServerPlayer player = extractPlayerFromListener(rawListener);
        if (player == null || !isOnServerThread(player)) return false;
        if (isPlayerInKitEditor(player)) {
            syncPlayerInventory(player);
            return true;
        }
        ActiveModSession s = activeSessions.get(getUuid(player));
        if (s == null) return false;
        if (s.countdownTicks > 0) {
            sendActionBar(player, "§ePre-placing locked during countdown!");
            syncPlayerInventory(player);
            return true;
        }

        if (rawPacket instanceof ServerboundUseItemOnPacket pkt) {
            InteractionHand hand = extractPacketHand(pkt);
            BlockHitResult hitResult = extractPacketHitResult(pkt);
            if (hand == null || hitResult == null) return false;
            ItemStack held = ((LivingEntity) player).getItemInHand(hand);
            BlockPos clickedPos = hitResult.getBlockPos();
            BlockState clickedState = s.level.getBlockState(clickedPos);

            // Record placed/modified block (and dependents) into originalBlocks for rollback
            s.recordOriginalBlock(clickedPos);
            BlockPos relativePos = clickedPos.relative(hitResult.getDirection());
            s.recordOriginalBlock(relativePos);

            // 1. Track End Crystal placement
            if (held != null && !held.isEmpty() && held.getItem() == Items.END_CRYSTAL) {
                Block b = clickedState.getBlock();
                if ((b == Blocks.OBSIDIAN || b == Blocks.BEDROCK) && s.level.isEmptyBlock(clickedPos.above())) {
                    s.tracker.getPlayerStats().recordCrystalPlaced();
                    Vec3 crystalVec = new Vec3(clickedPos.getX() + 0.5, clickedPos.getY() + 1.0, clickedPos.getZ() + 0.5);
                    for (ModBotAgent agent : s.botAgents) {
                        agent.notifyOpponentCrystalActivity(crystalVec);
                    }
                }
            }

            // 2. Track Respawn Anchor detonation
            if (clickedState.getBlock() == Blocks.RESPAWN_ANCHOR) {
                int charges = clickedState.getValue(RespawnAnchorBlock.CHARGE);
                boolean holdingGlowstone = (held != null && !held.isEmpty() && held.getItem() == Items.GLOWSTONE);
                if (charges > 0 && (!holdingGlowstone || charges >= 4) && !ModVersionCompat.canAnchorSetSpawn(s.level, clickedPos)) {
                    s.tracker.getPlayerStats().recordAnchorDetonated();
                    if (s.mode == ActiveModSession.Mode.DRILL && s.drillType == DrillType.ANCHOR_TRAINER) {
                        s.drillScore += 1.0;
                        playModSound(player, "entity.experience_orb.pickup", 0.7f, 1.35f);
                    }
                }
            }
        }
        return false;
    }

    public boolean onUseItem(Object rawListener, Object rawPacket) {
        ServerPlayer player = extractPlayerFromListener(rawListener);
        if (player == null || !isOnServerThread(player)) return false;
        if (isPlayerInKitEditor(player)) {
            syncPlayerInventory(player);
            return true;
        }
        ActiveModSession s = activeSessions.get(getUuid(player));
        if (s == null) return false;
        if (s.countdownTicks > 0) {
            syncPlayerInventory(player);
            return true;
        }

        if (rawPacket instanceof ServerboundUseItemPacket pkt) {
            InteractionHand hand = extractPacketHand(pkt);
            if (hand == null) return false;
            ItemStack held = ((LivingEntity) player).getItemInHand(hand);
            if (held != null && !held.isEmpty() && held.getItem() == Items.ENDER_PEARL) {
                if (!ModVersionCompat.isOnCooldown(player, held)) {
                    s.tracker.getPlayerStats().recordPearlThrown();
                    if (s.mode == ActiveModSession.Mode.DRILL && s.drillType == DrillType.PEARL_DODGE) {
                        s.drillScore += 1.0;
                        if (held.getCount() <= 4) {
                            held.setCount(16);
                        }
                    }
                }
            }
        }
        return false;
    }

    private static InteractionHand extractPacketHand(Object pkt) {
        if (pkt == null) return InteractionHand.MAIN_HAND;
        for (String name : new String[]{"hand", "getHand", "method_12554", "method_12556"}) {
            try {
                Method m = pkt.getClass().getMethod(name);
                Object res = m.invoke(pkt);
                if (res instanceof InteractionHand h) return h;
            } catch (Throwable ignored) {}
        }
        return InteractionHand.MAIN_HAND;
    }

    private static BlockHitResult extractPacketHitResult(Object pkt) {
        if (pkt == null) return null;
        for (String name : new String[]{"hitResult", "getHitResult", "method_12543"}) {
            try {
                Method m = pkt.getClass().getMethod(name);
                Object res = m.invoke(pkt);
                if (res instanceof BlockHitResult bhr) return bhr;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public boolean onInteract(Object rawListener, Object rawPacket) {
        ServerPlayer player = extractPlayerFromListener(rawListener);
        if (player == null || !isOnServerThread(player)) return false;
        if (isPlayerInKitEditor(player)) return true;
        ActiveModSession s = activeSessions.get(getUuid(player));
        return s != null && s.countdownTicks > 0;
    }

    public boolean onPlayerAction(Object rawListener, Object rawPacket) {
        ServerPlayer player = extractPlayerFromListener(rawListener);
        if (player == null || !isOnServerThread(player)) return false;
        if (isPlayerInKitEditor(player)) {
            syncPlayerInventory(player);
            return true;
        }
        ActiveModSession s = activeSessions.get(getUuid(player));
        if (s == null) return false;
        if (s.countdownTicks > 0) {
            syncPlayerInventory(player);
            return true;
        }
        if (rawPacket instanceof ServerboundPlayerActionPacket pkt) {
            BlockPos pos = pkt.getPos();
            if (pos != null) {
                s.recordOriginalBlock(pos);
            }
        }
        return false;
    }

    public void onPlayerSwing(Object rawListener) {
        ServerPlayer player = extractPlayerFromListener(rawListener);
        if (player == null || !isOnServerThread(player)) return;
        ActiveModSession s = activeSessions.get(getUuid(player));
        if (s != null && s.countdownTicks <= 0 && isSwordOrAxe(((LivingEntity) player).getMainHandItem())) {
            s.tracker.getPlayerStats().recordMeleeSwing();
            s.lastPlayerSwingTick = s.ticks;
        }
    }

    public boolean onPlayerAttack(Object rawPlayer, Object rawTarget) {
        if (!(rawPlayer instanceof ServerPlayer player)) return false;
        if (isPlayerInKitEditor(player)) return true;
        ActiveModSession s = activeSessions.get(getUuid(player));
        if (s == null) return false;
        if (s.countdownTicks > 0) return true;

        if (rawTarget instanceof ServerPlayer targetPlayer) {
            for (ModBotAgent agent : s.botAgents) {
                if (agent.getBot() == targetPlayer) {
                    s.tracker.getPlayerStats().recordMeleeHit();
                    if (s.lastPlayerSwingTick != s.ticks && isSwordOrAxe(((LivingEntity) player).getMainHandItem())) {
                        s.tracker.getPlayerStats().recordMeleeSwing();
                        s.lastPlayerSwingTick = s.ticks;
                    }
                    s.lastMeleeHitOnDummyTick = s.ticks;
                    break;
                }
            }
        }
        return false;
    }

    public boolean onCrystalPreHurt(Object rawCrystal, Object rawSource, float amount) {
        if (!(rawCrystal instanceof EndCrystal crystal) || ((Entity) crystal).isRemoved()) return false;
        if (!(rawSource instanceof DamageSource source)) return false;

        Entity attacker = source.getEntity();
        if (attacker instanceof ServerPlayer sp) {
            ActiveModSession s = activeSessions.get(getUuid(sp));
            if (s != null) {
                if (s.countdownTicks > 0) return true;
                s.tracker.getPlayerStats().recordCrystalBroken();
                Vec3 cPos = ModVersionCompat.getPosition(crystal);
                for (ModBotAgent agent : s.botAgents) {
                    agent.notifyOpponentCrystalActivity(cPos);
                }

                if (s.mode == ActiveModSession.Mode.DRILL) {
                    if (s.drillType == DrillType.CRYSTAL_SPEED) {
                        s.drillScore += 1.0;
                        playModSound(sp, "entity.experience_orb.pickup", 0.65f, 1.35f);
                    } else if (s.drillType == DrillType.HIT_CRYSTAL) {
                        if (s.ticks - s.lastMeleeHitOnDummyTick <= 26) {
                            s.drillScore += 1.0;
                            s.lastMeleeHitOnDummyTick = -100;
                            playModSound(sp, "entity.experience_orb.pickup", 0.8f, 1.45f);
                            sendMsg(sp, Component.literal("§a§l★ HIT-CRYSTAL COMBO #" + (int) s.drillScore + "!"));
                        }
                    }
                }
            }
        }
        return false;
    }

    public boolean onEntityPreHurt(Object rawEntity, Object rawSource, float amount) {
        if (!(rawEntity instanceof ServerPlayer sp)) return false;
        if (isPlayerInKitEditor(sp)) return true;

        ActiveModSession s = activeSessions.get(getUuid(sp));
        if (s != null) {
            if (s.countdownTicks > 0 || s.ending) return true;
            if (s.mode == ActiveModSession.Mode.DRILL && (s.drillType == DrillType.CRYSTAL_SPEED
                    || s.drillType == DrillType.ANCHOR_TRAINER || s.drillType == DrillType.HIT_CRYSTAL
                    || s.drillType == DrillType.TOTEM_SWAP || s.drillType == DrillType.DOUBLE_HAND)) {
                return true;
            }
            return false;
        }

        // Check if sp is a bot in an active session during countdown or already eliminated/ending
        for (ActiveModSession active : activeSessions.values()) {
            for (ModBotAgent agent : active.botAgents) {
                if (agent.getBot() == sp) {
                    if (active.countdownTicks > 0 || active.ending || agent.isEliminated()) return true;
                    if (agent.isInstantAutoTotem()) {
                        agent.instantHackerAutoTotem();
                    }
                }
            }
        }
        return false;
    }

    /**
     * Called at RETURN of {@code LivingEntity.checkTotemDeathProtection(DamageSource)}.
     * - When {@code poppedTotem == true}: records exact totem pop for player or bot (including Hacker!).
     * - When {@code poppedTotem == false}: intercepts fatal damage before {@code die()} runs so players
     *   and drill dummies NEVER hit the death screen or lose their inventory!
     */
    public boolean onTotemOrLethalCheck(Object rawEntity, Object rawSource, boolean poppedTotem) {
        if (!(rawEntity instanceof ServerPlayer sp)) return false;

        // 1. Check if sp is a session player
        ActiveModSession playerSession = activeSessions.get(getUuid(sp));
        if (playerSession != null) {
            if (poppedTotem) {
                playerSession.tracker.getPlayerStats().recordTotemPop();
                if (playerSession.mode == ActiveModSession.Mode.DRILL) {
                    playerSession.drillPlayerPops++;
                }
                for (ModBotAgent agent : playerSession.botAgents) {
                    agent.notifyOpponentPoppedTotem();
                }
                if (playerSession.settings.isInfiniteTotems()
                        || (playerSession.mode == ActiveModSession.Mode.DRILL && playerSession.settings.isDrillInfiniteTotems())) {
                    sp.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                    syncPlayerInventory(sp);
                }
                return false;
            }

            // Player had NO totem and health reached <= 0! Intercept death before die() runs!
            playerSession.ending = true;
            ((LivingEntity) sp).setHealth(((LivingEntity) sp).getMaxHealth());
            ((LivingEntity) sp).setAbsorptionAmount(0.0f);
            MinecraftServer server = playerSession.level.getServer();
            if (server != null) {
                final ActiveModSession sessionToFinish = playerSession;
                server.execute(() -> {
                    if (activeSessions.remove(getUuid(sp)) != null) {
                        if (sessionToFinish.mode == ActiveModSession.Mode.FIGHT) {
                            finishFight(sessionToFinish, FightTracker.Result.BOT_WON);
                        } else if (sessionToFinish.mode == ActiveModSession.Mode.DRILL) {
                            failDrill(sessionToFinish, "§c§lDRILL ENDED! §7You ran out of totems.");
                        } else {
                            cleanupSession(sessionToFinish, "§eFFA session ended. Arena & inventory restored!");
                        }
                    }
                });
            }
            return true;
        }

        // 2. Check if sp is a Bot in any active session
        for (ActiveModSession s : activeSessions.values()) {
            for (ModBotAgent agent : s.botAgents) {
                if (agent.getBot() == sp) {
                    if (poppedTotem) {
                        agent.notifyBotPoppedTotem();
                        if (s.mode == ActiveModSession.Mode.DRILL && s.drillType == DrillType.HOLE_FIGHT) {
                            s.drillBotPops++;
                            playModSound(s.player, "entity.experience_orb.pickup", 0.7f, 1.35f);
                        }
                        return false;
                    }
                    // Keep passive drill dummies or HoleFight/PearlDodge bots alive forever
                    if (agent.isPassive() || s.mode == ActiveModSession.Mode.DRILL) {
                        ((LivingEntity) sp).setHealth(((LivingEntity) sp).getMaxHealth());
                        sp.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                        broadcastModEquipment(sp);
                        if (s.drillType == DrillType.HOLE_FIGHT) {
                            s.drillBotPops++;
                            playModSound(s.player, "entity.experience_orb.pickup", 0.7f, 1.35f);
                        }
                        return true;
                    }
                    // Fight bot had NO totem and took lethal damage!
                    // Intercept BEFORE vanilla ServerPlayer.die() executes on the fake bot (prevents 36-stack
                    // death loot bursts, death-message spam, PacketSendListener NPEs, and client-side despawn races).
                    ((LivingEntity) sp).setHealth(1.0f);
                    ((LivingEntity) sp).setAbsorptionAmount(0.0f);
                    agent.markEliminated();

                    boolean allEliminated = true;
                    for (ModBotAgent other : s.botAgents) {
                        if (!other.isEliminated() && ((Entity) other.getBot()).isAlive()) {
                            allEliminated = false;
                            break;
                        }
                    }
                    if (allEliminated && s.mode == ActiveModSession.Mode.FIGHT) {
                        s.ending = true;
                    }

                    MinecraftServer server = s.level.getServer();
                    if (server != null) {
                        final ActiveModSession sessionRef = s;
                        final ModBotAgent eliminatedAgent = agent;
                        final ServerPlayer eliminatedBot = sp;
                        server.execute(() -> {
                            sessionRef.botAgents.remove(eliminatedAgent);
                            sessionRef.lastBotEffectiveHp.remove(eliminatedAgent);
                            despawnModFakePlayer(eliminatedBot);
                            if (sessionRef.mode == ActiveModSession.Mode.FIGHT && sessionRef.botAgents.isEmpty()) {
                                if (activeSessions.remove(getUuid(sessionRef.player)) != null) {
                                    finishFight(sessionRef, FightTracker.Result.PLAYER_WON);
                                }
                            }
                        });
                    }
                    return true;
                }
            }
        }
        return false;
    }

    public void onCompleteUsingItem(Object rawEntity) {
        if (!(rawEntity instanceof ServerPlayer sp)) return;
        ItemStack useItem = ((LivingEntity) sp).getUseItem();
        if (useItem == null || useItem.isEmpty()) return;
        Item it = useItem.getItem();
        if (it != Items.ENCHANTED_GOLDEN_APPLE && it != Items.GOLDEN_APPLE) return;

        ActiveModSession s = activeSessions.get(getUuid(sp));
        if (s != null) {
            s.tracker.getPlayerStats().recordGappleEaten();
            return;
        }
        for (ActiveModSession active : activeSessions.values()) {
            for (ModBotAgent agent : active.botAgents) {
                if (agent.getBot() == sp) {
                    active.tracker.getBotStats().recordGappleEaten();
                    return;
                }
            }
        }
    }

    // ==================== MAIN SERVER TICK LOOP ====================

    public void onServerTick(Object rawServer) {
        if (rawServer instanceof MinecraftServer server) {
            int tc = server.getTickCount();
            if (tc == lastTickCount) return;
            lastTickCount = tc;

            // Send Alpha Build notice once in chat to every real player who joins the world/server
            if (UltimateCpvpModEngine.IS_ALPHA_BUILD && tc % 20 == 0) {
                try {
                    Set<UUID> notified = engine.getAlphaNotifiedPlayers();
                    for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                        if (sp == null || sp.connection instanceof FakePacketListener || sp.hasDisconnected()) continue;
                        if (notified.add(getUuid(sp))) {
                            sendMsg(sp, Component.literal("§6§l[ALPHA] §e" + UltimateCpvpModEngine.formatAlphaNotice()));
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }

        // Process 1-tick deferred PlayerInfo removals AFTER entity & waypoint removal packets have flushed
        if (!PENDING_INFO_REMOVALS.isEmpty()) {
            List<PendingInfoRemoval> done = new ArrayList<>();
            for (PendingInfoRemoval p : PENDING_INFO_REMOVALS) {
                p.delayTicks--;
                if (p.delayTicks <= 0) {
                    sendPlayerInfoRemoveNow(p.level, p.botUuid);
                    done.add(p);
                }
            }
            if (!done.isEmpty()) {
                PENDING_INFO_REMOVALS.removeAll(done);
            }
        }

        // Process post-end follow-up rollback sweeps (handles lethal explosion blocks/fire created on death tick!)
        if (!recentEndedRollbacks.isEmpty()) {
            List<RecentRollbackGrace> toRemove = new ArrayList<>();
            for (RecentRollbackGrace g : recentEndedRollbacks) {
                g.ticksRemaining--;
                if (g.ticksRemaining == 4 || g.ticksRemaining <= 0) {
                    rollbackSessionBlocks(g.session, g.ticksRemaining <= 0);
                }
                if (g.ticksRemaining <= 0) {
                    toRemove.add(g);
                }
            }
            if (!toRemove.isEmpty()) {
                recentEndedRollbacks.removeAll(toRemove);
            }
        }

        // Clean up any disconnected or dimension-changed players in Kit Editor
        if (!kitEditorSnapshots.isEmpty() && rawServer instanceof MinecraftServer server) {
            Iterator<Map.Entry<UUID, SavedModInventory>> kitIt = kitEditorSnapshots.entrySet().iterator();
            while (kitIt.hasNext()) {
                Map.Entry<UUID, SavedModInventory> entry = kitIt.next();
                SavedModInventory snap = entry.getValue();
                ServerPlayer p = findServerPlayer(server, entry.getKey());
                boolean dimChanged = (p != null && snap.capturedLevel != null && getServerLevel(p) != snap.capturedLevel);
                if (p == null || p.hasDisconnected() || dimChanged) {
                    ServerPlayer restoreTarget = (p != null) ? p : snap.owner;
                    if (restoreTarget != null) {
                        snap.restore(restoreTarget);
                    }
                    kitIt.remove();
                    kitEditorTransitioning.remove(entry.getKey());
                }
            }
        }

        if (activeSessions.isEmpty()) return;

        Iterator<Map.Entry<UUID, ActiveModSession>> it = activeSessions.entrySet().iterator();
        while (it.hasNext()) {
            ActiveModSession s = it.next().getValue();
            try {
            if (s.player.hasDisconnected()) {
                it.remove();
                s.tracker.finish(FightTracker.Result.FORFEIT);
                cleanupSession(s, null, true);
                continue;
            }
            if (getServerLevel(s.player) != s.level) {
                it.remove();
                s.tracker.finish(FightTracker.Result.FORFEIT);
                cleanupSession(s, "§eYou left the arena world. Super CPVP items removed and original inventory restored!", false);
                continue;
            }
            if (!((Entity) s.player).isAlive() || ((LivingEntity) s.player).getHealth() <= 0.0f) {
                it.remove();
                if (s.mode == ActiveModSession.Mode.FIGHT) {
                    finishFight(s, FightTracker.Result.BOT_WON);
                } else {
                    cleanupSession(s, "§cSession ended.");
                }
                continue;
            }

            // Track damage taken by player across the entire tick (including absorption)
            float curPlayerEffHp = ((LivingEntity) s.player).getHealth() + ((LivingEntity) s.player).getAbsorptionAmount();
            if (curPlayerEffHp < s.lastPlayerEffectiveHp && s.countdownTicks <= 0) {
                s.tracker.getBotStats().recordDamageDealt(s.lastPlayerEffectiveHp - curPlayerEffHp);
            }
            s.lastPlayerEffectiveHp = curPlayerEffHp;

            // Track damage dealt to bots across the entire tick (catches player attacks & crystal/anchor blasts)
            for (ModBotAgent agent : s.botAgents) {
                ServerPlayer b = agent.getBot();
                float curBotEffHp = ((LivingEntity) b).getHealth() + ((LivingEntity) b).getAbsorptionAmount();
                Float prevBotEffHp = s.lastBotEffectiveHp.get(agent);
                if (prevBotEffHp != null && curBotEffHp < prevBotEffHp && s.countdownTicks <= 0) {
                    s.tracker.getPlayerStats().recordDamageDealt(prevBotEffHp - curBotEffHp);
                }
                s.lastBotEffectiveHp.put(agent, curBotEffHp);
            }

            s.ticks++;

            // Pre-start countdown (5s = 100 ticks for FIGHT, 3s = 60 ticks for DRILL/FFA — 1:1 with Paper!)
            if (s.countdownTicks > 0) {
                s.countdownTicks--;
                if (s.countdownTicks > 0 && s.countdownTicks % 20 == 0) {
                    int secLeft = s.countdownTicks / 20;
                    float pitch = (secLeft == 1) ? 1.35f : 1.0f;
                    playModSound(s.player, "block.note_block.pling", 1.0f, pitch);
                    if (s.mode == ActiveModSession.Mode.FIGHT) {
                        int bc = s.settings.getBotCount();
                        String sub = bc > 1 ? ("§71v" + bc + " Multi-Bot Fight starting soon...") : "§7Fight starting soon...";
                        sendTitle(s.player, "§e" + secLeft, sub, 2, 14, 4);
                    } else if (s.mode == ActiveModSession.Mode.FFA) {
                        sendTitle(s.player, "§e§l" + secLeft, "§7FFA Sandbox starting in §b" + secLeft + "s§7...", 2, 14, 4);
                    } else {
                        sendTitle(s.player, "§b§l" + secLeft, "§fDrill: " + s.drillType.getTitle(), 2, 14, 4);
                    }
                } else if (s.countdownTicks == 0) {
                    s.tracker.startActiveTimer();
                    if (s.mode == ActiveModSession.Mode.FIGHT) {
                        playModSound(s.player, "entity.ender_dragon.growl", 0.7f, 1.2f);
                        int bc = s.settings.getBotCount();
                        String sub = bc > 1 ? ("§6Defeat all " + bc + " " + s.profile.getTier().getDisplayName() + " bots!") : "§7Defeat the bot!";
                        sendTitle(s.player, "§a§lFIGHT!", sub, 2, 20, 6);
                        sendMsg(s.player, Component.literal("§a§lFIGHT STARTED! §7Defeat the bot!"));
                        if (s.profile != null && isRefillAllowedForTier(s.profile.getTier())) {
                            s.lowItemMonitor.captureBaseline(countModPlayerConsumables(s.player), s.settings.isInfiniteTotems());
                            try {
                                MutableComponent tip = Component.literal("§7Tip: Use ")
                                        .append(buildClickableBadge("§b§l[⚡ /refill]", "/refill", "§bRefill your kit, totems & health"))
                                        .append(Component.literal(" §7anytime during this " + s.profile.getTier().getDisplayName() + " fight!"));
                                sendMsg(s.player, tip);
                            } catch (Throwable ignored) {}
                        }
                    } else if (s.mode == ActiveModSession.Mode.FFA) {
                        playModSound(s.player, "entity.ender_dragon.growl", 0.65f, 1.25f);
                        s.lowItemMonitor.captureBaseline(countModPlayerConsumables(s.player), s.settings.isInfiniteTotems());
                        sendTitle(s.player, "§a§lFFA ACTIVE!", "§7Free-For-All & Kit Sandbox Live", 2, 18, 6);
                        sendMsg(s.player, Component.literal("§a§lFFA STARTED! §7Practice freely with your custom kit (no bot). All blocks reset on exit!"));
                        sendFfaActionPrompt(s.player);
                    } else {
                        playModSound(s.player, "entity.player.levelup", 0.85f, 1.2f);
                        sendTitle(s.player, "§b§lDRILL START!", "", 2, 16, 4);
                        if (s.drillType == DrillType.TOTEM_SWAP) {
                            sendMsg(s.player, Component.literal("§eTotem Swap Trainer: Swap a new totem to your offhand as fast as possible when it pops!"));
                        } else if (s.drillType == DrillType.DOUBLE_HAND) {
                            sendMsg(s.player, Component.literal("§6§lDouble-Hand Survival: §7Every few seconds a rapid §cDouble-Blast §7will strike!"));
                            sendMsg(s.player, Component.literal("§eHold a Totem in your §fMain Hand §e+ §fOffhand §e(or instant-swap in §f5 ticks§e) to survive both hits!"));
                        }
                    }
                }
                for (ModBotAgent agent : s.botAgents) {
                    agent.getBot().doTick();
                    if (s.countdownTicks % 20 == 0) broadcastModEquipment(agent.getBot());
                }
                continue;
            }

            if (s.ticks % 40 == 0) {
                clearNearbyHostileMobs(s.level, s.startPos);
            }

            // FFA Mode HUD & low-item /refill reminder (1:1 with FfaSession.java)
            if (s.mode == ActiveModSession.Mode.FFA) {
                if (s.ticks % 4 == 0) {
                    CombatStats ps = s.tracker.getPlayerStats();
                    sendActionBar(s.player, String.format(
                            "§a§lFFA Sandbox §8| §eTotems: §6%d §8| §dCrystals: §f%d §8| §6Anchors: §f%d §8| §b/refill §8| §7/cpvp leave",
                            countBotTotems(s.player), ps.getCrystalsBroken(), ps.getAnchorsDetonated()
                    ));
                }
                if (s.ticks % LowItemMonitor.CHECK_INTERVAL_TICKS == 0) {
                    if (!s.lowItemMonitor.hasTrackedItems()) {
                        s.lowItemMonitor.captureBaseline(countModPlayerConsumables(s.player), s.settings.isInfiniteTotems());
                    } else if (s.lowItemMonitor.checkAndShouldRemind(s.ticks, countModPlayerConsumables(s.player))) {
                        sendLowItemRefillReminder(s.player);
                    }
                }
                continue;
            }

            // Remove dead or eliminated bots in FIGHT mode
            s.botAgents.removeIf(agent -> {
                ServerPlayer b = agent.getBot();
                if (agent.isEliminated() || !((Entity) b).isAlive() || ((LivingEntity) b).getHealth() <= 0.0f) {
                    s.lastBotEffectiveHp.remove(agent);
                    despawnModFakePlayer(b);
                    return true;
                }
                return false;
            });

            if (s.mode == ActiveModSession.Mode.FIGHT && s.botAgents.isEmpty()) {
                it.remove();
                finishFight(s, FightTracker.Result.PLAYER_WON);
                continue;
            }

            // DRILL Mode execution (all 7 drills)
            if (s.mode == ActiveModSession.Mode.DRILL) {
                if (tickDrillSession(s)) {
                    it.remove();
                    continue;
                }
            }

            // Tick all active bots
            for (ModBotAgent agent : s.botAgents) {
                agent.tick();
                ServerPlayer b = agent.getBot();
                float postTickEffHp = ((LivingEntity) b).getHealth() + ((LivingEntity) b).getAbsorptionAmount();
                Float preTickEffHp = s.lastBotEffectiveHp.get(agent);
                if (preTickEffHp != null && postTickEffHp < preTickEffHp) {
                    s.tracker.getPlayerStats().recordDamageDealt(preTickEffHp - postTickEffHp);
                }
                s.lastBotEffectiveHp.put(agent, postTickEffHp);
            }

            // Low-item /refill reminder every 10 ticks during Dummy & Custom fights only
            if (s.mode == ActiveModSession.Mode.FIGHT
                    && s.profile != null && isRefillAllowedForTier(s.profile.getTier())
                    && s.ticks % LowItemMonitor.CHECK_INTERVAL_TICKS == 0) {
                if (!s.lowItemMonitor.hasTrackedItems()) {
                    s.lowItemMonitor.captureBaseline(countModPlayerConsumables(s.player), s.settings.isInfiniteTotems());
                } else if (s.lowItemMonitor.checkAndShouldRemind(s.ticks, countModPlayerConsumables(s.player))) {
                    sendLowItemRefillReminder(s.player);
                }
            }

            // Live Combat HUD ActionBar for FIGHT mode every 4 ticks showing closest alive bot (1:1 with Fight.java)
            if (s.mode == ActiveModSession.Mode.FIGHT && s.settings.isEnableCombatHud() && s.ticks % 4 == 0 && !s.botAgents.isEmpty()) {
                ServerPlayer primaryBot = findClosestAliveBot(s);
                if (primaryBot != null) {
                    float botHp = ((LivingEntity) primaryBot).getHealth() + ((LivingEntity) primaryBot).getAbsorptionAmount();
                    ModBotAgent primaryAgent = s.botAgents.get(0);
                    for (ModBotAgent ag : s.botAgents) {
                        if (ag.getBot() == primaryBot) {
                            primaryAgent = ag;
                            break;
                        }
                    }
                    if (primaryAgent.isDummyMode()) {
                        String totemStr;
                        if (!primaryAgent.canBotUseTotems()) {
                            totemStr = "§cOFF";
                        } else if (primaryAgent.hasDummyInfiniteTotems()) {
                            totemStr = "§d∞ §8(" + s.settings.getDummyRetotemTicks() + "t)";
                        } else {
                            totemStr = "§6" + countBotTotems(primaryBot) + " §8(" + s.settings.getDummyRetotemTicks() + "t)";
                        }
                        int pops = s.tracker.getBotStats().getTotemsPopped();
                        String prefix = s.botAgents.size() > 1 ? ("§f§l🎯 " + s.botAgents.size() + " Dummies") : "§f§l🎯 DummyBot";
                        sendActionBar(s.player, String.format(
                                "%s §8| §c❤ %.1f §8| §7Pops: §e%d §8| §7Totems: %s §8| §b%s",
                                prefix, botHp, pops, totemStr, s.settings.getDummyMovement().getLabel()
                        ));
                    } else {
                        String totemStr = s.settings.isInfiniteTotems() ? "∞" : String.valueOf(countBotTotems(primaryBot));
                        int elapsed = s.tracker.getDurationSeconds();
                        String hud = String.format("§c❤ %.1f HP §8| §e🛡 %s Totems §8| §b⏱ %ds",
                                botHp, totemStr, elapsed);
                        if (s.botAgents.size() > 1) {
                            hud = "§6⚔ " + s.botAgents.size() + " Bots Left §8| " + hud;
                        }
                        sendActionBar(s.player, hud);
                    }
                }
            }
            } catch (Throwable t) {
                System.err.println("[SuperCPVP] Error ticking session: " + t.getMessage());
                t.printStackTrace();
            }
        }
    }

    private static ServerPlayer findClosestAliveBot(ActiveModSession s) {
        ServerPlayer closest = null;
        double bestDistSq = Double.MAX_VALUE;
        Vec3 pPos = ModVersionCompat.getPosition(s.player);
        for (ModBotAgent agent : s.botAgents) {
            ServerPlayer b = agent.getBot();
            if (b == null || !((Entity) b).isAlive()) continue;
            double dSq = ModVersionCompat.getPosition(b).distanceToSqr(pPos);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                closest = b;
            }
        }
        return closest;
    }

    private static void sendFfaActionPrompt(ServerPlayer player) {
        try {
            MutableComponent line = Component.literal("")
                    .append(buildClickableBadge("§b§l[⚡ Refill Kit]", "/refill", "§bRefill your kit and health (/refill)"))
                    .append(Component.literal("  "))
                    .append(buildClickableBadge("§e§l[« Leave FFA]", "/cpvp leave", "§eExit FFA and restore arena & inventory"));
            sendMsg(player, line);
        } catch (Throwable ignored) {}
    }

    /**
     * Ticks drill-specific mechanics for all 7 practice drills.
     * Returns {@code true} when the drill has finished or failed and should be removed from {@code activeSessions}.
     */
    private boolean tickDrillSession(ActiveModSession s) {
        int activeTicks = s.ticks - s.initialCountdownTicks;
        double intensityMult = s.settings.getDrillIntensity().getMultiplier();
        UUID uuid = getUuid(s.player);

        // 1. Totem Swap Reaction Drill (1:1 with TotemSwapDrill.java)
        if (s.drillType == DrillType.TOTEM_SWAP) {
            if (s.totemSwapWaitingForPlayer) {
                ItemStack off = ((LivingEntity) s.player).getOffhandItem();
                if (off != null && !off.isEmpty() && off.getItem() == Items.TOTEM_OF_UNDYING) {
                    long elapsedMs = Math.max(25L, System.currentTimeMillis() - s.totemSwapPopTimeMs);
                    s.totemSwapTotalReactionMs += elapsedMs;
                    if (elapsedMs < s.totemSwapFastestMs) s.totemSwapFastestMs = elapsedMs;
                    s.totemSwapRound++;
                    s.totemSwapWaitingForPlayer = false;
                    ((LivingEntity) s.player).setHealth(((LivingEntity) s.player).getMaxHealth());
                    playModSound(s.player, "entity.experience_orb.pickup", 1.0f, 1.5f);
                    sendMsg(s.player, Component.literal(String.format(
                            "§aRound %d/%d: §6%d ms",
                            s.totemSwapRound, s.totemSwapTotalRounds, elapsedMs
                    )));
                    if (s.totemSwapRound >= s.totemSwapTotalRounds) {
                        s.drillScore = (double) s.totemSwapTotalReactionMs / s.totemSwapTotalRounds;
                        completeDrill(s);
                        return true;
                    }
                    if (countBotTotems(s.player) < 4) {
                        HolderGetter<Enchantment> lookup = ModVersionCompat.getEnchantmentLookup(s.player);
                        populateTotemSwapInventory(s.player, s.settings, lookup);
                    }
                    int rawDelay = 40 + new Random().nextInt(80);
                    s.totemSwapNextPopTick = activeTicks + Math.max(12, (int) Math.round(rawDelay / intensityMult));
                } else if (System.currentTimeMillis() - s.totemSwapPopTimeMs > 8000L) {
                    failDrill(s, "§c§l✖ TOTEM SWAP TIMEOUT! §7You took longer than 8 seconds to equip a totem into your offhand.");
                    return true;
                }
            } else if (activeTicks >= s.totemSwapNextPopTick) {
                s.player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
                ((LivingEntity) s.player).setHealth(3.0f);
                syncPlayerInventory(s.player);
                try {
                    s.player.connection.send(new ClientboundEntityEventPacket(s.player, (byte) 35));
                } catch (Throwable ignored) {}
                playModSound(s.player, "item.totem.use", 1.0f, 1.0f);
                sendMsg(s.player, Component.literal("§c§lPOP! SWAP NOW!"));
                s.totemSwapPopTimeMs = System.currentTimeMillis();
                s.totemSwapWaitingForPlayer = true;
            }
            if (activeTicks % 4 == 0) {
                String prompt = s.totemSwapWaitingForPlayer ? "§c§lSWAP TO OFFHAND!" : "§7Watch your offhand...";
                sendActionBar(s.player, String.format("§6Totem Swap §8| §eRound: §f%d/%d §8| %s",
                        Math.min(s.totemSwapTotalRounds, s.totemSwapRound + 1), s.totemSwapTotalRounds, prompt));
            }
            return false;
        }

        // 2. Double-Hand Survival Drill (1:1 with DoubleHandDrill.java)
        if (s.drillType == DrillType.DOUBLE_HAND) {
            if (activeTicks % 20 == 0) {
                for (int i = 9; i < 36; i++) {
                    if (s.player.getInventory().getItem(i).isEmpty()) {
                        s.player.getInventory().setItem(i, new ItemStack(Items.TOTEM_OF_UNDYING));
                    }
                }
            }
            if (activeTicks >= s.doubleHandNextEventTick) {
                if (s.doubleHandPhase == 0) {
                    playModSound(s.player, "block.respawn_anchor.charge", 0.9f, 1.4f);
                    sendMsg(s.player, Component.literal("§c§l⚠ INCOMING DOUBLE-BLAST! §eDouble-hand your totems now!"));
                    s.doubleHandPhase = 1;
                    s.doubleHandNextEventTick = activeTicks + 15;
                } else if (s.doubleHandPhase == 1) {
                    boolean hasOff = !((LivingEntity) s.player).getOffhandItem().isEmpty()
                            && ((LivingEntity) s.player).getOffhandItem().getItem() == Items.TOTEM_OF_UNDYING;
                    boolean hasMain = !((LivingEntity) s.player).getMainHandItem().isEmpty()
                            && ((LivingEntity) s.player).getMainHandItem().getItem() == Items.TOTEM_OF_UNDYING;
                    if (!hasOff && !hasMain) {
                        failDrill(s, "§c§lELIMINATED! §7You had no totem equipped when the first blast hit!");
                        return true;
                    }
                    if (hasOff) s.player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
                    else ((LivingEntity) s.player).getMainHandItem().shrink(1);
                    syncPlayerInventory(s.player);
                    try {
                        s.player.connection.send(new ClientboundEntityEventPacket(s.player, (byte) 35));
                    } catch (Throwable ignored) {}
                    playModSound(s.player, "entity.generic.explode", 0.8f, 1.1f);
                    playModSound(s.player, "item.totem.use", 0.9f, 1.05f);
                    s.doubleHandPhase = 2;
                    s.doubleHandNextEventTick = activeTicks + Math.max(3, (int) Math.round(5.0 / intensityMult));
                } else {
                    boolean hasOff = !((LivingEntity) s.player).getOffhandItem().isEmpty()
                            && ((LivingEntity) s.player).getOffhandItem().getItem() == Items.TOTEM_OF_UNDYING;
                    boolean hasMain = !((LivingEntity) s.player).getMainHandItem().isEmpty()
                            && ((LivingEntity) s.player).getMainHandItem().getItem() == Items.TOTEM_OF_UNDYING;
                    if (!hasOff && !hasMain) {
                        failDrill(s, "§c§lDOUBLE-POPPED! §7You didn't have a second totem ready in your mainhand or offhand for the follow-up blast!");
                        return true;
                    }
                    if (hasOff) s.player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
                    else ((LivingEntity) s.player).getMainHandItem().shrink(1);
                    ((LivingEntity) s.player).setHealth(((LivingEntity) s.player).getMaxHealth());
                    try {
                        s.player.connection.send(new ClientboundEntityEventPacket(s.player, (byte) 35));
                    } catch (Throwable ignored) {}
                    playModSound(s.player, "entity.generic.explode", 0.8f, 1.1f);
                    playModSound(s.player, "item.totem.use", 0.9f, 1.05f);
                    playModSound(s.player, "entity.experience_orb.pickup", 0.8f, 1.4f);
                    s.drillScore += 1.0;
                    sendMsg(s.player, Component.literal("§a§l✔ Wave #" + (int) s.drillScore + " Survived! §7Re-equip your offhand & mainhand totems!"));
                    syncPlayerInventory(s.player);
                    s.doubleHandPhase = 0;
                    int baseWait = Math.max(28, 65 - ((int) s.drillScore * 4));
                    s.doubleHandNextEventTick = activeTicks + Math.max(18, (int) Math.round(baseWait / intensityMult));
                }
            }
        }

        // 3. Keep Pearl & Dodge bot healthy & compute exact Paper survival score
        if (s.drillType == DrillType.PEARL_DODGE) {
            if (!s.botAgents.isEmpty()) {
                ((LivingEntity) s.botAgents.get(0).getBot()).setHealth(((LivingEntity) s.botAgents.get(0).getBot()).getMaxHealth());
            }
            int survivedSecs = Math.max(0, activeTicks / 20);
            s.drillScore = Math.max(0.0, survivedSecs * 10.0 - (s.drillPlayerPops * 25.0));
        }

        // 3b. Hole Fight exact Paper score formula: max(0, botPops * 15 - playerPops * 5 + 10)
        if (s.drillType == DrillType.HOLE_FIGHT) {
            s.drillScore = Math.max(0.0, (s.drillBotPops * 15.0) - (s.drillPlayerPops * 5.0) + 10.0);
        }

        // 4. Keep Anchor Trainer 1x1 hole walls intact if blown up
        if (s.drillType == DrillType.ANCHOR_TRAINER && !s.botAgents.isEmpty() && activeTicks % 10 == 0) {
            BlockPos dummyFeet = ((Entity) s.botAgents.get(0).getBot()).blockPosition();
            for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                BlockPos wall = dummyFeet.relative(d);
                if (s.level.getBlockState(wall).getBlock() != Blocks.OBSIDIAN) {
                    s.setArenaBlock(wall, Blocks.OBSIDIAN.defaultBlockState());
                }
            }
        }

        // 5. Timed drill completion check
        if (activeTicks >= s.maxDurationTicks) {
            completeDrill(s);
            return true;
        }

        // 6. Live Drill ActionBar HUD every 4 ticks
        if (activeTicks % 4 == 0) {
            int remSecs = Math.max(0, (s.maxDurationTicks - activeTicks + 19) / 20);
            double pb = engine.getDrillHighScore(uuid, s.drillType);
            sendActionBar(s.player, String.format(
                    "§b§l%s §8| §eScore: §6%s §8| §7PB: §f%s §8| §b⏱ %ds",
                    s.drillType.getTitle(),
                    formatDrillScore(s.drillType, s.drillScore),
                    formatDrillScore(s.drillType, pb),
                    remSecs
            ));
        }
        return false;
    }

    private void completeDrill(ActiveModSession s) {
        UUID uuid = getUuid(s.player);
        boolean isNewBest = engine.recordDrillScore(uuid, s.drillType, s.drillScore);
        String scoreText = formatDrillScore(s.drillType, s.drillScore);

        cleanupSession(s, null);
        if (isNewBest) {
            playModSound(s.player, "ui.toast.challenge_complete", 0.9f, 1.15f);
            sendMsg(s.player, Component.literal("§6§l★ NEW PERSONAL BEST!"));
        } else {
            playModSound(s.player, "entity.player.levelup", 0.8f, 1.2f);
        }
        sendMsg(s.player, Component.literal("§b§l✔ DRILL COMPLETE! §eYour Score: §6" + scoreText));
        sendDrillReplayPrompt(s.player, s.drillType);
    }

    private void failDrill(ActiveModSession s, String reason) {
        cleanupSession(s, reason);
        playModSound(s.player, "entity.villager.no", 0.9f, 0.9f);
        sendTitle(s.player, "§c§lDRILL ENDED", "§7Better luck next attempt!", 2, 24, 6);
        sendDrillReplayPrompt(s.player, s.drillType);
    }

    private void finishFight(ActiveModSession s, FightTracker.Result result) {
        s.tracker.finish(result);
        UUID uuid = getUuid(s.player);
        PlayerProfile prof = engine.getProfile(uuid, s.player.getScoreboardName());
        Tier tier = s.profile.getTier();
        boolean ranked = (s.settings.getBotCount() == 1 && tier.isRanked()
                && (result == FightTracker.Result.PLAYER_WON || result == FightTracker.Result.BOT_WON));
        int eloChange = 0;

        if (ranked) {
            int oldElo = prof.getElo(tier);
            boolean won = (result == FightTracker.Result.PLAYER_WON);
            double expected = 1.0 / (1.0 + Math.pow(10.0, (s.profile.getBotRating() - oldElo) / 400.0));
            double actual = won ? 1.0 : 0.0;
            int newElo = Math.max(100, (int) Math.round(oldElo + 32.0 * (actual - expected)));
            eloChange = newElo - oldElo;
            prof.setElo(tier, newElo);
            if (won) prof.addWin(tier);
            else prof.addLoss(tier);
            prof.recordStreakOutcome(won);
            engine.saveProfile(uuid);
        }

        String cleanName = ModText.toLegacy(s.profile.getName());
        String banner = (result == FightTracker.Result.PLAYER_WON)
                ? "§a§l✔ VICTORY! §7You defeated " + cleanName + "§7!"
                : "§c§l✖ DEFEAT! §7" + cleanName + " §7won the duel.";
        cleanupSession(s, banner);

        if (result == FightTracker.Result.PLAYER_WON) {
            playModSound(s.player, "ui.toast.challenge_complete", 0.85f, 1.15f);
        } else {
            playModSound(s.player, "entity.villager.no", 0.85f, 0.9f);
        }
        sendFightReplayPrompt(s.player, tier);

        final int finalEloChange = eloChange;
        MinecraftServer server = s.level.getServer();
        if (server != null) {
            CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS)
                    .execute(() -> {
                        if (!server.isRunning()) return;
                        server.execute(() -> {
                            try {
                                if (s.player != null && s.player.connection != null
                                        && ((Entity) s.player).isAlive() && !s.player.hasDisconnected()) {
                                    openPostFightStatsScreen(s.player, s.tracker, s.profile, finalEloChange, ranked);
                                }
                            } catch (Throwable t) {
                                System.err.println("[SuperCPVP] Error opening post-fight stats screen: " + t.getMessage());
                            }
                        });
                    });
        }
    }

    private static void sendFightReplayPrompt(ServerPlayer player, Tier tier) {
        try {
            MutableComponent line = Component.literal("")
                    .append(buildClickableBadge("§a§l[↻ Rematch]", "/cpvp fight " + tier.name().toLowerCase(), "§aClick to rematch " + formatTierLegacy(tier)))
                    .append(Component.literal("  "))
                    .append(buildClickableBadge("§e§l[★ Tier Menu]", "/cpvp", "§eClick to open Super CPVP Practice menu"));
            sendMsg(player, line);
        } catch (Throwable ignored) {}
    }

    private static void sendDrillReplayPrompt(ServerPlayer player, DrillType type) {
        String cmdKey = switch (type) {
            case CRYSTAL_SPEED -> "crystal";
            case ANCHOR_TRAINER -> "anchor";
            case PEARL_DODGE -> "pearl";
            case TOTEM_SWAP -> "totem";
            case HIT_CRYSTAL -> "hitcrystal";
            case HOLE_FIGHT -> "hole";
            case DOUBLE_HAND -> "doublehand";
        };
        try {
            MutableComponent line = Component.literal("")
                    .append(buildClickableBadge("§a§l[↻ Retry Drill]", "/cpvp drill " + cmdKey, "§aClick to retry " + type.getTitle()))
                    .append(Component.literal("  "))
                    .append(buildClickableBadge("§e§l[★ All Drills]", "/cpvp drill", "§eOpen Practice Drills menu"))
                    .append(Component.literal("  "))
                    .append(buildClickableBadge("§b§l[☰ Main Menu]", "/cpvp", "§bOpen Main Menu"));
            sendMsg(player, line);
        } catch (Throwable ignored) {}
    }

    private static MutableComponent buildClickableBadge(String text, String command, String hoverText) {
        MutableComponent comp = Component.literal(text);
        try {
            ClickEvent click = createRunCommandClickEvent(command);
            HoverEvent hover = createShowTextHoverEvent(Component.literal(hoverText));
            comp.withStyle(style -> {
                var st = style;
                if (click != null) st = st.withClickEvent(click);
                if (hover != null) st = st.withHoverEvent(hover);
                return st;
            });
        } catch (Throwable ignored) {}
        return comp;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ClickEvent createRunCommandClickEvent(String command) {
        try {
            // 1.21.5..26.3: ClickEvent.RunCommand record (remapped via ClickEvent.class)
            for (Class<?> nested : ClickEvent.class.getDeclaredClasses()) {
                if (nested.isEnum()) continue;
                try {
                    Constructor<?> c = nested.getConstructor(String.class);
                    Object obj = c.newInstance(command);
                    if (obj instanceof ClickEvent ce) {
                        for (Method m : nested.getMethods()) {
                            if (m.getParameterCount() == 0 && m.getReturnType().isEnum()) {
                                Object act = m.invoke(obj);
                                if (act instanceof Enum<?> en && "RUN_COMMAND".equals(en.name())) {
                                    return ce;
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        try {
            // 1.21..1.21.4: new ClickEvent(ClickEvent.Action.RUN_COMMAND, command)
            for (Class<?> nested : ClickEvent.class.getDeclaredClasses()) {
                if (!nested.isEnum()) continue;
                Object runAction = null;
                for (Object constant : nested.getEnumConstants()) {
                    if (constant instanceof Enum<?> en && "RUN_COMMAND".equals(en.name())) {
                        runAction = constant;
                        break;
                    }
                }
                if (runAction != null) {
                    Constructor<ClickEvent> c = ClickEvent.class.getConstructor(nested, String.class);
                    return c.newInstance(runAction, command);
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static HoverEvent createShowTextHoverEvent(Component text) {
        try {
            // 1.21.5..26.3: HoverEvent.ShowText record (takes Component)
            for (Class<?> nested : HoverEvent.class.getDeclaredClasses()) {
                if (nested.isEnum()) continue;
                try {
                    Constructor<?> c = nested.getConstructor(Component.class);
                    Object obj = c.newInstance(text);
                    if (obj instanceof HoverEvent he) return he;
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        try {
            // 1.21..1.21.4: new HoverEvent(HoverEvent.Action.SHOW_TEXT, text)
            for (Class<?> nested : HoverEvent.class.getDeclaredClasses()) {
                for (Field f : nested.getFields()) {
                    Object val = f.get(null);
                    if (val != null && val.toString().toLowerCase().contains("show_text")) {
                        for (Constructor<?> c : HoverEvent.class.getConstructors()) {
                            if (c.getParameterCount() == 2) {
                                try {
                                    return (HoverEvent) c.newInstance(val, text);
                                } catch (Throwable ignored) {}
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static int countBotTotems(ServerPlayer bot) {
        int c = 0;
        if (!((LivingEntity) bot).getOffhandItem().isEmpty()
                && ((LivingEntity) bot).getOffhandItem().getItem() == Items.TOTEM_OF_UNDYING) {
            c++;
        }
        for (int i = 0; i < 36; i++) {
            ItemStack st = bot.getInventory().getItem(i);
            if (st != null && !st.isEmpty() && st.getItem() == Items.TOTEM_OF_UNDYING) {
                c += st.getCount();
            }
        }
        return c;
    }

    // ==================== 11. PURE MOJANG BOT PACKET & KIT HELPERS ====================

    public static ServerPlayer createModFakePlayer(ServerLevel level, String rawName,
                                                   double x, double y, double z, float yaw, float pitch) {
        MinecraftServer server = level.getServer();
        String safeName = rawName.replaceAll("[^A-Za-z0-9_]", "");
        if (safeName.isEmpty()) safeName = "PracticeBot";
        if (safeName.length() > 16) safeName = safeName.substring(0, 16);

        UUID uuid = UUID.randomUUID();
        GameProfile gameProfile = new GameProfile(uuid, safeName);
        ClientInformation clientInformation = ClientInformation.createDefault();

        ServerPlayer fakePlayer = new ServerPlayer(server, level, gameProfile, clientInformation);

        FakeConnection connection = new FakeConnection();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(gameProfile, false);
        FakePacketListener packetListener = new FakePacketListener(server, connection, fakePlayer, cookie);
        fakePlayer.connection = packetListener;

        ((Entity) fakePlayer).setPos(x, y, z);
        setModLook(fakePlayer, yaw, pitch);

        ClientboundPlayerInfoUpdatePacket infoPacket = new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(
                        ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_GAME_MODE,
                        ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED
                ),
                List.of(fakePlayer)
        );

        for (ServerPlayer viewer : level.players()) {
            if (viewer != fakePlayer && viewer.connection != null) {
                viewer.connection.send(infoPacket);
            }
        }

        level.addNewPlayer(fakePlayer);
        fakePlayer.setGameMode(GameType.SURVIVAL);
        packetListener.markFakeClientLoaded();
        FakePacketListener.clearSpawnInvulnerability(fakePlayer);
        return fakePlayer;
    }

    public static void assignModBotTierColor(ServerPlayer bot, Tier tier) {
        if (bot == null || tier == null) return;
        String colorName = switch (tier) {
            case BEGINNER -> "GREEN";
            case NOVICE -> "YELLOW";
            case INTERMEDIATE -> "GOLD";
            case ADVANCED -> "AQUA";
            case EXPERT -> "DARK_PURPLE";
            case COMPETITIVE -> "RED";
            case HACKER -> "DARK_RED";
            case CUSTOM -> "LIGHT_PURPLE";
            case DUMMY -> "WHITE";
        };
        ModVersionCompat.assignBotTeamColor(bot, "scp_" + tier.name().toLowerCase(), colorName);
    }

    public static void despawnModFakePlayer(ServerPlayer fakePlayer) {
        if (fakePlayer == null) return;
        try {
            if (((Entity) fakePlayer).isRemoved()) return;
        } catch (Throwable ignored) {}

        UUID botUuid = getUuid(fakePlayer);
        ServerLevel level = null;
        try {
            level = getServerLevel(fakePlayer);
        } catch (Throwable ignored) {}

        // 1. Dismount and discard any in-flight ender pearls owned by the fake bot (matches Vanilla PlayerList.remove)
        try {
            ((Entity) fakePlayer).unRide();
        } catch (Throwable ignored) {}
        ModVersionCompat.clearBotEnderPearls(fakePlayer);

        // 2. Remove entity & tracked waypoint FIRST so ClientboundRemoveEntitiesPacket and
        //    ClientboundTrackedWaypointPacket(UNTRACK) arrive BEFORE ClientboundPlayerInfoRemovePacket!
        if (level != null) {
            try {
                level.removePlayerImmediately(fakePlayer, Entity.RemovalReason.DISCARDED);
            } catch (Throwable t) {
                System.err.println("[SuperCPVP] Error removing fake bot entity: " + t.getMessage());
            }
        }

        // 3. Remove bot from scoreboard team cleanly
        try {
            ModVersionCompat.clearBotTeam(fakePlayer);
        } catch (Throwable ignored) {}

        // 4. Defer ClientboundPlayerInfoRemovePacket by 1 server tick so the client never renders
        //    a RemotePlayer or Locator Bar waypoint whose PlayerInfo entry was already deleted
        if (level != null) {
            MinecraftServer srv = level.getServer();
            if (srv != null && srv.isRunning()) {
                PENDING_INFO_REMOVALS.add(new PendingInfoRemoval(level, botUuid, 1));
            } else {
                sendPlayerInfoRemoveNow(level, botUuid);
            }
        }
    }

    private static void sendPlayerInfoRemoveNow(ServerLevel level, UUID botUuid) {
        if (level == null || botUuid == null) return;
        try {
            ClientboundPlayerInfoRemovePacket removePacket = new ClientboundPlayerInfoRemovePacket(List.of(botUuid));
            for (ServerPlayer viewer : new ArrayList<>(level.players())) {
                if (viewer != null && !botUuid.equals(getUuid(viewer))
                        && viewer.connection != null && !viewer.hasDisconnected()) {
                    viewer.connection.send(removePacket);
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void broadcastModEquipment(ServerPlayer bot) {
        if (bot == null) return;
        ServerLevel level = getServerLevel(bot);
        if (level == null) return;
        try {
            List<Pair<EquipmentSlot, ItemStack>> slots = new ArrayList<>();
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                slots.add(Pair.of(slot, ((LivingEntity) bot).getItemBySlot(slot)));
            }
            ClientboundSetEquipmentPacket packet = new ClientboundSetEquipmentPacket(((Entity) bot).getId(), slots);
            for (ServerPlayer viewer : level.players()) {
                if (viewer != bot && viewer.connection != null) {
                    viewer.connection.send(packet);
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void broadcastModMotion(ServerPlayer bot) {
        if (bot == null) return;
        ServerLevel level = getServerLevel(bot);
        if (level == null) return;
        try {
            ClientboundSetEntityMotionPacket packet = new ClientboundSetEntityMotionPacket(bot);
            for (ServerPlayer viewer : level.players()) {
                if (viewer != bot && viewer.connection != null) {
                    viewer.connection.send(packet);
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void swingModHand(ServerPlayer bot, InteractionHand hand) {
        if (bot == null) return;
        ServerLevel level = getServerLevel(bot);
        if (level == null) return;
        try {
            ClientboundAnimatePacket packet = new ClientboundAnimatePacket(bot, hand == InteractionHand.MAIN_HAND ? 0 : 3);
            for (ServerPlayer viewer : level.players()) {
                if (viewer != bot && viewer.connection != null) {
                    viewer.connection.send(packet);
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void attackModTarget(ServerPlayer bot, Entity target) {
        if (bot == null || target == null || !target.isAlive()) return;
        bot.attack(target);
        swingModHand(bot, InteractionHand.MAIN_HAND);
    }

    public static void setModLook(ServerPlayer bot, float yaw, float pitch) {
        if (bot == null) return;
        ((Entity) bot).setYRot(yaw);
        ((Entity) bot).setXRot(pitch);
        ((LivingEntity) bot).setYHeadRot(yaw);
        ((LivingEntity) bot).yBodyRot = yaw;
    }

    public static void setModMovement(ServerPlayer bot, float strafe, float forward, boolean jump, boolean sprint) {
        if (bot == null) return;
        ((LivingEntity) bot).xxa = strafe;
        ((LivingEntity) bot).zza = forward;
        ((LivingEntity) bot).setJumping(jump);
        ((Entity) bot).setSprinting(sprint);
    }

    public static void equipKitOnNmsPlayer(ServerPlayer p, BotSettings s) {
        equipKitOnNmsPlayer(p, s, null, false, true);
    }

    public static void equipKitOnNmsPlayer(ServerPlayer p, BotSettings s, Map<Integer, ModKitSlot> customLayout,
                                           boolean isPlayer, boolean forceMirror) {
        HolderGetter<Enchantment> enchLookup = ModVersionCompat.getEnchantmentLookup(p);

        BotSettings.ArmorTier aTier = (s.getArmorTier() != null && s.getArmorTier() != BotSettings.ArmorTier.NONE)
                ? s.getArmorTier() : BotSettings.ArmorTier.NETHERITE;

        // 1:1 with KitService.giveKit: when Mirror Player Kit is OFF, keep player's survival inventory and only fill missing armor!
        if (isPlayer && !forceMirror && !s.isMirrorKitToPlayer()) {
            if (((LivingEntity) p).getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                    || ((LivingEntity) p).getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                    || ((LivingEntity) p).getItemBySlot(EquipmentSlot.LEGS).isEmpty()
                    || ((LivingEntity) p).getItemBySlot(EquipmentSlot.FEET).isEmpty()) {
                p.setItemSlot(EquipmentSlot.HEAD, createArmorPiece(aTier, EquipmentSlot.HEAD, s.isBlastProtHelmet(), s, enchLookup));
                p.setItemSlot(EquipmentSlot.CHEST, createArmorPiece(aTier, EquipmentSlot.CHEST, s.isBlastProtChestplate(), s, enchLookup));
                p.setItemSlot(EquipmentSlot.LEGS, createArmorPiece(aTier, EquipmentSlot.LEGS, s.isBlastProtLeggings(), s, enchLookup));
                p.setItemSlot(EquipmentSlot.FEET, createArmorPiece(aTier, EquipmentSlot.FEET, s.isBlastProtBoots(), s, enchLookup));
            }
            ((LivingEntity) p).setHealth(((LivingEntity) p).getMaxHealth());
            ((Player) p).getFoodData().setFoodLevel(20);
            ((Player) p).getFoodData().setSaturation(20.0f);
            syncPlayerInventory(p);
            return;
        }

        p.getInventory().clearContent();

        // 1. Equip Armor with full 1:1 enchantments & unbreakable component
        if (s.getArmorTier() != BotSettings.ArmorTier.NONE) {
            p.setItemSlot(EquipmentSlot.HEAD, createArmorPiece(aTier, EquipmentSlot.HEAD, s.isBlastProtHelmet(), s, enchLookup));
            p.setItemSlot(EquipmentSlot.CHEST, createArmorPiece(aTier, EquipmentSlot.CHEST, s.isBlastProtChestplate(), s, enchLookup));
            p.setItemSlot(EquipmentSlot.LEGS, createArmorPiece(aTier, EquipmentSlot.LEGS, s.isBlastProtLeggings(), s, enchLookup));
            p.setItemSlot(EquipmentSlot.FEET, createArmorPiece(aTier, EquipmentSlot.FEET, s.isBlastProtBoots(), s, enchLookup));
        }

        // 2. Equip Custom Layout if saved, otherwise Standard Meta Layout (1:1 with Kit.java)
        if (customLayout != null && !customLayout.isEmpty()) {
            ModKitSlot offCat = customLayout.get(ModKitSlot.OFFHAND_SLOT);
            if (offCat != null && offCat != ModKitSlot.EMPTY && offCat != ModKitSlot.UNKNOWN) {
                p.setItemSlot(EquipmentSlot.OFFHAND, createStackForCategory(offCat, s, enchLookup));
            } else if (offCat == null) {
                p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            } else {
                p.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            }
            for (int i = 0; i < 36; i++) {
                ModKitSlot cat = customLayout.get(i);
                if (cat != null && cat != ModKitSlot.EMPTY && cat != ModKitSlot.UNKNOWN) {
                    p.getInventory().setItem(i, createStackForCategory(cat, s, enchLookup));
                }
            }
        } else {
            p.getInventory().setItem(0, buildConfiguredStack(getSwordIconItem(s.getSwordTier()), s, enchLookup));
            if (s.isEnableCrystals()) {
                p.getInventory().setItem(1, new ItemStack(Items.END_CRYSTAL, 64));
                p.getInventory().setItem(2, new ItemStack(Items.OBSIDIAN, 64));
            }
            if (s.isEnableGapples()) {
                p.getInventory().setItem(3, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 64));
            }
            if (s.isEnablePearls()) {
                p.getInventory().setItem(4, new ItemStack(Items.ENDER_PEARL, 16));
            }
            if (s.isEnableAnchors()) {
                p.getInventory().setItem(5, new ItemStack(Items.RESPAWN_ANCHOR, 64));
                p.getInventory().setItem(6, new ItemStack(Items.GLOWSTONE, 64));
            }
            if (s.isEnableAxe()) {
                p.getInventory().setItem(7, buildConfiguredStack(Items.NETHERITE_AXE, s, enchLookup));
            }
            p.getInventory().setItem(8, new ItemStack(Items.EXPERIENCE_BOTTLE, 64));

            // Combat Splash Potions (Speed II & Strength II in slots 32..35, 1:1 with Kit.java)
            if (s.isEnablePotions()) {
                p.getInventory().setItem(32, createModSplashPotion(true));
                p.getInventory().setItem(33, createModSplashPotion(true));
                p.getInventory().setItem(34, createModSplashPotion(false));
                p.getInventory().setItem(35, createModSplashPotion(false));
            }

            int totemsLeft = s.isInfiniteTotems() ? 64 : s.getTotemsCount();
            if (totemsLeft > 0) {
                p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                totemsLeft--;
            } else {
                p.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            }

            for (int i = 9; i < 36 && totemsLeft > 0; i++) {
                if (p.getInventory().getItem(i).isEmpty()) {
                    p.getInventory().setItem(i, new ItemStack(Items.TOTEM_OF_UNDYING));
                    totemsLeft--;
                }
            }
            if (!s.isInfiniteTotems()) {
                for (int i = 35; i >= 9 && totemsLeft > 0; i--) {
                    if (p.getInventory().getItem(i).getItem() != Items.TOTEM_OF_UNDYING) {
                        p.getInventory().setItem(i, new ItemStack(Items.TOTEM_OF_UNDYING));
                        totemsLeft--;
                    }
                }
            }
        }

        ((LivingEntity) p).removeAllEffects();
        ((LivingEntity) p).setAbsorptionAmount(0.0f);
        ((LivingEntity) p).setHealth(((LivingEntity) p).getMaxHealth());
        ((Player) p).getFoodData().setFoodLevel(20);
        ((Player) p).getFoodData().setSaturation(20.0f);
        ((Entity) p).clearFire();
        ModVersionCompat.resetFallDistance((Entity) p);
        syncPlayerInventory(p);
    }

    private static ItemStack createStackForCategory(ModKitSlot category, BotSettings s, HolderGetter<Enchantment> lookup) {
        return switch (category) {
            case SWORD -> buildConfiguredStack(getSwordIconItem(s.getSwordTier()), s, lookup);
            case IRON_SWORD -> buildConfiguredStack(Items.IRON_SWORD, s, lookup);
            case DIAMOND_SWORD -> buildConfiguredStack(Items.DIAMOND_SWORD, s, lookup);
            case NETHERITE_SWORD -> buildConfiguredStack(Items.NETHERITE_SWORD, s, lookup);
            case AXE -> buildConfiguredStack(Items.NETHERITE_AXE, s, lookup);
            case CRYSTAL -> new ItemStack(Items.END_CRYSTAL, 64);
            case OBSIDIAN -> new ItemStack(Items.OBSIDIAN, 64);
            case GAPPLE -> new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 64);
            case GOLDEN_APPLE -> new ItemStack(Items.GOLDEN_APPLE, 64);
            case PEARL -> new ItemStack(Items.ENDER_PEARL, 16);
            case ANCHOR -> new ItemStack(Items.RESPAWN_ANCHOR, 64);
            case GLOWSTONE -> new ItemStack(Items.GLOWSTONE, 64);
            case XP_BOTTLE -> new ItemStack(Items.EXPERIENCE_BOTTLE, 64);
            case TOTEM -> new ItemStack(Items.TOTEM_OF_UNDYING, 1);
            case POTION, POTION_SPEED -> createModSplashPotion(true);
            case POTION_STRENGTH -> createModSplashPotion(false);
            default -> ItemStack.EMPTY;
        };
    }

    public static ItemStack createModSplashPotion(boolean speed) {
        try {
            Holder<net.minecraft.world.item.alchemy.Potion> pot = speed
                    ? ModVersionCompat.getStrongSwiftnessPotion()
                    : ModVersionCompat.getStrongStrengthPotion();
            if (pot != null) {
                return PotionContents.createItemStack(Items.SPLASH_POTION, pot);
            }
        } catch (Throwable ignored) {}
        return new ItemStack(Items.SPLASH_POTION, 1);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void applyUnbreakable(ItemStack stack) {
        try {
            Class<?> unitClass = Class.forName("net.minecraft.util.Unit");
            Object[] enumConstants = unitClass.getEnumConstants();
            if (enumConstants != null && enumConstants.length > 0) {
                ((ItemStack) stack).set((net.minecraft.core.component.DataComponentType) DataComponents.UNBREAKABLE, enumConstants[0]);
                return;
            }
        } catch (Throwable ignored) {}
        try {
            Class<?> unbClass = Class.forName("net.minecraft.world.item.component.Unbreakable");
            Constructor<?> c = unbClass.getConstructor(boolean.class);
            Object unb = c.newInstance(true);
            ((ItemStack) stack).set((net.minecraft.core.component.DataComponentType) DataComponents.UNBREAKABLE, unb);
        } catch (Throwable ignored) {}
    }

    private static ItemStack createArmorPiece(BotSettings.ArmorTier tier, EquipmentSlot slot, boolean blastProt,
                                              BotSettings s, HolderGetter<Enchantment> lookup) {
        Item item = switch (slot) {
            case HEAD -> switch (tier) {
                case LEATHER -> Items.LEATHER_HELMET;
                case CHAINMAIL -> Items.CHAINMAIL_HELMET;
                case IRON -> Items.IRON_HELMET;
                case GOLD -> Items.GOLDEN_HELMET;
                case DIAMOND -> Items.DIAMOND_HELMET;
                default -> Items.NETHERITE_HELMET;
            };
            case CHEST -> switch (tier) {
                case LEATHER -> Items.LEATHER_CHESTPLATE;
                case CHAINMAIL -> Items.CHAINMAIL_CHESTPLATE;
                case IRON -> Items.IRON_CHESTPLATE;
                case GOLD -> Items.GOLDEN_CHESTPLATE;
                case DIAMOND -> Items.DIAMOND_CHESTPLATE;
                default -> Items.NETHERITE_CHESTPLATE;
            };
            case LEGS -> switch (tier) {
                case LEATHER -> Items.LEATHER_LEGGINGS;
                case CHAINMAIL -> Items.CHAINMAIL_LEGGINGS;
                case IRON -> Items.IRON_LEGGINGS;
                case GOLD -> Items.GOLDEN_LEGGINGS;
                case DIAMOND -> Items.DIAMOND_LEGGINGS;
                default -> Items.NETHERITE_LEGGINGS;
            };
            default -> switch (tier) {
                case LEATHER -> Items.LEATHER_BOOTS;
                case CHAINMAIL -> Items.CHAINMAIL_BOOTS;
                case IRON -> Items.IRON_BOOTS;
                case GOLD -> Items.GOLDEN_BOOTS;
                case DIAMOND -> Items.DIAMOND_BOOTS;
                default -> Items.NETHERITE_BOOTS;
            };
        };
        ItemStack stack = new ItemStack(item);
        applyUnbreakable(stack);
        applyEnchant(stack, lookup, blastProt ? Enchantments.BLAST_PROTECTION : Enchantments.PROTECTION, 4);
        if (s.isArmorUnbreaking()) applyEnchant(stack, lookup, Enchantments.UNBREAKING, 3);
        if (s.isArmorMending()) applyEnchant(stack, lookup, Enchantments.MENDING, 1);
        if (s.isArmorThorns()) applyEnchant(stack, lookup, Enchantments.THORNS, 3);
        if (slot == EquipmentSlot.HEAD && s.isHelmetAquaRespiration()) {
            applyEnchant(stack, lookup, Enchantments.AQUA_AFFINITY, 1);
            applyEnchant(stack, lookup, Enchantments.RESPIRATION, 3);
        } else if (slot == EquipmentSlot.LEGS && s.isLeggingsSwiftSneak()) {
            applyEnchant(stack, lookup, Enchantments.SWIFT_SNEAK, 3);
        } else if (slot == EquipmentSlot.FEET) {
            if (s.isBootsFeatherFalling()) applyEnchant(stack, lookup, Enchantments.FEATHER_FALLING, 4);
            if (s.isBootsDepthStrider()) applyEnchant(stack, lookup, Enchantments.DEPTH_STRIDER, 3);
        }
        return stack;
    }

    private static ItemStack buildConfiguredStack(Item item, BotSettings s, HolderGetter<Enchantment> lookup) {
        if (item == Items.NETHERITE_SWORD || item == Items.DIAMOND_SWORD || item == Items.IRON_SWORD
                || item == Items.STONE_SWORD || item == Items.WOODEN_SWORD || item == Items.GOLDEN_SWORD) {
            ItemStack sw = new ItemStack(item, 1);
            applyUnbreakable(sw);
            if (s.getSwordSharpness() > 0) applyEnchant(sw, lookup, Enchantments.SHARPNESS, s.getSwordSharpness());
            applyEnchant(sw, lookup, Enchantments.UNBREAKING, 3);
            applyEnchant(sw, lookup, Enchantments.MENDING, 1);
            return sw;
        }
        if (item == Items.NETHERITE_AXE || item == Items.DIAMOND_AXE) {
            ItemStack axe = new ItemStack(item, 1);
            applyUnbreakable(axe);
            applyEnchant(axe, lookup, Enchantments.EFFICIENCY, 5);
            applyEnchant(axe, lookup, Enchantments.UNBREAKING, 3);
            return axe;
        }
        if (item == Items.SPLASH_POTION) {
            return createModSplashPotion(true);
        }
        if (item == Items.TOTEM_OF_UNDYING) {
            return new ItemStack(item, 1);
        }
        if (item == Items.ENDER_PEARL) {
            return new ItemStack(item, 16);
        }
        return new ItemStack(item, 64);
    }

    private static void applyEnchant(ItemStack stack, HolderGetter<Enchantment> lookup, ResourceKey<Enchantment> key, int level) {
        if (lookup == null || level <= 0) return;
        try {
            stack.enchant(lookup.getOrThrow(key), level);
        } catch (Throwable ignored) {}
    }

    // ==================== 12. FORMATTING & ICON HELPERS ====================

    private static String formatTierLegacy(Tier tier) {
        return switch (tier) {
            case BEGINNER -> "§aBeginner";
            case NOVICE -> "§eNovice";
            case INTERMEDIATE -> "§6Intermediate";
            case ADVANCED -> "§bAdvanced";
            case EXPERT -> "§5Expert";
            case COMPETITIVE -> "§c§lCompetitive";
            case HACKER -> "§4§l⚡ HACKER";
            case CUSTOM -> "§d§l⚙ Custom Bot";
            case DUMMY -> "§f§l🎯 Dummy Bot";
        };
    }

    private static String getPlaystyleNote(Tier tier) {
        return switch (tier) {
            case BEGINNER -> "Sword-first combat, occasional crystals & pauses";
            case NOVICE -> "Sword + crystal mix, shield breaking & strafing";
            case INTERMEDIATE -> "Uses Swiftness II potions, anchors & crystals";
            case ADVANCED -> "S-tap spacing, Strength II, foot crystals & pearls";
            case EXPERT -> "I-frame timing, Hit-Crystal combos & surrounds";
            case COMPETITIVE -> "Realistic fast crystal chains, pearls & cover defense";
            case HACKER -> "Auto-totem, 0t crystal aura, speed, no-KB & killaura";
            case CUSTOM -> "Powered by your Custom Bot Studio settings";
            case DUMMY -> "Passive target: Stand Still, Wander, Strafe or Bunny-Hop";
        };
    }

    private static Item getTierConcreteItem(Tier tier) {
        return switch (tier) {
            case BEGINNER -> ModVersionCompat.resolveConcrete(net.minecraft.world.item.DyeColor.LIME);
            case NOVICE -> ModVersionCompat.resolveConcrete(net.minecraft.world.item.DyeColor.YELLOW);
            case INTERMEDIATE -> ModVersionCompat.resolveConcrete(net.minecraft.world.item.DyeColor.ORANGE);
            case ADVANCED -> ModVersionCompat.resolveConcrete(net.minecraft.world.item.DyeColor.LIGHT_BLUE);
            case EXPERT -> ModVersionCompat.resolveConcrete(net.minecraft.world.item.DyeColor.PURPLE);
            case COMPETITIVE -> ModVersionCompat.resolveConcrete(net.minecraft.world.item.DyeColor.RED);
            case HACKER -> Items.CRYING_OBSIDIAN;
            case CUSTOM -> Items.COMPARATOR;
            case DUMMY -> Items.ARMOR_STAND;
        };
    }

    private static Item getTierIconItem(Tier tier) {
        return switch (tier) {
            case BEGINNER -> Items.WOODEN_SWORD;
            case NOVICE -> Items.STONE_SWORD;
            case INTERMEDIATE -> Items.IRON_SWORD;
            case ADVANCED -> Items.DIAMOND_SWORD;
            case EXPERT -> Items.NETHERITE_SWORD;
            case COMPETITIVE -> Items.DRAGON_HEAD;
            case HACKER -> Items.CRYING_OBSIDIAN;
            case CUSTOM -> Items.COMPARATOR;
            case DUMMY -> Items.ARMOR_STAND;
        };
    }

    private static Item getArmorIconItem(BotSettings.ArmorTier tier) {
        return switch (tier) {
            case NONE -> Items.BARRIER;
            case LEATHER -> Items.LEATHER_CHESTPLATE;
            case CHAINMAIL -> Items.CHAINMAIL_CHESTPLATE;
            case IRON -> Items.IRON_CHESTPLATE;
            case GOLD -> Items.GOLDEN_CHESTPLATE;
            case DIAMOND -> Items.DIAMOND_CHESTPLATE;
            case NETHERITE -> Items.NETHERITE_CHESTPLATE;
        };
    }

    private static Item getSwordIconItem(BotSettings.SwordTier tier) {
        return switch (tier) {
            case WOODEN -> Items.WOODEN_SWORD;
            case STONE -> Items.STONE_SWORD;
            case IRON -> Items.IRON_SWORD;
            case GOLDEN -> Items.GOLDEN_SWORD;
            case DIAMOND -> Items.DIAMOND_SWORD;
            case NETHERITE -> Items.NETHERITE_SWORD;
        };
    }

    private static String onOff(boolean b) {
        return b ? "§aON" : "§cOFF";
    }

    private static String yesNo(boolean b) {
        return b ? "§aYes" : "§cNo";
    }

    public void sendStatsSummary(ServerPlayer player) {
        UUID uuid = getUuid(player);
        PlayerProfile prof = engine.getProfile(uuid, player.getScoreboardName());
        sendMsg(player, Component.literal("§6§l═══ Super CPVP Practice Stats ═══"));
        for (Tier t : Tier.values()) {
            if (!t.isRanked()) continue;
            sendMsg(player, Component.literal(" " + formatTierLegacy(t) + ": §6" + prof.getElo(t)
                    + " ELO §7(§a" + prof.getWins(t) + "W §7/ §c" + prof.getLosses(t) + "L§7)"));
        }
        sendMsg(player, Component.literal(" §7Current Streak: §a" + prof.getCurrentStreak() + " §8| §7Best: §6" + prof.getBestStreak()));
        for (DrillType dt : DrillType.values()) {
            double pb = engine.getDrillHighScore(uuid, dt);
            if (pb > 0.0) {
                sendMsg(player, Component.literal(" §b" + dt.getTitle() + " PB: §6" + formatDrillScore(dt, pb)));
            }
        }
    }

    public void sendHelp(ServerPlayer player) {
        sendMsg(player, Component.literal("§6§l═══ Super CPVP Practice v" + UltimateCpvpModEngine.VERSION + " Guide ═══"));
        try {
            MutableComponent navBar = Component.literal("")
                    .append(buildClickableBadge("§6§l[Hub]", "/cpvp", "§eOpen Main Hub"))
                    .append(Component.literal(" "))
                    .append(buildClickableBadge("§e§l[Tiers]", "/cpvp tiers", "§eSelect Bot Tier"))
                    .append(Component.literal(" "))
                    .append(buildClickableBadge("§b§l[Loadout]", "/cpvp loadout", "§bEdit Loadout & Presets"))
                    .append(Component.literal(" "))
                    .append(buildClickableBadge("§d§l[Custom]", "/cpvp custom", "§dCustom Bot Studio"))
                    .append(Component.literal(" "))
                    .append(buildClickableBadge("§f§l[Dummy]", "/cpvp dummy", "§fDummy Bot Studio"))
                    .append(Component.literal(" "))
                    .append(buildClickableBadge("§a§l[Drills]", "/cpvp drill", "§aPractice Drills"))
                    .append(Component.literal(" "))
                    .append(buildClickableBadge("§6§l[Kit]", "/cpvp kit", "§6Kit & Inventory Editor"));
            sendMsg(player, navBar);
        } catch (Throwable ignored) {}
        sendMsg(player, Component.literal(" §6/cpvp §7- Open main CPVP hub (or §f/cpvp tiers|loadout|custom|dummy|enchants§7)"));
        sendMsg(player, Component.literal(" §6/cpvp fight [tier] [1..5] §7- Fight a bot (beginner..competitive, hacker, custom, dummy)"));
        sendMsg(player, Component.literal(" §6/refill §7- Refill your kit & health (FFA, Dummy Bot & Custom Bot fights only)"));
        sendMsg(player, Component.literal(" §6/cpvp dummy [fight|stand|wander|strafe|hop] §7- Open Dummy Bot Studio or spawn Dummy"));
        sendMsg(player, Component.literal(" §6/cpvp 1vx [2..5] [tier] §7- Open 1vX Multi-Bot menu or launch a 1vX fight"));
        sendMsg(player, Component.literal(" §6/cpvp ffa [start|refill|leave] §7- Free-For-All & Sandbox kit mode (3s timer)"));
        sendMsg(player, Component.literal(" §6/cpvp drill [type|settings] §7- Practice drills & Drill Customization Studio"));
        sendMsg(player, Component.literal(" §6/cpvp kit [edit|enchants|save|cancel|reset] §7- Open GUI Kit, Inventory & Armor Enchant Editor"));
        sendMsg(player, Component.literal(" §6/cpvp reset §7- Global Reset: restore ALL settings & kits to flagship defaults"));
        sendMsg(player, Component.literal(" §6/cpvp stats §7- View ELO ratings, win streaks, and drill Personal Bests"));
        sendMsg(player, Component.literal(" §6/cpvp leave §7- Leave fight/drill/FFA & safely restore arena"));
    }

    // ==================== 13. ModRuntimeBridge COMMAND DISPATCH ADAPTERS ====================

    @Override
    public boolean hasAdminPermission(Object rawSource) {
        return ModVersionCompat.hasAdminPermission(rawSource);
    }

    @Override
    public void sendSourceMessageBridge(Object rawSource, String msg) {
        sendSourceMessage(rawSource, msg);
    }

    @Override
    public boolean notifyUpdateAvailable(Object rawSource, String currentVersion, String latestVersion, String url, Set<UUID> notifiedPlayers) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p != null && notifiedPlayers.add(getUuid(p))) {
            ModVersionCompat.sendUpdateAvailableChat(p, currentVersion, latestVersion, url);
            return true;
        }
        return false;
    }

    @Override
    public boolean notifyAlphaIfNeeded(Object rawSource, String notice, Set<UUID> notifiedPlayers) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p != null && notifiedPlayers.add(getUuid(p))) {
            sendMsg(p, Component.literal("§6§l[ALPHA] §e" + notice));
            return true;
        }
        return false;
    }

    @Override
    public boolean handleOpenMainMenu(Object rawSource) {
        openMenuFromCommand(rawSource, this::openMainMenu);
        return true;
    }

    @Override
    public boolean handleOpenTierMenu(Object rawSource) {
        openMenuFromCommand(rawSource, this::openTierMenu);
        return true;
    }

    @Override
    public boolean handleOpenLoadoutMenu(Object rawSource) {
        openMenuFromCommand(rawSource, this::openLoadoutMenu);
        return true;
    }

    @Override
    public boolean handleOpenTuningMenu(Object rawSource) {
        openMenuFromCommand(rawSource, this::openTuningMenu);
        return true;
    }

    @Override
    public boolean handleOpenArmorEnchantMenu(Object rawSource) {
        openMenuFromCommand(rawSource, sp -> openArmorEnchantMenu(sp, isPlayerInKitEditor(sp)));
        return true;
    }

    @Override
    public boolean handleOpenDummyMenu(Object rawSource) {
        openMenuFromCommand(rawSource, this::openDummyMenu);
        return true;
    }

    @Override
    public boolean handleSetDummyMovement(Object rawSource, BotSettings.DummyMovement movement) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        UUID uuid = getUuid(p);
        BotSettings s = engine.getSettings(uuid);
        s.setDummyMovement(movement);
        engine.saveSettings(uuid);
        playModSound(p, "ui.button.click", 0.6f, 1.3f);
        sendMsg(p, Component.literal("§aDummy Bot movement set to §f" + movement.getLabel() + "§a."));
        return true;
    }

    @Override
    public boolean handleOpenMultiBotMenu(Object rawSource) {
        openMenuFromCommand(rawSource, this::openMultiBotMenu);
        return true;
    }

    @Override
    public boolean handleOpenDrillMenu(Object rawSource) {
        openMenuFromCommand(rawSource, this::openDrillMenu);
        return true;
    }

    @Override
    public boolean handleOpenDrillSettingsMenu(Object rawSource) {
        openMenuFromCommand(rawSource, this::openDrillSettingsMenu);
        return true;
    }

    @Override
    public boolean handleStartFight(Object rawSource, Tier tier, int count) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        startFight(p, tier, count);
        return true;
    }

    @Override
    public boolean handleStartDrill(Object rawSource, DrillType type) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        startDrill(p, type);
        return true;
    }

    @Override
    public boolean handleStartFfa(Object rawSource) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        startFfa(p);
        return true;
    }

    @Override
    public boolean handleFfaRefill(Object rawSource) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        refillFfaKit(p);
        return true;
    }

    @Override
    public boolean handleRefill(Object rawSource) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        refillActiveSessionKit(p);
        return true;
    }

    @Override
    public boolean handleKitAction(Object rawSource, String act) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        switch (act) {
            case "save" -> saveKitEditorFromCommand(p);
            case "cancel" -> cancelKitEditorFromCommand(p);
            case "reset" -> resetCustomKitOnly(p);
            case "enchants", "armor" -> openMenuFromCommand(rawSource, sp -> openArmorEnchantMenu(sp, isPlayerInKitEditor(sp)));
            case "loadout" -> openMenuFromCommand(rawSource, this::openLoadoutMenu);
            default -> openMenuFromCommand(rawSource, this::openKitEditorMenu);
        }
        return true;
    }

    @Override
    public boolean handleGlobalReset(Object rawSource) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        resetPlayerEverything(getUuid(p));
        playModSound(p, "entity.player.levelup", 0.8f, 1.2f);
        sendSourceMessage(rawSource, "§a§l✔ GLOBAL RESET COMPLETE! §7All settings, kits, custom AI, and drills restored to flagship defaults!");
        return true;
    }

    @Override
    public boolean handleStats(Object rawSource, boolean textOnly) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        if (textOnly) {
            sendStatsSummary(p);
        } else {
            openMenuFromCommand(rawSource, this::openMyStatsMenu);
        }
        return true;
    }

    @Override
    public boolean handleLeaveSession(Object rawSource) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        leaveSession(p);
        return true;
    }

    @Override
    public boolean handleHelp(Object rawSource) {
        ServerPlayer p = extractPlayer(rawSource);
        if (p == null) return false;
        sendHelp(p);
        return true;
    }
}
