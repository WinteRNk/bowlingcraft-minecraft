package bowling;

import bowling.Alley.Player;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class Bowling {
    private final Alley.World world;
    private final Path root;
    private final Properties config;
    private final Map<String, Alley> lanes = new LinkedHashMap<>();
    private int next = 1;

    public Bowling(Alley.World world, Path root, Properties config) throws IOException {
        this.world = world;
        this.root = root;
        this.config = config;
        load(root.resolve("lane.properties"));
        Path directory = root.resolve("pistas");
        if (Files.isDirectory(directory)) {
            try (var files = Files.list(directory)) {
                for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".properties")).sorted().toList()) {
                    load(file);
                }
            }
        }
    }

    private Alley lane(Path path) throws IOException {
        Alley lane = new Alley(world, path, config);
        lane.spacing(area -> lanes.values().stream().noneMatch(other -> other != lane && other.area().overlaps(area)));
        return lane;
    }

    private void load(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return;
        Alley lane = lane(path);
        if (lane.id() != null) lanes.putIfAbsent(lane.id(), lane);
    }

    private Alley membership(Player p) {
        for (Alley lane : lanes.values()) {
            if (!lane.joined(p.id())) continue;
            if (lane.inArea(p.point())) return lane;
            lane.disconnect(p.id());
        }
        return null;
    }

    public void click(Alley lane, Player player) {
        Alley current = membership(player);
        if (current != null && current != lane) {
            tell(player, "Sal de tu pista actual para entrar a otra.");
            return;
        }
        lane.click(player);
    }

    public void input(Player p) {
        Alley lane = membership(p);
        if (lane != null && lane.accepts(p)) lane.input(p);
    }

    private Alley nearest(Player p) {
        Alley best = null;
        double bestDistance = 16;
        for (Alley candidate : lanes.values()) {
            double distance = candidate.distance(p.point());
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    public void command(Player p, String[] args) {
        String sub = args.length == 0 || args[0].isBlank() ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("help")) {
            tell(p, "Clic derecho en el panel azul para entrar y después para empezar. Sal caminando.");
            if (p.admin()) tell(p, "/bowling modelo · coloca una pista delante. /bowling quitar · retira la pista cercana.");
            return;
        }
        if (sub.equals("modelo") || sub.equals("create")) {
            try {
                if (!p.admin()) throw new IllegalArgumentException("Requiere permiso de administración.");
                boolean auto = sub.equals("modelo");
                if (!auto && (args.length < 2 || !args[1].matches("[a-zA-Z0-9_-]{1,24}")))
                    throw new IllegalArgumentException("Usa /bowling modelo para colocar una pista.");
                String name;
                if (auto) {
                    do { name = "pista-" + next++; } while (lanes.containsKey(name));
                } else {
                    name = args[1].toLowerCase(Locale.ROOT);
                    if (lanes.containsKey(name)) throw new IllegalArgumentException("Ya existe la pista " + name + ".");
                }
                Alley lane = lane(root.resolve("pistas").resolve(name + ".properties"));
                lane.place(p,name,auto);
                lanes.put(name,lane);
            } catch (IOException | IllegalArgumentException ex) { tell(p, ex.getMessage()); }
            return;
        }
        Alley current = membership(p);
        String supplied = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        boolean named = Set.of("join","start","stop","remove","setspawn","setlane","setpins").contains(sub);
        Alley lane = named && !supplied.isEmpty() ? lanes.get(supplied) : current != null ? current : nearest(p);
        if (lane == null) { tell(p, "Acércate a una pista y usa su panel azul."); return; }
        if (sub.equals("join") && current != null && current != lane) {
            tell(p, "Sal de tu pista actual para entrar a otra.");
            return;
        }
        if (sub.equals("quitar")) lane.command(p,new String[]{"remove",lane.id()});
        else if (named && supplied.isEmpty()) lane.command(p,new String[]{sub,lane.id()});
        else lane.command(p,args);
        if (lane.id() == null) lanes.values().remove(lane);
    }

    public void tick() { lanes.values().forEach(Alley::tick); }
    public void clear() { lanes.values().forEach(Alley::clear); }
    public void disconnect(UUID player) { lanes.values().forEach(lane -> lane.disconnect(player)); }
    private void tell(Player p, String message) { world.say(p.id(), "[Bowling] " + message, false); }
}
