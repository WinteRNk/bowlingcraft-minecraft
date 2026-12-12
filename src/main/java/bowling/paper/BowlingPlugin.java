package bowling.paper;

import bowling.Alley;
import bowling.Bowling;
import bowling.Alley.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.Properties;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.joml.Matrix4f;

public final class BowlingPlugin extends JavaPlugin implements Listener, Alley.World {
    private Bowling alley;
    private final java.util.Map<UUID,Alley> panels = new java.util.HashMap<>();

    @Override public void onEnable() {
        try {
            Path config = getDataFolder().toPath().resolve("bowling.properties");
            if (!Files.exists(config)) saveResource("bowling.properties", false);
            var settings = new Properties();
            try (var in = Files.newInputStream(config)) { settings.load(in); }
            alley = new Bowling(this, getDataFolder().toPath(), settings);
        } catch (IOException | IllegalArgumentException ex) {
            getLogger().log(java.util.logging.Level.SEVERE, "BowlingCraft no pudo cargar sus datos", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getCommand("bowling").setExecutor((sender, command, label, args) -> {
            if (sender instanceof org.bukkit.entity.Player p && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR)
                alley.command(convert(p), args);
            else sender.sendMessage("Ejecuta este comando con un jugador activo.");
            return true;
        });
        getCommand("bowling").setTabCompleter((sender, command, label, args) -> {
            if (args.length != 1) return java.util.List.of();
            var options = sender.hasPermission("bowling.admin")
                    ? java.util.List.of("modelo","quitar","skin","efecto","help")
                    : java.util.List.of("skin","efecto","help");
            return options.stream().filter(word -> word.startsWith(args[0].toLowerCase(java.util.Locale.ROOT))).toList();
        });
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, alley::tick, 1, 1);
    }

    @Override public void onDisable() {
        if (alley != null) alley.clear();
    }

    @EventHandler(ignoreCancelled = true) public void sneak(PlayerToggleSneakEvent event) {
        var p = event.getPlayer();
        if (!event.isSneaking() || p.isDead() || p.getGameMode() == GameMode.SPECTATOR) return;
        Player input = convert(p);
        alley.input(input);
    }

    @EventHandler public void quit(PlayerQuitEvent event) { alley.disconnect(event.getPlayer().getUniqueId()); }

    @EventHandler(ignoreCancelled = true) public void click(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        Alley lane = panels.get(event.getRightClicked().getUniqueId());
        if (lane == null || event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        event.setCancelled(true);
        var p = event.getPlayer();
        if (!p.isDead() && p.getGameMode() != GameMode.SPECTATOR) alley.click(lane,convert(p));
    }

    @Override public boolean nearby(Point point) {
        Location location = where(point);
        return location.getWorld().getPlayers().stream().anyMatch(p -> p.getLocation().distanceSquared(location) <= 32 * 32);
    }

    @Override public Runnable control(Alley lane, Point point, String label) {
        Location position = where(point);
        var w = position.getWorld();
        var text = w.spawn(position.clone().add(0,1.18,0), org.bukkit.entity.TextDisplay.class, e -> {
            e.text(Component.text(label));
            e.setBillboard(Display.Billboard.CENTER);
            e.setPersistent(false);
        });
        org.bukkit.entity.Interaction target;
        try {
            target = w.spawn(position, org.bukkit.entity.Interaction.class, e -> {
                e.setInteractionWidth(.84f);
                e.setInteractionHeight(1.12f);
                e.setPersistent(false);
            });
        } catch (RuntimeException ex) {
            text.remove();
            throw ex;
        }
        panels.put(target.getUniqueId(),lane);
        return () -> { text.remove(); target.remove(); panels.remove(target.getUniqueId()); };
    }

    private Player convert(org.bukkit.entity.Player p) {
        var loc = p.getLocation();
        var look = loc.getDirection();
        return new Player(p.getUniqueId(), p.getName(), new Point(loc.getWorld().getKey().asString(),
                loc.getX(),loc.getY(),loc.getZ()), look.getX(), look.getZ(), p.hasPermission("bowling.admin"));
    }

    @Override public Player player(UUID id) {
        var p = Bukkit.getPlayer(id);
        return p == null || !p.isOnline() || p.isDead() || p.getGameMode() == GameMode.SPECTATOR ? null : convert(p);
    }

    private org.bukkit.World level(String name) { return Bukkit.getWorld(NamespacedKey.fromString(name)); }
    @Override public boolean loaded(String name) { return level(name) != null; }

    private Location where(Point p) { return new Location(level(p.world()),p.x(),p.y(),p.z()); }

    @Override public void prepare(Point p) { where(p).getChunk(); }

    @Override public boolean clear(Point p) {
        var w = level(p.world());
        if (w == null) return false;
        var pos = where(p);
        return w.isChunkLoaded(pos.getBlockX() >> 4, pos.getBlockZ() >> 4) && pos.getBlock().isPassable();
    }

    @Override public boolean valid(String key) {
        Material mat = Material.matchMaterial(key);
        return mat != null && mat.isBlock() && mat.isSolid();
    }

    @Override public Model block(Point p, String material, Matrix4f pose) {
        var display = level(p.world()).spawn(where(p), BlockDisplay.class, e -> {
            e.setBlock(Material.matchMaterial(material).createBlockData());
            e.setPersistent(false);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setInterpolationDuration(4);
            e.setTeleportDuration(1);
            e.setTransformationMatrix(pose);
        });
        return new Model() {
            public void move(Point next, Matrix4f matrix) {
                if (!display.getLocation().equals(where(next))) display.teleport(where(next));
                display.setInterpolationDelay(0);
                display.setTransformationMatrix(matrix);
            }
            public void remove() { display.remove(); }
        };
    }

    @Override public void say(UUID id, String message, boolean action) {
        var p = Bukkit.getPlayer(id);
        if (p == null) return;
        if (action) p.sendActionBar(Component.text(message));
        else p.sendMessage(Component.text(message));
    }

    @Override public void sound(UUID id, Point point, String key, float volume, float pitch) {
        var p = Bukkit.getPlayer(id);
        var position = where(point);
        if (p != null && p.getWorld().equals(position.getWorld()))
            p.playSound(position, key, SoundCategory.PLAYERS, volume, pitch);
    }

    @Override public void teleport(UUID id, Point point, int fx, int fz) {
        var p = Bukkit.getPlayer(id);
        if (p == null) return;
        Location loc = where(point);
        loc.setYaw((float)Math.toDegrees(Math.atan2(-fx,fz)));
        p.teleport(loc);
    }
}






