package io.github.dmcstyles;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.AttackRange;
import io.papermc.paper.datacomponent.item.SwingAnimation;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.bukkit.util.BoundingBox;
import com.destroystokyo.paper.event.player.PlayerJumpEvent;

public class DmcStylesPlugin extends JavaPlugin implements Listener, TabExecutor {
    private final Map<UUID, PlayerState> states = new HashMap<>();
    private StyleItems items;
    private NamespacedKey styleKey;
    private Settings settings;
    private long tick;
    private PendingHit pendingHit;
    private MovementLock movementLock;
    private ComboHover comboHover;
    private EmptyHandInput emptyHandInput;
    private boolean debug;
    private NamespacedKey comboGravityKey;
    private NamespacedKey releaseChargeKey;
    private ReleaseDamage releaseDamage;
    private TeleportOutline teleportOutline;
    private NamespacedKey teleportCooldownKey;
    java.util.function.LongSupplier releaseClock = System::nanoTime;
    java.util.function.LongSupplier teleportClock = System::currentTimeMillis;

    private static final class PendingHit {
        final UUID attacker;
        final UUID victim;
        boolean landed;
        PendingHit(Player p, LivingEntity target) { attacker = p.getUniqueId(); victim = target.getUniqueId(); }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        var storedConfig = YamlConfiguration.loadConfiguration(new java.io.File(getDataFolder(), "config.yml"));
        if (Settings.migrate(storedConfig)) {
            try { storedConfig.save(new java.io.File(getDataFolder(), "config.yml")); reloadConfig(); }
            catch (java.io.IOException ex) { throw new IllegalStateException("Cannot migrate DMCStyles config", ex); }
        }
        settings = Settings.load(getConfig());
        debug = getConfig().getBoolean("debug", false);
        styleKey = new NamespacedKey(this, "style");
        movementLock = new MovementLock(this);
        comboHover = new ComboHover(this);
        comboGravityKey = new NamespacedKey(this, "combo_original_gravity");
        releaseChargeKey = new NamespacedKey(this, "release_charge");
        releaseDamage = new ReleaseDamage();
        teleportOutline = new TeleportOutline(this);
        teleportCooldownKey = new NamespacedKey(this, "trickster_teleport_ready_at");
        items = new StyleItems(this);
        emptyHandInput = new EmptyHandInput(this);
        Objects.requireNonNull(getCommand("style")).setExecutor(this);
        Objects.requireNonNull(getCommand("style")).setTabCompleter(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(comboHover, this);
        Bukkit.getPluginManager().registerEvents(releaseDamage, this);
        for (Player p : Bukkit.getOnlinePlayers()) {
            items.restoreInventory(p);
            restoreComboGravity(p);
            comboHover.restore(p);
            movementLock.update(p, false);
            state(p);
        }
        Bukkit.getScheduler().runTaskTimer(this, this::advance, 1, 1);
        getLogger().info("DMC Styles test build enabled for Paper 26.3. /style <royalguard|trickster|swordmaster>");
    }

    @Override public void onDisable() {
        if (items == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            endCombo(p, state(p));
            clearOverlay(p, state(p));
            if (items.prepared(p.getInventory().getItemInMainHand())) p.clearActiveItem();
            items.restoreInventory(p);
            movementLock.update(p, false);
        }
        states.clear();
        emptyHandInput.close();
        teleportOutline.close();
    }

    private PlayerState state(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), ignored -> {
            PlayerState s = new PlayerState();
            Style saved = Style.parse(p.getPersistentDataContainer().getOrDefault(styleKey, PersistentDataType.STRING, "swordmaster"));
            s.style = saved == null ? Style.SWORDMASTER : saved;
            s.releaseCharge = Math.clamp(p.getPersistentDataContainer().getOrDefault(releaseChargeKey, PersistentDataType.INTEGER, 0), 0, 4);
            s.teleportReadyAtMillis = p.getPersistentDataContainer().getOrDefault(teleportCooldownKey, PersistentDataType.LONG, 0L);
            if (s.teleportReadyAtMillis > teleportClock.getAsLong()) {
                s.teleportCooldown.startMillis("Телепорт", s.teleportReadyAtMillis - settings.teleport().cooldownMillis(), s.teleportReadyAtMillis);
            }
            return s;
        });
    }

    private void advance() {
        tick++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerState s = state(p);
            if (p.isDead()) { clearOverlay(p, s); continue; }
            items.synchronize(p, s.style == Style.ROYALGUARD && p.hasPermission("dmcstyles.use"));
            if (s.guardHeld && (!offhandAllowed(p, s.style) || !p.hasPermission("dmcstyles.use"))) endGuard(p, s);
            if (s.guardHeld && s.emptyHandGuard && tick >= s.emptyHandUntil) endGuard(p, s);
            movementLock.update(p, s.frozen(tick));
            // Ground input is stopped on the client. Air strafing is independent of walking
            // speed; Royalguard still damps X/Z there while preserving natural vertical motion.
            if (s.frozen(tick) && !s.hovering() && !p.isOnGround()) stopHorizontalMotion(p);
            if (s.guardHeld && tick % 3 == 0) guardParticles(p, false);
            if (s.dashStart >= 0) advanceDash(p, s);
            if (s.comboStart >= 0) advanceCombo(p, s);
            if (s.axeStart >= 0) advanceAxe(p, s);
            if (s.release != null) advanceRelease(p, s, p.getLocation());
            updateTeleportPreview(p, s, p.isSneaking());
            emptyHandInput.update(p, settings.emptyHandEnabled() && emptyHandStyle(s.style)
                && p.getInventory().getItemInMainHand().isEmpty() && offhandAllowed(p, s.style)
                && p.hasPermission("dmcstyles.use") && !p.isInsideVehicle() && !p.isFlying()
                && p.getGameMode() != GameMode.SPECTATOR);
            renderOverlay(p, s);
        }
    }

    private void feedback(Player p, PlayerState s, String message) {
        if (!debug || tick < s.feedbackUntil) return;
        actionBar(p, Component.text(message, NamedTextColor.YELLOW));
        s.feedbackUntil = tick + 10;
    }

    private void actionBar(Player p, Component message) {
        if (!debug) return;
        PlayerState s = state(p);
        s.debugMessage = message;
        CooldownDisplay cooldown = s.cooldowns.get(s.style);
        s.debugMessageUntil = cooldown == null ? tick + 20 : cooldown.messageUntil(tick);
        renderOverlay(p, s);
    }

    private Component debugBar(Player p, PlayerState s) {
        if (!debug) return Component.empty();
        CooldownDisplay cooldown = s.cooldowns.get(s.style);
        Component bar = cooldown == null ? null : cooldown.render(tick);
        if (s.style == Style.TRICKSTER) {
            Component teleport = s.teleportCooldown.render(teleportClock.getAsLong());
            if (teleport != null) bar = bar == null ? teleport : bar.append(Component.text("  ·  ", NamedTextColor.DARK_GRAY)).append(teleport);
        }
        if (s.style == Style.ROYALGUARD && (s.releaseCharge > 0 || s.guardHeld || s.release != null
            || (s.debugMessage != null && tick < s.debugMessageUntil))) {
            Component charge = Component.text("Заряд [", NamedTextColor.GRAY)
                .append(Component.text("▰".repeat(s.releaseCharge), NamedTextColor.GOLD))
                .append(Component.text("▱".repeat(4 - s.releaseCharge), NamedTextColor.DARK_GRAY))
                .append(Component.text("] " + s.releaseCharge * 25 + "%", NamedTextColor.GOLD));
            bar = bar == null ? charge : bar.append(Component.text("  ")).append(charge);
        }
        if (s.debugMessage != null && tick < s.debugMessageUntil) {
            bar = bar == null ? s.debugMessage : bar.append(Component.text("  ·  ", NamedTextColor.DARK_GRAY))
                .append(s.debugMessage);
        }
        return bar == null ? Component.empty() : bar;
    }

    private void renderOverlay(Player p, PlayerState s) {
        boolean hudVisible = getConfig().getBoolean("hud.enabled", true) && p.hasPermission("dmcstyles.use") && !p.isDead();
        if (!hudVisible) s.hudTransition.clear();
        Component hud = hudVisible ? s.hudTransition.render(s.style, s.releaseCharge, tick) : Component.empty();
        Component diagnostics = debugBar(p, s);
        s.debugBarVisible = !diagnostics.equals(Component.empty());
        // An empty parent prevents the HUD's font/color from leaking into debug text.
        Component overlay = hud.equals(Component.empty()) ? diagnostics : Component.empty().append(hud).append(diagnostics);
        boolean visible = !overlay.equals(Component.empty());
        if (!overlay.equals(s.lastOverlay) || s.debugBarVisible || visible && tick - s.overlaySentAt >= 20) {
            if (visible || s.lastOverlay != null && !s.lastOverlay.equals(Component.empty())) p.sendActionBar(overlay);
            s.lastOverlay = overlay;
            s.overlaySentAt = tick;
        }
    }

    private void clearOverlay(Player p, PlayerState s) {
        s.hudTransition.clear();
        if (s.lastOverlay != null && !s.lastOverlay.equals(Component.empty())) p.sendActionBar(Component.empty());
        s.lastOverlay = Component.empty();
        s.debugBarVisible = false;
    }

    private void clearDebugBars() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerState s = state(player);
            s.debugMessage = null;
            s.debugMessageUntil = 0;
            s.debugBarVisible = false;
            renderOverlay(player, s);
        }
    }

    private void message(CommandSender sender, String text) {
        if (debug || !(sender instanceof Player)) sender.sendMessage(text);
    }

    private void message(Player p, Component text) {
        if (debug) p.sendMessage(text);
    }

    private void stopHorizontalMotion(Player p) {
        Vector velocity = p.getVelocity();
        if (velocity.getX() != 0 || velocity.getZ() != 0) p.setVelocity(velocity.setX(0).setZ(0));
    }

    private boolean offhandAllowed(Player p, Style style) {
        ItemStack off = p.getInventory().getItemInOffHand();
        return off.isEmpty() || style == Style.SWORDMASTER && StyleItems.sword(off)
            && StyleItems.sword(p.getInventory().getItemInMainHand());
    }

    private boolean teleportGesture(Player p, PlayerState s) {
        return s.style == Style.TRICKSTER && p.isSneaking();
    }

    private boolean teleportAvailable(Player p, PlayerState s) {
        ItemStack main = p.getInventory().getItemInMainHand();
        return s.style == Style.TRICKSTER && !p.isDead() && !s.busy(tick) && !s.teleportInProgress
            && p.hasPermission("dmcstyles.use") && offhandAllowed(p, s.style)
            && (items.supported(main) || (main.isEmpty() && settings.emptyHandEnabled()))
            && !p.isInsideVehicle() && !p.isFlying() && !p.isGliding() && p.getGameMode() != GameMode.SPECTATOR;
    }

    private void updateTeleportPreview(Player p, PlayerState s, boolean sneaking) {
        updateTeleportPreview(p, s, sneaking, null);
    }

    private void updateTeleportPreview(Player p, PlayerState s, boolean sneaking, Location view) {
        if (!sneaking || !teleportAvailable(p, s)) { teleportOutline.remove(p); return; }
        var target = view == null ? TeleportTargeting.select(p, settings.teleport().range())
            : TeleportTargeting.select(p, settings.teleport().range(), view);
        TeleportOutline.Status status = !target.valid() ? TeleportOutline.Status.BLOCKED
            : teleportClock.getAsLong() < s.teleportReadyAtMillis ? TeleportOutline.Status.COOLDOWN : TeleportOutline.Status.READY;
        teleportOutline.show(p, target.block(), status);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleportPreviewMove(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent
            || (!event.hasChangedOrientation() && !event.hasChangedPosition())) return;
        Player p = event.getPlayer();
        if (p.isSneaking() && state(p).style == Style.TRICKSTER) {
            updateTeleportPreview(p, state(p), true, event.getTo());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void sneak(PlayerToggleSneakEvent event) {
        updateTeleportPreview(event.getPlayer(), state(event.getPlayer()), event.isSneaking());
    }

    private void teleportTrickster(Player p, PlayerState s) {
        if (!teleportAvailable(p, s)) return;
        long now = teleportClock.getAsLong();
        if (now < s.teleportReadyAtMillis) {
            feedback(p, s, String.format(Locale.ROOT, "Телепорт: КД %.1f с", (s.teleportReadyAtMillis - now) / 1000.0));
            return;
        }
        // Always recheck the aim/world on click; never trust last tick's green frame.
        var target = TeleportTargeting.select(p, settings.teleport().range());
        if (!target.valid()) { feedback(p, s, "Телепорт: " + target.problem()); return; }
        Location from = p.getLocation();
        boolean success;
        s.teleportInProgress = true;
        s.teleportDestination = target.destination().clone();
        s.teleportSupport = target.block();
        try {
            success = p.teleport(target.destination(), PlayerTeleportEvent.TeleportCause.PLUGIN);
        } finally {
            s.teleportInProgress = false;
            s.teleportDestination = null;
            s.teleportSupport = null;
        }
        if (!success || !p.getWorld().equals(target.destination().getWorld())
            || p.getLocation().distanceSquared(target.destination()) > 1.0E-6) {
            feedback(p, s, "Телепорт отменён");
            return;
        }
        now = teleportClock.getAsLong();
        p.setFoodLevel(Math.max(0, p.getFoodLevel() - 4));
        s.teleportReadyAtMillis = now + settings.teleport().cooldownMillis();
        p.getPersistentDataContainer().set(teleportCooldownKey, PersistentDataType.LONG, s.teleportReadyAtMillis);
        s.teleportCooldown.startMillis("Телепорт", now, s.teleportReadyAtMillis);
        p.setVelocity(new Vector());
        p.setFallDistance(0);
        emptyHandInput.remove(p);
        teleportOutline.remove(p);
        from.getWorld().playSound(from, Sound.ENTITY_ENDERMAN_TELEPORT, .6f, 1.4f);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, .6f, 1.4f);
        renderOverlay(p, s);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void validateTricksterTeleport(PlayerTeleportEvent event) {
        PlayerState s = state(event.getPlayer());
        if (!s.teleportInProgress) return;
        Location destination = event.getTo();
        var target = s.teleportSupport == null ? null : TeleportTargeting.onBlock(event.getPlayer(), s.teleportSupport, settings.teleport().range());
        if (destination == null || s.teleportDestination == null || target == null || !target.valid()
            || !destination.getWorld().equals(s.teleportDestination.getWorld())
            || destination.distanceSquared(s.teleportDestination) > 1.0E-6
            || destination.distanceSquared(target.destination()) > 1.0E-6
            || destination.distanceSquared(event.getFrom()) > settings.teleport().range() * settings.teleport().range() + 1.0E-9
            || TeleportTargeting.obstruction(event.getPlayer(), destination) != null) event.setCancelled(true);
    }

    private boolean activate(Player p) {
        PlayerState s = state(p);
        if (s.style == Style.OFF || !p.hasPermission("dmcstyles.use")) return false;
        if (!offhandAllowed(p, s.style)) {
            feedback(p, s, "Освободи вторую руку: исключение — два меча в Swordmaster");
            return false;
        }
        ItemStack main = p.getInventory().getItemInMainHand();
        if (!items.supported(main) && !(emptyHandStyle(s.style) && main.isEmpty() && settings.emptyHandEnabled())) {
            feedback(p, s, "Возьми меч/топор; Royalguard и Trickster доступны и с пустой рукой");
            return false;
        }
        if (p.isInsideVehicle() || p.isFlying() || p.getGameMode() == GameMode.SPECTATOR) {
            feedback(p, s, "Приём недоступен в транспорте или режиме полёта");
            return false;
        }
        boolean reblock = s.style == Style.ROYALGUARD && !s.guardHeld && tick < s.guardExitUntil
            && tick >= s.stunUntil && s.dashStart < 0 && s.comboStart < 0 && s.axeStart < 0 && s.release == null;
        if (s.busy(tick) && !reblock) return false;
        switch (s.style) {
            case ROYALGUARD -> {
                if (p.isGliding()) p.setGliding(false);
                s.guardHeld = true;
                s.guardStart = tick;
                s.guardExitUntil = 0;
                s.emptyHandGuard = main.isEmpty();
                s.forwardHeld = p.getCurrentInput().isForward();
                stopHorizontalMotion(p);
                movementLock.update(p, true);
                s.cooldown(Style.ROYALGUARD).waiting("Royalguard", "блок");
                actionBar(p, Component.text("Royalguard: подготовка", NamedTextColor.GOLD));
                return true;
            }
            case TRICKSTER -> {
                if (tick < s.dashReady) { feedback(p, s, "Trickster: восстановление"); return false; }
                if (p.isGliding()) p.setGliding(false);
                s.dashStart = tick;
                s.dashReady = CombatRules.dashReadyAt(tick, settings.dashDuration(), settings.dashCooldown());
                s.cooldown(Style.TRICKSTER).start("Trickster", tick, s.dashReady);
                s.dashDirection = dashDirection(p);
                applyDashImpulse(p, s);
                p.setFoodLevel(Math.max(0, p.getFoodLevel() - 1));
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, .7f, 1.7f);
                renderOverlay(p, s);
                return true;
            }
            case SWORDMASTER -> {
                if (tick < s.swordReady) { feedback(p, s, "Swordmaster: восстановление"); return false; }
                if (StyleItems.sword(main) && StyleItems.sword(p.getInventory().getItemInOffHand())) {
                    LivingEntity firstTarget = target(p);
                    if (firstTarget == null) { feedback(p, s, "Цель должна быть под прицелом в досягаемости меча"); return false; }
                    if (!comboHover.begin(p)) { feedback(p, s, "Не удалось зафиксировать игрока для серии"); return false; }
                    s.comboStart = tick;
                    s.comboIndex = 0;
                    s.comboHits = 0;
                    s.comboTarget = firstTarget.getUniqueId();
                    s.mainSnapshot = main.clone();
                    s.offSnapshot = p.getInventory().getItemInOffHand().clone();
                    s.swordReady = tick + settings.dualDuration() + settings.dualCooldown();
                    s.cooldown(Style.SWORDMASTER).start("Два меча", tick, s.swordReady);
                    p.getPersistentDataContainer().set(comboGravityKey, PersistentDataType.BYTE, (byte) (p.hasGravity() ? 1 : 0));
                    p.setGravity(false);
                    p.setVelocity(new Vector());
                    movementLock.update(p, true);
                    p.clearActiveItem();
                    advanceCombo(p, s);
                    renderOverlay(p, s);
                    return true;
                }
                if (StyleItems.sword(main)) {
                    LivingEntity victim = target(p);
                    if (victim == null) { feedback(p, s, "Цель должна быть под прицелом в досягаемости меча"); return false; }
                    s.swordReady = tick + settings.launcherCooldown();
                    s.cooldown(Style.SWORDMASTER).start("Меч", tick, s.swordReady);
                    p.swingMainHand();
                    if (strike(p, victim, main, settings.launcherDamage())) {
                        WeaponWear.apply(p, EquipmentSlot.HAND, settings.launcherWear());
                        if (!victim.isDead()) {
                            if (victim.isGliding()) victim.setGliding(false);
                            Vector motion = victim.getVelocity();
                            motion.setY(launchVelocity(victim, settings.launcherHeight()));
                            victim.setVelocity(motion);
                        }
                        victim.getWorld().spawnParticle(Particle.SWEEP_ATTACK, victim.getLocation().add(0, 1, 0), 1);
                    }
                    renderOverlay(p, s);
                    return true;
                }
                if (StyleItems.axe(main)) {
                    if (p.isGliding() || p.isInWater()) {
                        feedback(p, s, "Удар топором недоступен в воде или на элитре"); return false;
                    }
                    s.axeStart = tick;
                    s.leftGround = !p.isOnGround();
                    s.cooldown(Style.SWORDMASTER).waiting("Топор", "до приземления");
                    s.mainSnapshot = main.clone();
                    Vector motion = p.getVelocity();
                    motion.setY(launchVelocity(p, settings.axeHeight()));
                    p.setVelocity(motion);
                    p.swingMainHand();
                    renderOverlay(p, s);
                    return true;
                }
                feedback(p, s, "Swordmaster: нужен меч или топор");
                return false;
            }
            default -> { return false; }
        }
    }

    private void endGuard(Player p, PlayerState s) {
        if (!s.guardHeld) return;
        s.guardHeld = false;
        s.emptyHandGuard = false;
        s.guardExitUntil = Math.max(tick, s.guardStart + settings.guardPrepare()) + settings.guardRecovery();
        s.cooldown(Style.ROYALGUARD).start("Royalguard", tick, s.guardExitUntil);
        actionBar(p, Component.text("Royalguard: выход из блока", NamedTextColor.GRAY));
    }

    private Vector dashDirection(Player p) {
        Vector forward = p.getLocation().getDirection().setY(0);
        if (forward.lengthSquared() < 1.0E-8) {
            double yaw = Math.toRadians(p.getYaw());
            forward = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        }
        forward.normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        var input = p.getCurrentInput();
        Vector direction = forward.clone().multiply((input.isForward() ? 1 : 0) - (input.isBackward() ? 1 : 0));
        direction.add(right.multiply((input.isRight() ? 1 : 0) - (input.isLeft() ? 1 : 0)));
        return direction.lengthSquared() < 1.0E-8 ? forward : direction.normalize();
    }

    @EventHandler
    public void input(PlayerInputEvent event) {
        Player p = event.getPlayer();
        PlayerState s = state(p);
        boolean pressedForward = event.getInput().isForward() && !s.forwardHeld;
        s.forwardHeld = event.getInput().isForward();
        if (pressedForward && s.style == Style.ROYALGUARD && s.guardHeld) startRelease(p, s);
    }

    private void startRelease(Player p, PlayerState s) {
        if (tick < s.releaseBlockedUntil) {
            feedback(p, s, "Release: после парирования подожди " + (s.releaseBlockedUntil - tick) + " т.");
            return;
        }
        if (s.release != null || tick < s.stunUntil || !offhandAllowed(p, s.style) || !p.hasPermission("dmcstyles.use")
            || p.isInsideVehicle() || p.isFlying() || p.isDead() || p.getGameMode() == GameMode.SPECTATOR
            || BlockInteractionPriority.aimedAt(p)) return;
        ReleaseSettings config = settings.release();
        long now = releaseClock.getAsLong();
        boolean perfect = s.lastHostileHitNanos != Long.MIN_VALUE && now >= s.lastHostileHitNanos
            && now - s.lastHostileHitNanos < config.perfectWindowMillis() * 1_000_000L;
        int charge = s.releaseCharge;
        s.lastHostileHitNanos = Long.MIN_VALUE; // A single real hit cannot prime several Releases.
        s.releaseCharge = 0;
        p.getPersistentDataContainer().set(releaseChargeKey, PersistentDataType.INTEGER, 0);
        s.guardHeld = false;
        s.emptyHandGuard = false;
        s.guardExitUntil = 0;
        // Set the run before clearActiveItem: native release events must not restart guard recovery.
        s.release = new ReleaseRun(tick + config.duration(), perfect, charge, config.damage(perfect, charge),
            p.getLocation(), p.getBoundingBox().clone());
        s.cooldown(Style.ROYALGUARD).start("Release", tick, tick + config.duration());
        movementLock.update(p, false);
        p.clearActiveItem();
        ReleaseArmorWear.apply(p, config.armorCost());
        double yaw = Math.toRadians(p.getYaw());
        Vector direction = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector old = p.getVelocity();
        Vector impulse = direction.multiply(config.impulse()).add(new Vector(old.getX() * config.carry(),
            old.getY() + config.lift(), old.getZ() * config.carry()));
        p.setVelocity(impulse);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, .8f, perfect ? 1.8f : 1.1f);
        actionBar(p, Component.text((perfect ? "Идеальный Release" : "Release") + ": заряд " + charge * 25
            + "% → 0%, урон до брони " + hearts(config.damage(perfect, charge)) + " ♥", NamedTextColor.GOLD));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void releaseMove(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent || !event.hasChangedPosition()) return;
        PlayerState s = state(event.getPlayer());
        if (s.release != null) advanceRelease(event.getPlayer(), s, event.getTo());
    }

    private void advanceRelease(Player p, PlayerState s, Location destination) {
        ReleaseRun run = s.release;
        if (run == null || run.resolvingImpact) return;
        if (p.isDead() || !p.hasPermission("dmcstyles.use") || p.isInsideVehicle() || p.isFlying()
            || !run.previous.getWorld().equals(destination.getWorld()) || tick > run.endsAt) { s.release = null; return; }
        Vector motion = destination.toVector().subtract(run.previous.toVector());
        if (motion.lengthSquared() > 16 * 16) { s.release = null; return; }
        BoundingBox swept = run.body.clone().union(run.body.clone().shift(motion)).expand(.001);
        double nearest = Double.POSITIVE_INFINITY;
        LivingEntity enemy = null;
        for (Entity entity : p.getWorld().getNearbyEntities(swept)) {
            if (!(entity instanceof LivingEntity candidate) || candidate instanceof org.bukkit.entity.ArmorStand
                || !canHit(p, candidate) || candidate.isInvulnerable()) continue;
            double distance = ReleaseCollision.distance(run.body, motion, candidate.getBoundingBox());
            if (distance < nearest) { nearest = distance; enemy = candidate; }
        }
        // Stop the obstacle query just before a candidate contact: hard-bodied enemies such as
        // shulkers must count as the target, rather than as the wall that shields that same target.
        double length = motion.length();
        Vector checkedMotion = enemy != null && length > 1.0E-9
            ? motion.clone().multiply(Math.max(0, nearest - .002) / length) : motion;
        double obstacle = ReleaseCollision.wallDistance(p.getWorld(), run.body, checkedMotion);
        if (Double.isFinite(obstacle)) enemy = null;
        run.previous = destination.clone();
        run.body.shift(motion);
        if (enemy != null) {
            // Keep perfect-Release protection through the native hit (including Thorns), but
            // mark the impact so nested move/damage callbacks cannot hit another target.
            run.resolvingImpact = true;
            try {
                var inflicted = releaseDamage.apply(enemy, DamageSource.builder(DamageType.PLAYER_ATTACK)
                    .withCausingEntity(p).withDirectEntity(p).build(), run.damage, false);
                double selfDamage = 0;
                if (!run.perfect && inflicted.accepted() && !p.isDead()) {
                    s.suppressKnockbackUntil = tick;
                    selfDamage = releaseDamage.apply(p, DamageSource.builder(DamageType.MOB_ATTACK).build(),
                        settings.release().selfDamage(), true).finalDamage();
                }
                releaseResult(p, run, inflicted.finalDamage(), selfDamage,
                    inflicted.accepted() ? "попадание" : "урон отменён");
            } finally {
                if (s.release == run) s.release = null;
            }
        } else if (Double.isFinite(obstacle) || tick >= run.endsAt) {
            s.release = null;
            releaseResult(p, run, 0, 0, Double.isFinite(obstacle) ? "препятствие" : "промах");
        }
    }

    private void releaseResult(Player p, ReleaseRun run, double enemyDamage, double selfDamage, String result) {
        state(p).cooldown(Style.ROYALGUARD).start("Release", tick, tick);
        actionBar(p, Component.text((run.perfect ? "Идеальный Release" : "Release") + ": " + result
            + ", врагу " + hearts(enemyDamage) + " ♥, себе " + hearts(selfDamage)
            + " ♥, потрачен заряд " + run.charge * 25 + "%", NamedTextColor.GOLD));
        if (debug) state(p).debugMessageUntil = tick + 40;
    }

    private static String hearts(double healthPoints) { return String.format(Locale.ROOT, "%.1f", healthPoints / 2); }

    private void applyDashImpulse(Player p, PlayerState s) {
        Vector before = p.getVelocity();
        Vector impulse = s.dashDirection.clone().multiply(settings.dashImpulse());
        impulse.setX(impulse.getX() + before.getX() * settings.dashCarry());
        impulse.setZ(impulse.getZ() + before.getZ() * settings.dashCarry());
        impulse.setY(before.getY() + settings.dashLift());
        // Exactly one knockback-like impulse. Vanilla gravity, drag and collisions control the
        // entire trajectory, including momentum after i-frames/cooldown expire.
        p.setVelocity(impulse);
    }

    private void advanceDash(Player p, PlayerState s) {
        if (tick >= s.dashStart + settings.dashDuration()) {
            s.dashStart = -1;
            return;
        }
        p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation().add(0, .8, 0), 3, .15, .3, .15, .01);
    }

    private void advanceCombo(Player p, PlayerState s) {
        if (!comboHover.update(p)) { endCombo(p, s); return; }
        if (!sameEquipment(p, s, true)) { endCombo(p, s); return; }
        int[] offsets = CombatRules.comboOffsets(settings.dualDuration());
        while (s.comboIndex < offsets.length && tick >= s.comboStart + offsets[s.comboIndex]) {
            boolean offhand = s.comboIndex == 1;
            p.clearActiveItem();
            // The vanilla swing state can ignore a second hand while a previous swing is still
            // in its first half. Space attacks out and explicitly animate the selected hand.
            int interval = Math.max(1, settings.dualDuration() / 2);
            p.swingHand(offhand ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND,
                SwingAnimation.swingAnimation().type(SwingAnimation.Animation.WHACK)
                    .duration(Math.min(6, interval)).build());
            LivingEntity victim = target(p);
            ItemStack weapon = offhand ? p.getInventory().getItemInOffHand() : p.getInventory().getItemInMainHand();
            if (victim != null && victim.getUniqueId().equals(s.comboTarget) && strike(p, victim, weapon, 1.0, true)) {
                s.comboHits++;
                WeaponWear.apply(p, offhand ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND, settings.dualWear());
                victim.getWorld().spawnParticle(Particle.SWEEP_ATTACK, victim.getLocation().add(0, 1, 0), 1);
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, .7f, 1.3f);
            }
            s.comboIndex++;
            if (!sameEquipment(p, s, true)) { endCombo(p, s); return; }
        }
        if (s.comboIndex == 3) {
            endCombo(p, s);
            actionBar(p, Component.text("Два меча: " + s.comboHits + "/3 попаданий", NamedTextColor.AQUA));
        }
    }

    private void endCombo(Player p, PlayerState s) {
        s.comboStart = -1;
        comboHover.restore(p);
        restoreComboGravity(p);
        movementLock.update(p, s.frozen(tick));
    }

    private void restoreComboGravity(Player p) {
        Byte original = p.getPersistentDataContainer().get(comboGravityKey, PersistentDataType.BYTE);
        if (original != null) {
            p.setGravity(original != 0);
            p.getPersistentDataContainer().remove(comboGravityKey);
        }
    }

    private void advanceAxe(Player p, PlayerState s) {
        if (!p.isOnGround()) s.leftGround = true;
        // isOnGround can remain stale until the client sends its first jump movement. Do not
        // detonate while the launch impulse is still ascending. A blocked launch has a fallback.
        if ((s.leftGround || tick >= s.axeStart + 10) && tick > s.axeStart + 2
            && p.isOnGround() && p.getVelocity().getY() <= 0) {
            s.axeStart = -1;
            s.fallSafeUntil = tick + 2;
            s.stunUntil = tick + settings.axeStun();
            s.cooldown(Style.SWORDMASTER).start("Топор", tick, s.stunUntil);
            p.setVelocity(new Vector());
            movementLock.update(p, true);
            int candidates = 0, hits = 0;
            if (sameEquipment(p, s, false)) {
                Location center = p.getLocation();
                var area = CombatRules.slamArea(center, settings.axeWidth(), settings.axeVerticalReach());
                for (Entity entity : p.getWorld().getNearbyEntities(area)) {
                    if (!(entity instanceof LivingEntity victim) || !canHit(p, victim) || !area.overlaps(victim.getBoundingBox())) continue;
                    candidates++;
                    // An area shockwave checks its volume, not an eye-to-eye ray. Supporting ledges
                    // and walls inside the small volume do not make an otherwise eligible target miss.
                    if (strike(p, victim, p.getInventory().getItemInMainHand(), 1.0, true)) hits++;
                }
                if (hits > 0) WeaponWear.apply(p, EquipmentSlot.HAND, settings.axeWear());
                p.getWorld().spawnParticle(Particle.EXPLOSION, center.clone().add(0, .2, 0), 1);
                p.getWorld().playSound(center, Sound.ENTITY_GENERIC_EXPLODE, .7f, 1.5f);
            }
            actionBar(p, Component.text("Топор: целей " + candidates + ", попаданий " + hits
                + "; стан " + settings.axeStun() / 20.0 + " с", NamedTextColor.RED));
        } else if (tick - s.axeStart > 200) {
            // A cancelled velocity or a fall into the void must not grant permanent fall protection.
            s.axeStart = -1;
            s.stunUntil = tick + settings.axeStun();
            s.cooldown(Style.SWORDMASTER).start("Топор", tick, s.stunUntil);
        }
    }

    private boolean sameEquipment(Player p, PlayerState s, boolean dual) {
        return StyleItems.sameWeapon(p.getInventory().getItemInMainHand(), s.mainSnapshot)
            && (!dual || StyleItems.sameWeapon(p.getInventory().getItemInOffHand(), s.offSnapshot));
    }

    private double launchVelocity(LivingEntity entity, double height) {
        double gravity = entity.getGravity();
        double drag = entity.getAirDrag();
        // Gravity/drag for normal living entities. Special environments can change the actual apex.
        if (gravity <= 0 || drag <= 0 || drag > 1) { gravity = .08; drag = .98; }
        return CombatRules.launchVelocity(height, gravity, drag);
    }

    private LivingEntity target(Player p) {
        AttributeInstance reachAttribute = p.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        double reach = reachAttribute == null ? 3 : reachAttribute.getValue();
        AttackRange range = p.getInventory().getItemInMainHand().getData(DataComponentTypes.ATTACK_RANGE);
        if (range != null) reach = range.maxReach();
        RayTraceResult ray = p.getWorld().rayTrace(p.getEyeLocation(), p.getEyeLocation().getDirection(),
            Math.max(.1, Math.min(reach, 16)), FluidCollisionMode.NEVER, true, .05,
            e -> e instanceof LivingEntity living && canHit(p, living));
        return ray != null && ray.getHitEntity() instanceof LivingEntity living ? living : null;
    }

    private boolean canHit(Player p, LivingEntity victim) {
        if (victim == p || !victim.isValid() || victim.isDead() || !victim.getWorld().equals(p.getWorld())) return false;
        if (victim instanceof Player other) {
            if (!p.getWorld().getPVP() || other.getGameMode() == GameMode.CREATIVE || other.getGameMode() == GameMode.SPECTATOR) return false;
            Team team = p.getScoreboard().getEntryTeam(p.getName());
            if (team != null && team.hasEntry(other.getName()) && !team.allowFriendlyFire()) return false;
        }
        return true;
    }

    private double fullDamage(Player p, LivingEntity victim, ItemStack weapon) {
        AttributeInstance attribute = p.getAttribute(Attribute.ATTACK_DAMAGE);
        double damage = attribute == null ? 1 : attackAttribute(p, attribute, weapon);
        int sharpness = weapon.getEnchantmentLevel(Enchantment.SHARPNESS);
        damage += sharpness > 0 ? .5 * sharpness + .5 : 0;
        if (tagged(victim, "sensitive_to_smite")) damage += 2.5 * weapon.getEnchantmentLevel(Enchantment.SMITE);
        if (tagged(victim, "sensitive_to_bane_of_arthropods")) damage += 2.5 * weapon.getEnchantmentLevel(Enchantment.BANE_OF_ARTHROPODS);
        return Math.max(0, damage);
    }

    private double attackAttribute(Player p, AttributeInstance attribute, ItemStack weapon) {
        if (weapon == p.getInventory().getItemInMainHand() || weapon.equals(p.getInventory().getItemInMainHand())) return attribute.getValue();
        // Re-evaluate the attack attribute with the second sword in the main-hand role.
        // This retains Strength/Weakness and equipment bonuses, without swapping the player's inventory.
        Map<NamespacedKey, AttributeModifier> modifiers = new HashMap<>();
        for (AttributeModifier modifier : attribute.getModifiers()) modifiers.put(modifier.getKey(), modifier);
        var current = p.getInventory().getItemInMainHand().getData(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (current != null) for (var entry : current.modifiers()) {
            if (entry.attribute().equals(Attribute.ATTACK_DAMAGE) && entry.modifier().getSlotGroup().test(EquipmentSlot.HAND)) modifiers.remove(entry.modifier().getKey());
        }
        var replacement = weapon.getData(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (replacement != null) for (var entry : replacement.modifiers()) {
            if (entry.attribute().equals(Attribute.ATTACK_DAMAGE) && entry.modifier().getSlotGroup().test(EquipmentSlot.HAND)) modifiers.put(entry.modifier().getKey(), entry.modifier());
        }
        double base = attribute.getBaseValue();
        for (AttributeModifier modifier : modifiers.values()) if (modifier.getOperation() == AttributeModifier.Operation.ADD_NUMBER) base += modifier.getAmount();
        double value = base;
        for (AttributeModifier modifier : modifiers.values()) if (modifier.getOperation() == AttributeModifier.Operation.ADD_SCALAR) value += base * modifier.getAmount();
        for (AttributeModifier modifier : modifiers.values()) if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_SCALAR_1) value *= 1 + modifier.getAmount();
        return Math.max(0, value);
    }

    private boolean tagged(LivingEntity victim, String tagName) {
        Tag<EntityType> tag = Bukkit.getTag(Tag.REGISTRY_ENTITY_TYPES, NamespacedKey.minecraft(tagName), EntityType.class);
        return tag != null && tag.isTagged(victim.getType());
    }

    private boolean strike(Player p, LivingEntity victim, ItemStack weapon, double multiplier) {
        return strike(p, victim, weapon, multiplier, false);
    }

    private boolean strike(Player p, LivingEntity victim, ItemStack weapon, double multiplier, boolean bypassHurtCooldown) {
        if (!canHit(p, victim)) return false;
        PendingHit previous = pendingHit;
        PendingHit hit = new PendingHit(p, victim);
        pendingHit = hit;
        int previousImmunity = victim.getNoDamageTicks();
        double previousDamage = victim.getLastDamage();
        try {
            // Combo strikes and a single axe impact deal their full configured hit. Normal attacks
            // and the sword launcher retain vanilla hurt cooldown; protection events remain active.
            if (bypassHurtCooldown) victim.setNoDamageTicks(0);
            victim.damage(fullDamage(p, victim, weapon) * multiplier, DamageSource.builder(DamageType.PLAYER_ATTACK)
                .withCausingEntity(p).withDirectEntity(p).build());
        } finally {
            if (bypassHurtCooldown && !hit.landed) {
                victim.setNoDamageTicks(previousImmunity);
                victim.setLastDamage(previousDamage);
            }
            pendingHit = previous;
        }
        return hit.landed;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void recordHit(EntityDamageByEntityEvent e) {
        if (pendingHit != null && pendingHit.victim.equals(e.getEntity().getUniqueId())
            && pendingHit.attacker.equals(e.getDamager().getUniqueId())) {
            pendingHit.landed = !e.isCancelled() && e.getDamage() > 0;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (releaseDamage.isSelfCost(e)) return;
        PlayerState s = state(p);
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && (s.axeStart >= 0 || tick < s.fallSafeUntil)) {
            e.setCancelled(true);
            return;
        }
        if ((s.dashStart >= 0 && CombatRules.dashInvulnerable(tick, s.dashStart, settings.dashDuration()))
            || s.perfectReleaseInvulnerable(tick)) {
            e.setCancelled(true);
            s.suppressKnockbackUntil = tick;
            return;
        }
        if (s.style != Style.ROYALGUARD || !s.guardHeld) return;
        double multiplier = CombatRules.guardMultiplier((int) (tick - s.guardStart), true,
            settings.guardPrepare(), settings.guardPerfectUntil(), settings.guardDamage());
        if (multiplier == 0) {
            e.setCancelled(true);
            s.suppressKnockbackUntil = tick;
            if (e.getDamage() > 0) {
                s.releaseCharge = Math.min(4, s.releaseCharge + 1);
                p.getPersistentDataContainer().set(releaseChargeKey, PersistentDataType.INTEGER, s.releaseCharge);
                s.releaseBlockedUntil = tick + settings.release().parryLock();
            }
            guardParticles(p, true);
            p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ANVIL_LAND, .35f, 1.8f);
            actionBar(p, Component.text("ROYAL GUARD!", NamedTextColor.GOLD));
        } else if (multiplier < 1) {
            scaleDamage(e, multiplier);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void releaseWindow(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p) || releaseDamage.isSelfCost(event) || event.getFinalDamage() <= 0) return;
        Entity attacker = event.getDamageSource().getCausingEntity();
        if (attacker instanceof LivingEntity && attacker != p) state(p).lastHostileHitNanos = releaseClock.getAsLong();
    }

    @SuppressWarnings("deprecation")
    static void scaleDamage(EntityDamageEvent event, double multiplier) {
        // Scaling raw damage alone changes armor effectiveness. On this pinned Paper version,
        // scale the complete breakdown to make final damage exactly 50%, including armor/resistance.
        var original = new EnumMap<EntityDamageEvent.DamageModifier, Double>(EntityDamageEvent.DamageModifier.class);
        for (var modifier : EntityDamageEvent.DamageModifier.values()) {
            if (event.isApplicable(modifier)) original.put(modifier, event.getDamage(modifier));
        }
        for (var entry : original.entrySet()) event.setDamage(entry.getKey(), entry.getValue() * multiplier);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void knockback(EntityKnockbackEvent e) {
        if (e.getEntity() instanceof Player p) {
            PlayerState s = state(p);
            if (s.frozen(tick) || s.dashStart >= 0 || s.perfectReleaseInvulnerable(tick)
                || tick <= s.suppressKnockbackUntil) e.setCancelled(true);
        }
    }

    private void guardParticles(Player p, boolean perfect) {
        Location origin = p.getLocation().add(0, 1, 0);
        for (int i = 0; i < 12; i++) {
            double a = 2 * Math.PI * i / 12 + tick * .12;
            p.getWorld().spawnParticle(perfect ? Particle.TOTEM_OF_UNDYING : Particle.ENCHANT,
                origin.clone().add(Math.cos(a) * .8, Math.sin(a * 2) * .35, Math.sin(a) * .8), 1, 0, .02, 0, 0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        Player p = e.getPlayer();
        PlayerState s = state(p);
        boolean empty = p.getInventory().getItemInMainHand().isEmpty();
        if (s.style == Style.OFF || (!items.supported(p.getInventory().getItemInMainHand())
            && !(empty && emptyHandStyle(s.style) && settings.emptyHandEnabled()))) return;
        if (e.getAction() == Action.RIGHT_CLICK_AIR && EntityInteractionPriority.aimedAt(p, emptyHandInput::isSensor)) {
            // A native entity interaction can be followed by a use-item packet. Do not let
            // that fallback spend a cooldown or raise a prepared Royalguard weapon.
            emptyHandInput.remove(p);
            e.setUseItemInHand(Event.Result.DENY);
            return;
        }
        if (teleportGesture(p, s)) {
            // Shift+RMB is the explicit teleport command. Ordinary RMB still gives functional
            // blocks priority. Never override an interaction denied by another plugin.
            if ((e.getAction() == Action.RIGHT_CLICK_BLOCK && e.useInteractedBlock() == Event.Result.DENY)
                || e.useItemInHand() == Event.Result.DENY) return;
            e.setUseInteractedBlock(Event.Result.DENY);
            e.setUseItemInHand(Event.Result.DENY);
            teleportTrickster(p, s);
            return;
        }
        if (BlockInteractionPriority.functional(e.getClickedBlock())
            || (e.getAction() == Action.RIGHT_CLICK_AIR && BlockInteractionPriority.aimedAt(p))) {
            // Leave block permissions (including protection-plugin DENY) untouched. Suppress
            // the item's native hold action too, so a prepared Royalguard sword cannot raise.
            emptyHandInput.remove(p);
            e.setUseItemInHand(Event.Result.DENY);
            return;
        }
        // Respect protection plugins that explicitly deny a clicked block interaction.
        if (!empty && e.getAction() == Action.RIGHT_CLICK_BLOCK && e.useItemInHand() == Event.Result.DENY) return;
        e.setUseInteractedBlock(Event.Result.DENY);
        if (empty) {
            emptyHandPress(p);
            e.setUseItemInHand(Event.Result.DENY);
            return;
        }
        boolean activated = s.guardHeld || activate(p);
        // Only Royalguard needs native item use. Otherwise using a sword masks its swing animation.
        e.setUseItemInHand(activated && s.style == Style.ROYALGUARD ? Event.Result.ALLOW : Event.Result.DENY);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interactEntity(PlayerInteractEntityEvent e) {
        if (emptyHandInput.isSensor(e.getRightClicked())) {
            e.setCancelled(true);
            if (e.getHand() == EquipmentSlot.HAND && emptyHandInput.owns(e.getPlayer(), e.getRightClicked())) emptyHandPress(e.getPlayer());
            return;
        }
        if (e.getHand() != EquipmentSlot.HAND || state(e.getPlayer()).style == Style.OFF) return;
        if (EntityInteractionPriority.functional(e.getPlayer(), e.getRightClicked())) {
            emptyHandInput.remove(e.getPlayer());
            return;
        }
        // A secondary-hand feed/tool interaction must not be swallowed by a main-hand
        // ability that cannot start with that offhand item equipped anyway.
        if (!offhandAllowed(e.getPlayer(), state(e.getPlayer()).style)) return;
        ItemStack main = e.getPlayer().getInventory().getItemInMainHand();
        if (teleportGesture(e.getPlayer(), state(e.getPlayer()))
            && (items.supported(main) || (main.isEmpty() && settings.emptyHandEnabled()))) {
            e.setCancelled(true);
            teleportTrickster(e.getPlayer(), state(e.getPlayer()));
            return;
        }
        if (e.getPlayer().getInventory().getItemInMainHand().isEmpty()) {
            if (emptyHandStyle(state(e.getPlayer()).style) && settings.emptyHandEnabled()) {
                e.setCancelled(true);
                emptyHandPress(e.getPlayer());
            }
            return;
        }
        if (!items.supported(e.getPlayer().getInventory().getItemInMainHand())) return;
        // Non-functional combat targets still accept RMB abilities.
        e.setCancelled(true);
        activate(e.getPlayer());
        // The subsequent native use-item packet starts holding. activate() is idempotent while busy.
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void interactAtEntity(PlayerInteractAtEntityEvent e) { interactEntity(e); }

    private boolean emptyHandStyle(Style style) { return style == Style.ROYALGUARD || style == Style.TRICKSTER; }

    private void emptyHandPress(Player p) {
        PlayerState s = state(p);
        if (!settings.emptyHandEnabled() || !emptyHandStyle(s.style) || !p.getInventory().getItemInMainHand().isEmpty()) return;
        if (EntityInteractionPriority.aimedAt(p, emptyHandInput::isSensor)) { emptyHandInput.remove(p); return; }
        if (teleportGesture(p, s)) { teleportTrickster(p, s); return; }
        // A fast camera turn can hit the previous tick's private sensor. Recheck the actual
        // block aim before updating the heartbeat or spending an ability cooldown.
        if (BlockInteractionPriority.aimedAt(p)) { emptyHandInput.remove(p); return; }
        boolean newPress = tick >= s.emptyHandUntil;
        s.emptyHandUntil = tick + settings.emptyHandReleaseGrace();
        if (newPress) activate(p);
    }

    @EventHandler public void release(PlayerStopUsingItemEvent e) { endGuard(e.getPlayer(), state(e.getPlayer())); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void jump(PlayerJumpEvent e) {
        if (state(e.getPlayer()).frozen(tick)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void attack(PrePlayerAttackEntityEvent e) {
        if (emptyHandInput.isSensor(e.getAttacked())) {
            e.setCancelled(true);
            // Handle the one-tick race when aim changes before the private sensor is removed.
            if (emptyHandInput.owns(e.getPlayer(), e.getAttacked()) && !state(e.getPlayer()).busy(tick)) {
                LivingEntity behind = target(e.getPlayer());
                if (behind != null) e.getPlayer().attack(behind);
            }
            return;
        }
        if (state(e.getPlayer()).busy(tick)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void glide(EntityToggleGlideEvent e) {
        if (e.getEntity() instanceof Player p && e.isGliding() && state(p).busy(tick)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) {
        PlayerState s = state(e.getPlayer());
        teleportOutline.remove(e.getPlayer());
        s.release = null;
        if (s.guardHeld) endGuard(e.getPlayer(), s);
        endCombo(e.getPlayer(), s);
        if (s.axeStart >= 0) s.cooldown(Style.SWORDMASTER).start("Топор", tick, Math.max(tick, s.swordReady));
        s.dashStart = s.axeStart = -1;
        // Cooldowns and stun survive a teleport; it cannot finish an axe slam remotely.
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void held(PlayerItemHeldEvent e) {
        if (state(e.getPlayer()).equipmentLocked(tick)) e.setCancelled(true);
        else { e.getPlayer().clearActiveItem(); items.restoreInventory(e.getPlayer()); }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void swap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if (getConfig().getBoolean("style-hotkey.enabled", true) && p.hasPermission("dmcstyles.use")) {
            e.setCancelled(true);
            selectStyle(p, state(p).style.next());
            return;
        }
        if (state(e.getPlayer()).equipmentLocked(tick)) e.setCancelled(true);
        else { items.restore(e.getMainHandItem()); items.restore(e.getOffHandItem()); }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void drop(PlayerDropItemEvent e) {
        if (state(e.getPlayer()).equipmentLocked(tick)) e.setCancelled(true);
        else items.restore(e.getItemDrop().getItemStack());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void inventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (state(p).equipmentLocked(tick)) e.setCancelled(true);
        else { items.restoreInventory(p); items.restore(e.getCurrentItem()); items.restore(e.getCursor()); }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void inventoryDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (state(p).equipmentLocked(tick)) e.setCancelled(true);
        else { items.restoreInventory(p); items.restore(e.getOldCursor()); }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void inventoryMove(InventoryMoveItemEvent e) { items.restore(e.getItem()); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent e) { items.restore(e.getItem().getItemStack()); }

    @EventHandler public void join(PlayerJoinEvent e) {
        items.restoreInventory(e.getPlayer());
        restoreComboGravity(e.getPlayer());
        comboHover.restore(e.getPlayer());
        movementLock.update(e.getPlayer(), false);
        state(e.getPlayer());
    }
    @EventHandler public void quit(PlayerQuitEvent e) {
        clearOverlay(e.getPlayer(), state(e.getPlayer()));
        teleportOutline.remove(e.getPlayer());
        endCombo(e.getPlayer(), state(e.getPlayer()));
        emptyHandInput.remove(e.getPlayer());
        movementLock.update(e.getPlayer(), false);
        items.restoreInventory(e.getPlayer());
        states.remove(e.getPlayer().getUniqueId());
    }
    @EventHandler public void death(PlayerDeathEvent e) {
        clearOverlay(e.getPlayer(), state(e.getPlayer()));
        teleportOutline.remove(e.getPlayer());
        e.getPlayer().getPersistentDataContainer().remove(releaseChargeKey);
        endCombo(e.getPlayer(), state(e.getPlayer()));
        emptyHandInput.remove(e.getPlayer());
        movementLock.update(e.getPlayer(), false);
        for (ItemStack item : e.getDrops()) items.restore(item);
        items.restoreInventory(e.getPlayer());
        states.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void gameMode(PlayerGameModeChangeEvent e) {
        teleportOutline.remove(e.getPlayer());
        PlayerState s = state(e.getPlayer());
        s.release = null;
        if (s.hovering()) endCombo(e.getPlayer(), s);
    }

    private boolean selectStyle(Player p, Style selected) {
        if (p.isDead() || !p.hasPermission("dmcstyles.use")) return false;
        PlayerState s = state(p);
        if (s.busy(tick)) { message(p, "Сначала закончи активный приём или выход из блока."); return false; }
        p.clearActiveItem();
        items.restoreInventory(p);
        s.hudTransition.switchStyle(s.style, selected, s.releaseCharge, tick);
        s.style = selected;
        s.debugMessage = null;
        renderOverlay(p, s);
        p.getPersistentDataContainer().set(styleKey, PersistentDataType.STRING, selected.name());
        s.emptyHandUntil = 0;
        emptyHandInput.remove(p);
        teleportOutline.remove(p);
        items.synchronize(p, selected == Style.ROYALGUARD);
        message(p, Component.text("Стиль: " + selected.title, NamedTextColor.AQUA));
        return true;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("debug")) {
            if (!sender.hasPermission("dmcstyles.admin")) { message(sender, "Нет права dmcstyles.admin"); return true; }
            if (args.length != 2 || !(args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("off"))) {
                message(sender, "Использование: /style debug <on|off>");
                return true;
            }
            debug = args[1].equalsIgnoreCase("on");
            getConfig().set("debug", debug);
            saveConfig();
            if (!debug) clearDebugBars();
            message(sender, "DMCStyles debug: " + (debug ? "on" : "off"));
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("dmcstyles.admin")) { message(sender, "Нет права dmcstyles.admin"); return true; }
            if (states.values().stream().anyMatch(s -> s.busy(tick))) {
                message(sender, "Дождись окончания активных приёмов перед перезагрузкой конфига."); return true;
            }
            try {
                reloadConfig(); Settings next = Settings.load(getConfig()); settings = next;
                boolean previousDebug = debug;
                debug = getConfig().getBoolean("debug", false);
                if (previousDebug && !debug) clearDebugBars();
                message(sender, "DMCStyles: конфиг загружен.");
            }
            catch (IllegalArgumentException ex) { message(sender, "Конфиг отклонён: " + ex.getMessage()); getLogger().warning(ex.getMessage()); }
            return true;
        }
        if (!(sender instanceof Player p)) { message(sender, "Использование игроком: /style <royalguard|trickster|swordmaster|off>"); return true; }
        PlayerState s = state(p);
        if (args.length == 0 || args.length == 1 && args[0].equalsIgnoreCase("status")) {
            message(p, Component.text("Стиль: " + s.style.title + ". /style <royalguard|trickster|swordmaster|off>", NamedTextColor.AQUA));
            message(p, "Активация: ПКМ. Вторая рука пустая; для серии Swordmaster — второй меч.");
            message(p, "Trickster: Shift + ПКМ — телепорт по прицелу, до " + settings.teleport().range() + " блоков.");
            return true;
        }
        if (args.length != 1) { message(p, "Использование: /style <royalguard|trickster|swordmaster|off>"); return true; }
        Style selected = Style.parse(args[0]);
        if (selected == null) { message(p, "Неизвестный стиль"); return true; }
        selectStyle(p, selected);
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 2 && args[0].equalsIgnoreCase("debug") && sender.hasPermission("dmcstyles.admin")) {
            return List.of("on", "off").stream().filter(v -> v.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length != 1) return List.of();
        List<String> options = new ArrayList<>(List.of("royalguard", "trickster", "swordmaster", "off", "status"));
        if (sender.hasPermission("dmcstyles.admin")) { options.add("reload"); options.add("debug"); }
        return options.stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
}
