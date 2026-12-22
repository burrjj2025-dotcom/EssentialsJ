package me.jjonlinux.essentialsj;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.entity.Entity;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class EssentialsJ extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private final Map<UUID, UUID> teleportRequests = new ConcurrentHashMap<>(); // target -> requester
    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();
    private final Set<UUID> afkPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> manuallyAfk = ConcurrentHashMap.newKeySet();
    private final Map<String, BukkitTask> timerTasks = new HashMap<>();
    private final Set<Entity> hologramStands = ConcurrentHashMap.newKeySet();
    private NamespacedKey hologramLocationKey;
    private NamespacedKey hologramIdKey;
    private static final String PREFIX = "§8[§bEssentialsJ§8] §r";
    private static final List<String> TRIGGERS = List.of("timer=", "playerjoined-T", "playerjoined-E", "playerdied-T", "playerdied-E", "playerleft");

    @Override public void onEnable() {
        saveDefaultConfig();
        hologramLocationKey = new NamespacedKey(this, "hologram-location"); // legacy marker from earlier builds
        hologramIdKey = new NamespacedKey(this, "hologram-id");
        loadLoadedHolograms();
        registerCommands();
        Bukkit.getPluginManager().registerEvents(this, this);
        reloadAutoLogTimers();
        long interval = Math.max(20L, getConfig().getLong("AFK.check-interval-ticks", 100L));
        Bukkit.getScheduler().runTaskTimer(this, this::checkAfkPlayers, interval, interval);
        Bukkit.getScheduler().runTaskTimer(this, this::updateHologramFacing, 10L, 10L);
        for (Player player : Bukkit.getOnlinePlayers()) lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
        getLogger().info("EssentialsJ enabled.");
    }

    @Override public void onDisable() {
        timerTasks.values().forEach(BukkitTask::cancel);
        timerTasks.clear();
    }

    private void registerCommands() {
        String[] names = {"tpa", "tpaccept", "tpdeny", "spawn", "sethome", "delhome", "home", "reload-config", "bed", "hologram", "delhologram", "setautolog", "delautolog", "afk"};
        for (String name : names) {
            if (getCommand(name) != null) {
                getCommand(name).setExecutor(this);
                getCommand(name).setTabCompleter(this);
            } else getLogger().severe("Command /" + name + " is missing from plugin.yml");
        }
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if (cmd.equals("reload-config")) {
            if (!sender.hasPermission("essentialsj.reload")) return noPermission(sender);
            reloadConfig(); reloadAutoLogTimers();
            sender.sendMessage(PREFIX + "Configuration reloaded."); return true;
        }
        if (cmd.equals("tpa")) {
            if (!(sender instanceof Player p)) return playerOnly(sender);
            if (args.length != 1) { p.sendMessage(PREFIX + "Usage: /tpa <player>"); return true; }
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) { p.sendMessage(PREFIX + "That player isn't online."); return true; }
            if (target.equals(p)) { p.sendMessage(PREFIX + "You can't send a teleport request to yourself."); return true; }
            teleportRequests.put(target.getUniqueId(), p.getUniqueId());
            p.sendMessage(PREFIX + "Teleport request sent to " + target.getName() + ".");
            target.sendMessage(PREFIX + p.getName() + " wants to teleport to you. Use /tpaccept or /tpdeny.");
            Bukkit.getScheduler().runTaskLater(this, () -> teleportRequests.remove(target.getUniqueId(), p.getUniqueId()), 1200L);
            return true;
        }
        if (cmd.equals("tpaccept") || cmd.equals("tpdeny")) {
            if (!(sender instanceof Player p)) return playerOnly(sender);
            UUID requesterId = teleportRequests.remove(p.getUniqueId());
            if (requesterId == null) { p.sendMessage(PREFIX + "You don't have any pending teleport requests."); return true; }
            Player requester = Bukkit.getPlayer(requesterId);
            if (requester == null) { p.sendMessage(PREFIX + "That player is no longer online."); return true; }
            if (cmd.equals("tpdeny")) {
                p.sendMessage(PREFIX + "Teleport request denied."); requester.sendMessage(PREFIX + p.getName() + " denied your teleport request.");
            } else {
                requester.teleport(p.getLocation());
                p.sendMessage(PREFIX + "Accepted " + requester.getName() + "'s teleport request.");
                requester.sendMessage(PREFIX + "Teleported to " + p.getName() + ".");
            }
            return true;
        }
        if (cmd.equals("spawn")) {
            if (!(sender instanceof Player p)) return playerOnly(sender);
            p.teleport(p.getWorld().getSpawnLocation()); p.sendMessage(PREFIX + "Teleported to spawn."); return true;
        }
        if (cmd.equals("sethome")) {
            if (!(sender instanceof Player p)) return playerOnly(sender);
            if (args.length != 1) { p.sendMessage(PREFIX + "Usage: /sethome <name>"); return true; }
            ConfigurationSection homes = getConfig().getConfigurationSection("homes." + p.getUniqueId());
            int max = getConfig().getInt("homes.max-per-player", 10);
            int homeCount = homes == null ? 0 : homes.getKeys(false).size();
            if ((homes == null || !homes.contains(args[0])) && homeCount >= max) {
                p.sendMessage(PREFIX + "You have reached the home limit (" + max + ")."); return true;
            }
            getConfig().set("homes." + p.getUniqueId() + "." + args[0], p.getLocation()); saveConfig();
            p.sendMessage(PREFIX + "Home '" + args[0] + "' set."); return true;
        }
        if (cmd.equals("delhome")) {
            if (!(sender instanceof Player p)) return playerOnly(sender);
            if (args.length != 1) { p.sendMessage(PREFIX + "Usage: /delhome <name>"); return true; }
            String path = "homes." + p.getUniqueId() + "." + args[0];
            if (!getConfig().contains(path)) { p.sendMessage(PREFIX + "That home doesn't exist."); return true; }
            getConfig().set(path, null);
            saveConfig();
            p.sendMessage(PREFIX + "Home '" + args[0] + "' deleted.");
            return true;
        }
        if (cmd.equals("home")) {
            if (!(sender instanceof Player p)) return playerOnly(sender);
            if (args.length != 1) { p.sendMessage(PREFIX + "Usage: /home <name>"); return true; }
            Location loc = getConfig().getLocation("homes." + p.getUniqueId() + "." + args[0]);
            if (loc == null || loc.getWorld() == null) { p.sendMessage(PREFIX + "That home doesn't exist"); return true; }
            p.teleport(loc); p.sendMessage(PREFIX + "Teleported home."); return true;
        }
        if (cmd.equals("bed")) {
            if (!(sender instanceof Player p)) return playerOnly(sender);
            Location bed = p.getBedSpawnLocation();
            if (bed == null) { p.sendMessage(PREFIX + "You haven't slept in a bed yet"); return true; }
            p.teleport(bed); p.sendMessage(PREFIX + "Teleported to your bed."); return true;
        }
        if (cmd.equals("hologram")) return createHologram(sender, args);
        if (cmd.equals("delhologram")) return deleteHologram(sender, args);
        if (cmd.equals("setautolog")) return setAutoLog(sender, args);
        if (cmd.equals("delautolog")) return deleteAutoLog(sender, args);
        if (cmd.equals("afk")) {
            if (!(sender instanceof Player p)) return playerOnly(sender);
            toggleAfk(p); return true;
        }
        return false;
    }

    private boolean createHologram(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return playerOnly(sender);
        if (args.length < 4) {
            p.sendMessage(PREFIX + "Usage: /hologram <x> <y> <z> <line1>, <line2>, ...");
            return true;
        }
        try {
            int x = Integer.parseInt(args[0]);
            int y = Integer.parseInt(args[1]);
            int z = Integer.parseInt(args[2]);
            String text = String.join(" ", Arrays.copyOfRange(args, 3, args.length));
            List<String> lines = Arrays.stream(text.split(",", -1)).map(String::trim).collect(Collectors.toList());
            if (lines.stream().allMatch(String::isEmpty)) {
                p.sendMessage(PREFIX + "Enter at least one line of text.");
                return true;
            }
            Location base = new Location(p.getWorld(), x + 0.5, y, z + 0.5);
            String hologramId = UUID.randomUUID().toString();
            List<String> entityIds = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                String line = ChatColor.translateAlternateColorCodes('&', lines.get(i));
                Location lineLocation = base.clone().subtract(0.0, i * 0.25, 0.0);
                Entity hologramLine = spawnHologramLine(p.getWorld(), lineLocation, line, hologramId);
                hologramStands.add(hologramLine);
                entityIds.add(hologramLine.getUniqueId().toString());
            }
            List<Map<?, ?>> registry = readHologramRegistry();
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("id", hologramId);
            record.put("world", p.getWorld().getUID().toString());
            record.put("x", x);
            record.put("y", y);
            record.put("z", z);
            record.put("entities", entityIds);
            List<Map<?, ?>> updatedRegistry = new ArrayList<>(registry);
            updatedRegistry.add(record);
            getConfig().set("holograms.entries", updatedRegistry);
            saveConfig();
            getLogger().info("[Holograms] Created hologram " + hologramId + " at "
                    + hologramLocationValue(p.getWorld(), x, y, z) + " with " + lines.size() + " line(s).");
            p.sendMessage(PREFIX + "Hologram created with " + lines.size() + " line(s). ID: " + hologramId.substring(0, 8));
        } catch (NumberFormatException ex) {
            p.sendMessage(PREFIX + "Coordinates must be whole numbers (x y z).");
        }
        return true;
    }

    private boolean deleteHologram(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) return playerOnly(sender);
        if (args.length != 3) {
            p.sendMessage(PREFIX + "Usage: /delhologram <x> <y> <z>");
            return true;
        }
        try {
            int x = Integer.parseInt(args[0]);
            int y = Integer.parseInt(args[1]);
            int z = Integer.parseInt(args[2]);
            String expectedWorld = p.getWorld().getUID().toString();
            String expectedLocation = hologramLocationValue(p.getWorld(), x, y, z);
            List<Map<?, ?>> registry = readHologramRegistry();
            List<Map<?, ?>> remaining = new ArrayList<>();
            Set<String> matchingIds = new HashSet<>();
            for (Map<?, ?> record : registry) {
                boolean matches = expectedWorld.equals(String.valueOf(record.get("world")))
                        && numberEquals(record.get("x"), x)
                        && numberEquals(record.get("y"), y)
                        && numberEquals(record.get("z"), z);
                if (matches && record.get("id") != null) matchingIds.add(String.valueOf(record.get("id")));
                else remaining.add(record);
            }

            int removed = 0;
            // The registry identifies each hologram group; the entity's persistent data
            // identifies its lines even after a restart or chunk unload/reload.
            for (Entity entity : p.getWorld().getChunkAt(x >> 4, z >> 4).getEntities()) {
                String id = entity.getPersistentDataContainer().get(hologramIdKey, PersistentDataType.STRING);
                String legacyLocation = entity.getPersistentDataContainer().get(hologramLocationKey, PersistentDataType.STRING);
                if ((id != null && matchingIds.contains(id)) || expectedLocation.equals(legacyLocation)) {
                    hologramStands.remove(entity);
                    entity.remove();
                    removed++;
                }
            }

            // Compatibility fallback for holograms created by older EssentialsJ builds
            // before they were assigned persistent identifiers.
            if (removed == 0) {
                Location center = new Location(p.getWorld(), x + 0.5, y, z + 0.5);
                for (Entity entity : p.getWorld().getNearbyEntities(center, 1.25, 2.0, 1.25)) {
                    if (isLegacyEssentialsJHologram(entity)) {
                        hologramStands.remove(entity);
                        entity.remove();
                        removed++;
                    }
                }
            }

            if (removed == 0) {
                getLogger().warning("[Holograms] Delete requested at " + expectedLocation
                        + " but no tagged or recognizable legacy hologram entities were found. Registry groups matched: " + matchingIds.size() + ".");
                p.sendMessage(PREFIX + "No EssentialsJ hologram was found at those coordinates. Check that you are in the world where it was created.");
            } else {
                getConfig().set("holograms.entries", remaining);
                saveConfig();
                getLogger().info("[Holograms] Deleted " + removed + " entity line(s) at " + expectedLocation + ". Removed registry groups: " + matchingIds.size() + ".");
                p.sendMessage(PREFIX + "Hologram deleted (" + removed + " line(s)).");
            }
        } catch (NumberFormatException ex) {
            p.sendMessage(PREFIX + "Coordinates must be whole numbers (x y z).");
        }
        return true;
    }

    private boolean isLegacyEssentialsJHologram(Entity entity) {
        if (!(entity instanceof ArmorStand stand)) return false;
        return stand.isInvisible() && stand.isMarker() && stand.isCustomNameVisible()
                && stand.getCustomName() != null;
    }

    private boolean numberEquals(Object value, int expected) {
        if (value instanceof Number number) return number.intValue() == expected;
        try { return value != null && Integer.parseInt(String.valueOf(value)) == expected; }
        catch (NumberFormatException ignored) { return false; }
    }

    private List<Map<?, ?>> readHologramRegistry() {
        ConfigurationSection section = getConfig().getConfigurationSection("holograms");
        return section == null ? Collections.emptyList() : section.getMapList("entries");
    }

    private Entity spawnHologramLine(World world, Location location, String text, String hologramId) {
        // TextDisplay with FIXED billboard mode is available from 1.19.4 onward.
        // Reflection keeps the plugin loadable on the 1.17 API baseline.
        try {
            EntityType displayType = EntityType.valueOf("TEXT_DISPLAY");
            Entity entity = world.spawnEntity(location, displayType);
            Class<?> billboardClass = Class.forName("org.bukkit.entity.Display$Billboard");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object fixed = Enum.valueOf((Class<? extends Enum>) billboardClass.asSubclass(Enum.class), "FIXED");
            entity.getClass().getMethod("setText", String.class).invoke(entity, text);
            entity.getClass().getMethod("setBillboard", billboardClass).invoke(entity, fixed);
            Class<?> alignmentClass = Class.forName("org.bukkit.entity.TextDisplay$TextAlignment");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object centered = Enum.valueOf((Class<? extends Enum>) alignmentClass.asSubclass(Enum.class), "CENTER");
            entity.getClass().getMethod("setAlignment", alignmentClass).invoke(entity, centered);
            entity.getClass().getMethod("setSeeThrough", boolean.class).invoke(entity, true);
            entity.getClass().getMethod("setShadowed", boolean.class).invoke(entity, false);
            entity.getClass().getMethod("setDefaultBackground", boolean.class).invoke(entity, false);
            entity.setPersistent(true);
            entity.getPersistentDataContainer().set(hologramIdKey, PersistentDataType.STRING, hologramId);
            return entity;
        } catch (ReflectiveOperationException | IllegalArgumentException | LinkageError ex) {
            // Legacy fallback: armor-stand name labels remain compatible with 1.17-1.19.3.
            ArmorStand stand = world.spawn(location, ArmorStand.class, entity -> {
                entity.setVisible(false);
                entity.setInvisible(true);
                entity.setGravity(false);
                entity.setMarker(true);
                entity.setCustomName(text);
                entity.setCustomNameVisible(true);
                entity.setPersistent(true);
                entity.getPersistentDataContainer().set(hologramIdKey, PersistentDataType.STRING, hologramId);
            });
            return stand;
        }
    }

    private String hologramLocationValue(World world, int x, int y, int z) {
        return world.getUID() + ":" + x + ":" + y + ":" + z;
    }

    private void loadLoadedHolograms() {
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (entity.getPersistentDataContainer().has(hologramIdKey, PersistentDataType.STRING)
                        || entity.getPersistentDataContainer().has(hologramLocationKey, PersistentDataType.STRING)) {
                    hologramStands.add(entity);
                }
            }
        }
    }

    @EventHandler public void onChunkLoad(ChunkLoadEvent event) {
        for (Entity entity : event.getChunk().getEntities()) {
            if (entity.getPersistentDataContainer().has(hologramIdKey, PersistentDataType.STRING)
                    || entity.getPersistentDataContainer().has(hologramLocationKey, PersistentDataType.STRING)) {
                hologramStands.add(entity);
            }
        }
    }

    private void updateHologramFacing() {
        hologramStands.removeIf(stand -> !stand.isValid() || stand.isDead());
        for (Entity stand : hologramStands) {
            Player nearest = null;
            double nearestDistance = Double.MAX_VALUE;
            Location origin = stand.getLocation();
            for (Player player : origin.getWorld().getPlayers()) {
                double distance = player.getLocation().distanceSquared(origin);
                if (distance < nearestDistance) {
                    nearestDistance = distance;
                    nearest = player;
                }
            }
            if (nearest == null) continue;
            Location target = nearest.getLocation();
            double dx = target.getX() - origin.getX();
            double dz = target.getZ() - origin.getZ();
            if (Math.abs(dx) + Math.abs(dz) < 0.0001) continue;
            double dy = target.getY() - origin.getY();
            double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontalDistance));
            stand.setRotation(yaw, pitch);
        }
    }

    private boolean setAutoLog(CommandSender sender, String[] args) {
        if (!sender.hasPermission("essentialsj.setautolog")) return noPermission(sender);
        if (args.length < 2) { sender.sendMessage(PREFIX + "Usage: /setautolog <message> <trigger>"); return true; }
        String trigger = args[args.length - 1];
        String message = String.join(" ", Arrays.copyOfRange(args, 0, args.length - 1));
        if (message.isBlank()) { sender.sendMessage(PREFIX + "Enter a message before the trigger."); return true; }
        if (!isValidTrigger(trigger)) { sender.sendMessage(PREFIX + "Unknown trigger. Available: " + String.join(", ", TRIGGERS) + " (or timer=MM:SS)"); return true; }
        List<Map<?, ?>> entries = readAutoLogEntries();
        Map<String, String> entry = new LinkedHashMap<>();
        entry.put("message", message);
        entry.put("trigger", trigger);
        List<Map<?, ?>> updated = new ArrayList<>(entries);
        updated.add(entry);
        ConfigurationSection section = getConfig().getConfigurationSection("Auto Log");
        if (section == null) section = getConfig().createSection("Auto Log");
        section.set("entries", updated);
        saveConfig();
        reloadConfig();
        reloadAutoLogTimers();
        getLogger().info("[Auto Log] Saved entry for trigger '" + trigger + "'. Total entries: " + readAutoLogEntries().size());
        sender.sendMessage(PREFIX + "Auto Log entry added for '" + trigger + "'.");
        return true;
    }

    private boolean deleteAutoLog(CommandSender sender, String[] args) {
        if (!sender.hasPermission("essentialsj.setautolog")) return noPermission(sender);
        if (args.length < 2) {
            sender.sendMessage(PREFIX + "Usage: /delautolog <message> <trigger>");
            return true;
        }
        String trigger = args[args.length - 1].trim();
        String message = String.join(" ", Arrays.copyOfRange(args, 0, args.length - 1));
        List<Map<?, ?>> entries = readAutoLogEntries();
        List<Map<?, ?>> remaining = new ArrayList<>();
        int removed = 0;
        for (Map<?, ?> entry : entries) {
            String savedMessage = entry.get("message") == null ? "" : String.valueOf(entry.get("message"));
            String savedTrigger = entry.get("trigger") == null ? "" : String.valueOf(entry.get("trigger")).trim();
            if (savedMessage.equals(message) && savedTrigger.equalsIgnoreCase(trigger)) removed++;
            else remaining.add(entry);
        }
        if (removed == 0) {
            sender.sendMessage(PREFIX + "No Auto Log entry matched that message and trigger.");
            return true;
        }
        ConfigurationSection section = getConfig().getConfigurationSection("Auto Log");
        if (section == null) section = getConfig().createSection("Auto Log");
        section.set("entries", remaining);
        saveConfig();
        reloadConfig();
        reloadAutoLogTimers();
        sender.sendMessage(PREFIX + "Deleted " + removed + " matching Auto Log entr" + (removed == 1 ? "y" : "ies") + ".");
        getLogger().info("[Auto Log] Removed " + removed + " entry/entries for trigger '" + trigger + "'.");
        return true;
    }

    private boolean isValidTrigger(String trigger) {
        if (TRIGGERS.stream().anyMatch(t -> t.equalsIgnoreCase(trigger))) return true;
        if (!trigger.toLowerCase(Locale.ROOT).startsWith("timer=")) return false;
        String[] parts = trigger.substring(6).split(":", -1);
        if (parts.length != 2) return false;
        try { return Integer.parseInt(parts[0]) >= 0 && Integer.parseInt(parts[1]) >= 0 && Integer.parseInt(parts[1]) < 60 && (Integer.parseInt(parts[0]) + Integer.parseInt(parts[1])) > 0; }
        catch (NumberFormatException e) { return false; }
    }

    private List<Map<?, ?>> readAutoLogEntries() {
        ConfigurationSection section = getConfig().getConfigurationSection("Auto Log");
        if (section == null) return Collections.emptyList();
        return section.getMapList("entries");
    }

    private void reloadAutoLogTimers() {
        timerTasks.values().forEach(BukkitTask::cancel);
        timerTasks.clear();
        List<Map<?, ?>> entries = readAutoLogEntries();
        getLogger().info("[Auto Log] Loaded " + entries.size() + " configured entr" + (entries.size() == 1 ? "y" : "ies") + ".");
        for (Map<?, ?> entry : entries) {
            Object triggerValue = entry.get("trigger");
            Object messageValue = entry.get("message");
            if (triggerValue == null || messageValue == null) {
                getLogger().warning("[Auto Log] Ignoring malformed entry (requires message and trigger): " + entry);
                continue;
            }
            String trigger = String.valueOf(triggerValue).trim();
            String message = String.valueOf(messageValue);
            if (!trigger.toLowerCase(Locale.ROOT).startsWith("timer=")) continue;
            long seconds = parseTimer(trigger);
            if (seconds <= 0) {
                getLogger().warning("[Auto Log] Invalid timer trigger: " + trigger);
                continue;
            }
            long ticks = seconds * 20L;
            BukkitTask task = Bukkit.getScheduler().runTaskTimer(this, () -> {
                String formatted = formatMessage(message, null);
                Bukkit.broadcastMessage(formatted);
                getLogger().info("[Auto Log] Timer broadcast: " + ChatColor.stripColor(formatted));
            }, ticks, ticks);
            timerTasks.put(UUID.randomUUID().toString(), task);
        }
    }

    private long parseTimer(String trigger) {
        try { String[] p = trigger.substring(6).split(":"); return Long.parseLong(p[0]) * 60 + Long.parseLong(p[1]); }
        catch (Exception e) { return -1; }
    }

    private String formatMessage(String message, Player player) {
        String out = message.replace("${player.name}", player == null ? "" : player.getName());
        return ChatColor.translateAlternateColorCodes('&', out);
    }

    private void fireAutoLog(String trigger, Player player) {
        List<Map<?, ?>> entries = readAutoLogEntries();
        int matched = 0;
        for (Map<?, ?> entry : entries) {
            Object configuredTrigger = entry.get("trigger");
            Object configuredMessage = entry.get("message");
            if (configuredTrigger == null || configuredMessage == null) continue;
            if (!trigger.equalsIgnoreCase(String.valueOf(configuredTrigger).trim())) continue;
            matched++;
            String message = formatMessage(String.valueOf(configuredMessage), player);
            if (trigger.toUpperCase(Locale.ROOT).endsWith("-T")) {
                if (player != null) player.sendMessage(message);
                getLogger().info("[Auto Log] Private message for " + (player == null ? "unknown player" : player.getName()) + ": " + ChatColor.stripColor(message));
            } else {
                Bukkit.broadcastMessage(message);
                getLogger().info("[Auto Log] Broadcast for trigger '" + trigger + "': " + ChatColor.stripColor(message));
            }
        }
        getLogger().info("[Auto Log] Event '" + trigger + "' fired; matching entries: " + matched + ".");
    }

    private void checkAfkPlayers() {
        long now = System.currentTimeMillis();
        long threshold = Math.max(1L, getConfig().getLong("AFK.timeout-seconds", 300L)) * 1000L;
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (!afkPlayers.contains(id) && now - lastActivity.getOrDefault(id, now) >= threshold) setAfk(p, true, false);
        }
    }

    private void markActivity(Player p, boolean interaction) {
        UUID id = p.getUniqueId(); lastActivity.put(id, System.currentTimeMillis());
        if (afkPlayers.contains(id) && (!manuallyAfk.contains(id) || interaction)) setAfk(p, false, false);
    }

    private void toggleAfk(Player p) {
        if (afkPlayers.contains(p.getUniqueId())) setAfk(p, false, true);
        else setAfk(p, true, true);
    }

    private void setAfk(Player p, boolean afk, boolean manual) {
        UUID id = p.getUniqueId();
        if (afk) {
            if (!afkPlayers.add(id)) return;
            if (manual) manuallyAfk.add(id); else manuallyAfk.remove(id);
            Bukkit.broadcastMessage(ChatColor.YELLOW + p.getName() + " is now AFK");
        } else {
            if (!afkPlayers.remove(id)) return;
            manuallyAfk.remove(id);
            Bukkit.broadcastMessage(ChatColor.YELLOW + p.getName() + " is no longer AFK");
            lastActivity.put(id, System.currentTimeMillis());
        }
    }

    private boolean playerOnly(CommandSender sender) { sender.sendMessage(PREFIX + "This command can only be used by a player."); return true; }
    private boolean noPermission(CommandSender sender) { sender.sendMessage(PREFIX + "You don't have permission to use this command."); return true; }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if (cmd.equals("tpa") && args.length == 1) return match(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[0]);
        if (((cmd.equals("home") || cmd.equals("delhome")) && sender instanceof Player p) && args.length == 1) {
            ConfigurationSection section = getConfig().getConfigurationSection("homes." + p.getUniqueId());
            return match(section == null ? List.of() : new ArrayList<>(section.getKeys(false)), args[0]);
        }
        if ((cmd.equals("setautolog") || cmd.equals("delautolog")) && args.length >= 2) return match(TRIGGERS, args[args.length - 1]);
        if ((cmd.equals("hologram") || cmd.equals("delhologram")) && args.length >= 1 && args.length <= 3 && sender instanceof Player p) {
            Block target = p.getTargetBlockExact(100);
            if (target != null) {
                Location l = target.getLocation();
                String[] coords = {String.valueOf(l.getBlockX()), String.valueOf(l.getBlockY()), String.valueOf(l.getBlockZ())};
                return match(Collections.singletonList(coords[args.length - 1]), args[args.length - 1]);
            }
        }
        return Collections.emptyList();
    }
    private List<String> match(Collection<String> options, String input) {
        String lower = input.toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(lower)).sorted().toList();
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player player = e.getPlayer();
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
        double delaySeconds = Math.max(0.0, getConfig().getDouble("Auto Log.join-delay-seconds", 3.0));
        long delayTicks = Math.max(0L, Math.round(delaySeconds * 20.0));
        getLogger().info("[Auto Log] Scheduling join triggers for " + player.getName()
                + " after " + delaySeconds + " second(s).");
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!player.isOnline()) {
                getLogger().info("[Auto Log] Skipped delayed join triggers for " + player.getName() + " because they disconnected.");
                return;
            }
            fireAutoLog("playerjoined-E", player);
            fireAutoLog("playerjoined-T", player);
        }, delayTicks);
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) {
        fireAutoLog("playerleft", e.getPlayer());
        UUID id = e.getPlayer().getUniqueId(); lastActivity.remove(id); afkPlayers.remove(id); manuallyAfk.remove(id); teleportRequests.remove(id);
        teleportRequests.values().removeIf(id::equals);
    }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        fireAutoLog("playerdied-E", e.getEntity()); fireAutoLog("playerdied-T", e.getEntity());
    }
    @EventHandler public void onMove(PlayerMoveEvent e) {
        if (e.getTo() != null && (e.getFrom().getBlockX() != e.getTo().getBlockX() || e.getFrom().getBlockY() != e.getTo().getBlockY() || e.getFrom().getBlockZ() != e.getTo().getBlockZ())) markActivity(e.getPlayer(), false);
    }
    @EventHandler public void onInteract(PlayerInteractEvent e) { markActivity(e.getPlayer(), true); }
    @EventHandler public void onPlace(BlockPlaceEvent e) { markActivity(e.getPlayer(), true); }
    @EventHandler public void onAnimation(PlayerAnimationEvent e) { markActivity(e.getPlayer(), true); }
    @EventHandler public void onChat(AsyncPlayerChatEvent e) { Bukkit.getScheduler().runTask(this, () -> markActivity(e.getPlayer(), false)); }
    @EventHandler public void onCommand(PlayerCommandPreprocessEvent e) { markActivity(e.getPlayer(), false); }
}
