package bowling;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import org.joml.Matrix4f;

public final class Alley {
    public record Point(String world, double x, double y, double z) {}
    public record Player(UUID id, String name, Point point, double dx, double dz, boolean admin) {}
    public interface Model {
        void move(Point point, Matrix4f pose);
        void remove();
    }
    public interface World {
        Player player(UUID id);
        boolean loaded(String world);
        boolean nearby(Point point);
        Runnable control(Alley lane, Point point, String label);
        default void prepare(Point point) {}
        boolean clear(Point point);
        Model block(Point point, String material, Matrix4f pose);
        boolean valid(String material);
        
        void say(UUID id, String message, boolean action);
        void sound(UUID id, Point point, String key, float volume, float pitch);
        void teleport(UUID id, Point point, int fx, int fz);
    }

    record Area(String world, double y, double minX, double maxX, double minZ, double maxZ) {
        boolean overlaps(Area other) {
            return world.equals(other.world) && Math.abs(y - other.y) < 2 &&
                    minX < other.maxX && maxX > other.minX && minZ < other.maxZ && maxZ > other.minZ;
        }
    }

    private final World world;
    private final AlleyModels models;
    private java.util.function.Predicate<Area> available = area -> true;
    private final Path path;
    private final Properties config;
    private final Map<UUID, Integer> spins = new HashMap<>();
    private final Map<UUID, String> choices = new HashMap<>();
    private final Map<String, String> skins = new TreeMap<>();
    private final Set<UUID> lobby = new LinkedHashSet<>();
    private String id;
    private Point line, wait;
    private int fx, fz;
    private double head;
    private Game game;
    private Shot.Rack rack = new Shot.Rack();
    private Shot shot;
    private Runnable control;
    private final Map<UUID,Integer> lastPanelClick = new HashMap<>();
    private int previewCheck, clacks, nextClack;
    private Point clackPoint;
    private int clock, ready, charging = -1, settle;
    private final int limit, timeout;
    private final double speed, friction, min, max;

    public Alley(World world, Path path, Properties config) throws IOException {
        this.world = world;
        this.models = new AlleyModels(world);
        this.path = path;
        this.config = config;
        LaneFile.Layout layout = LaneFile.load(path);
        if (layout != null) {
            id = layout.id();
            line = layout.line();
            wait = layout.waitingPoint();
            fx = layout.fx();
            fz = layout.fz();
            head = layout.head();
        }
        limit = (int) value("players", 4, 1, 4);
        timeout = (int) value("seconds", 45, 5, 180) * 20;
        min = value("power-min", .46, .10, 1);
        max = value("power-max", 1, min, 1);
        speed = value("speed", .78, .25, 1.5);
        friction = value("friction", .996, .95, 1);
        for (String key : config.stringPropertyNames()) {
            if (!key.startsWith("skin.")) continue;
            String material = config.getProperty(key).trim();
            if (world.valid(material)) skins.put(key.substring(5), material);
        }
        if (skins.isEmpty()) skins.put("azul", "blue_concrete");
    }

    private double value(String key, double fallback, double low, double high) {
        try {
            double n = Double.parseDouble(config.getProperty(key, "" + fallback));
            return Double.isFinite(n) ? Math.clamp(n, low, high) : fallback;
        } catch (NumberFormatException ex) { return fallback; }
    }

    private void save() throws IOException {
        LaneFile.save(path, id == null ? null : new LaneFile.Layout(id, line, wait, fx, fz, head));
    }

    private Point at(double x, double y, double z) {
        return new Point(line.world(), line.x() + fz * x + fx * z,
                line.y() + y, line.z() - fx * x + fz * z);
    }

    private double across(Point p) { return (p.x() - line.x()) * fz - (p.z() - line.z()) * fx; }
    private double depth(Point p) { return (p.x() - line.x()) * fx + (p.z() - line.z()) * fz; }

    String id() { return id; }
    boolean joined(UUID player) { return lobby.contains(player); }
    void spacing(java.util.function.Predicate<Area> check) { available = check; }

    Area area() { return area(line, fx, fz, head); }

    private Area area(Point origin, int x, int z, double pinsAt) {
        double startX = origin.x() - 3.3 * x, endX = origin.x() + (pinsAt + 3.6) * x;
        double startZ = origin.z() - 3.3 * z, endZ = origin.z() + (pinsAt + 3.6) * z;
        return new Area(origin.world(), origin.y(), Math.min(startX,endX) - 2.8 * Math.abs(z),
                Math.max(startX,endX) + 2.8 * Math.abs(z), Math.min(startZ,endZ) - 2.8 * Math.abs(x),
                Math.max(startZ,endZ) + 2.8 * Math.abs(x));
    }

    boolean inArea(Point p) {
        if (line == null || !line.world().equals(p.world())) return false;
        boolean laneZone = Math.abs(p.y()-line.y()) <= 4 && Math.abs(across(p)) <= 3
                && depth(p) >= -7 && depth(p) <= head + 7;
        boolean waitZone = Math.abs(p.y()-wait.y()) <= 4
                && Math.hypot(p.x()-wait.x(),p.z()-wait.z()) <= 3.5;
        return laneZone || waitZone;
    }

    double distance(Point p) {
        if (line == null || !line.world().equals(p.world())) return Double.POSITIVE_INFINITY;
        double side = Math.max(0, Math.abs(across(p)) - 2.7);
        double along = depth(p);
        double end = Math.max(0, Math.max(-3 - along, along - head - 3));
        return side * side + end * end + (p.y()-line.y()) * (p.y()-line.y());
    }

    private void requireSpace(Area area) {
        if (!available.test(area)) throw new IllegalArgumentException("La pista se superpone con otra. Deja más espacio.");
    }

    void place(Player p, String name, boolean front) throws IOException {
        if (!p.admin()) throw new IllegalArgumentException("Requiere permiso de administración.");
        line = centered(p.point());
        direction(p);
        if (front) line = at(0,0,4);
        head = 17;
        wait = at(0,0,-3);
        requireSpace(area());
        if (front) validateFloor();
        id = name;
        try { save(); }
        catch (IOException ex) { id = null; throw ex; }
        preview(p);
    }

    private void direction(Player p) {
        if (Math.abs(p.dx()) > Math.abs(p.dz())) {
            fx = p.dx() < 0 ? -1 : 1;
            fz = 0;
        } else {
            fz = p.dz() < 0 ? -1 : 1;
            fx = 0;
        }
    }

    private Point centered(Point p) {
        return new Point(p.world(), Math.floor(p.x()) + .5, Math.round(p.y()), Math.floor(p.z()) + .5);
    }

    private void say(UUID p, String msg) { world.say(p, "[Bowling] " + msg, false); }
    private void sound(Point point, String key, float volume, float pitch) {
        for (UUID id : lobby) world.sound(id, point, "minecraft:" + key, volume, pitch);
    }

    private void broadcast(String msg) { for (UUID p : lobby) say(p, msg); }

    public void command(Player p, String[] args) {
        try { execute(p, args); }
        catch (IOException ex) { say(p.id(), "No se pudo guardar la pista. " + ex.getMessage()); }
        catch (IllegalArgumentException ex) { say(p.id(), ex.getMessage()); }
    }

    private void execute(Player p, String[] args) throws IOException {
        UUID player = p.id();
        String sub = args.length == 0 || args[0].isBlank() ? "help" : args[0].toLowerCase(Locale.ROOT);
        String name = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        if (sub.equals("help")) {
            say(player, "/bowling join <id> · start <id> · leave · skin [color] · efecto · roll");
            if (p.admin()) say(player, "/bowling create|remove|stop|setspawn|setlane|setpins <id>");
            return;
        }
        if (sub.equals("roll")) { input(p); return; }
        if (sub.equals("leave")) { leave(player); say(player, "Saliste de la pista."); return; }
        if (sub.equals("efecto")) {
            int spin = switch (name) {
                case "izquierda" -> 1;
                case "derecha" -> -1;
                case "recto" -> 0;
                default -> spins.getOrDefault(player, 0);
            };
            spins.put(player, spin);
            say(player, "Efecto: " + spinName(player) + " · /bowling efecto <izquierda|recto|derecha>");
            return;
        }
        if (sub.equals("skin")) {
            if (skins.containsKey(name)) choices.put(player, name);
            say(player, "Skin: " + skin(player) + " · /bowling skin <" + String.join("|", skins.keySet()) + ">");
            return;
        }
        boolean edit = Set.of("create", "remove", "stop", "setspawn", "setlane", "setpins").contains(sub);
        if (edit && !p.admin()) throw new IllegalArgumentException("Requiere permiso de administración.");
        if (sub.equals("create")) {
            if (id != null) throw new IllegalArgumentException("Ya existe la pista " + id + ".");
            if (!name.matches("[a-z0-9_-]{1,24}")) throw new IllegalArgumentException("Usa /bowling create <id>.");
            place(p, name, false);
            return;
        }
        if (id == null || !id.equals(name)) throw new IllegalArgumentException("Pista desconocida" +
                (id == null ? ". Crea una con /bowling create <id>." : ". ID: " + id));
        if (edit && game != null && !sub.equals("stop")) throw new IllegalArgumentException("Detén la partida primero.");
        switch (sub) {
            case "remove" -> { clear(); lobby.clear(); id = null; save(); say(player, "Pista eliminada."); }
            case "stop" -> { broadcast("Partida detenida."); clear(); say(player, "Puedes volver a iniciar la pista."); }
            case "setspawn" -> setSpawn(p);
            case "setlane" -> setLane(p);
            case "setpins" -> setPins(p);
            case "join" -> join(p);
            case "start" -> {
                if (!lobby.contains(player) && !p.admin()) throw new IllegalArgumentException("Únete primero.");
                start();
            }
            default -> say(player, "Usa /bowling help.");
        }
    }

    private void setSpawn(Player p) throws IOException {
        if (!p.point().world().equals(line.world()) || Math.abs(across(p.point())) > 12
                || Math.abs(depth(p.point())) > 12) {
            throw new IllegalArgumentException("Elige un punto a menos de 12 bloques de la salida, en la misma dimensión.");
        }
        wait = centered(p.point());
        save();
        say(p.id(), "Espera guardada.");
    }

    private void setLane(Player p) throws IOException {
        int oldX = fx, oldZ = fz;
        direction(p);
        try {
            requireSpace(area(centered(p.point()), fx, fz, 17));
        } catch (IllegalArgumentException ex) {
            fx = oldX;
            fz = oldZ;
            throw ex;
        }
        line = centered(p.point());
        head = 17;
        wait = at(0, 0, -3);
        save();
        clear();
        preview(p);
    }

    private void setPins(Player p) throws IOException {
        Point point = centered(p.point());
        double z = depth(point);
        if (!point.world().equals(line.world()) || Math.abs(across(point)) > .1 ||
                point.y() != line.y() || z < 9 || z > 26)
            throw new IllegalArgumentException("Párate en el centro, a 9–26 bloques de la línea y a la misma altura.");
        requireSpace(area(line, fx, fz, z));
        head = z;
        save();
        clear();
        preview(p);
    }

    private void join(Player p) {
        UUID player = p.id();
        if (lobby.contains(player)) {
            say(player, "Ya estás en " + id + ".");
            return;
        }
        if (game != null || lobby.size() >= limit) throw new IllegalArgumentException("Pista ocupada.");
        if (!world.loaded(line.world())) throw new IllegalArgumentException("Dimensión de la pista no disponible.");
        world.prepare(wait);
        if (!world.clear(wait) || !world.clear(new Point(wait.world(), wait.x(), wait.y() + 1, wait.z()))) {
            throw new IllegalArgumentException("El punto de espera necesita dos bloques libres de altura.");
        }
        lobby.add(player);
        world.teleport(player, wait, fx, fz);
        broadcast(p.name() + " se unió (" + lobby.size() + "/" + limit + ").");
    }

    private void start() {
        if (game != null || lobby.isEmpty()) throw new IllegalArgumentException("Ya se juega o faltan jugadores.");
        if (!world.loaded(line.world())) throw new IllegalArgumentException("Dimensión de la pista no disponible.");
        try {
            validateFloor();
            if (!models.hasFloor()) models.drawFloor(this::at, head, yaw());
            removeControl();
            game = new Game(lobby);
            resetRack();
            broadcast("10 frames · Pulsa agacharse dos veces: primero carga, luego lanza. Alternativa: /bowling roll.");
            turn(true);
        } catch (RuntimeException ex) {
            clear();
            throw ex;
        }
    }

    private void preview(Player creator) {
        try {
            validateFloor();
            showPreview();
            say(creator.id(), "Pista " + id + " guardada. Clic derecho en el panel para entrar.");
        } catch (IllegalArgumentException ex) {
            say(creator.id(), "Pista guardada. " + ex.getMessage());
        }
    }

    private void showPreview() {
        try {
            models.drawFloor(this::at, head, yaw());
            resetRack();
            Point button = at(2.18,.05,-2.45);
            models.drawControlPedestal(at(2.18,.04,-2.78), yaw());
            control = world.control(this, button, "BOWLING\nClic derecho · Entrar / Empezar");
        } catch (RuntimeException ex) {
            clear();
            throw ex;
        }
    }

    public void click(Player p) {
        if (id == null || control == null || game != null) return;
        Integer last = lastPanelClick.get(p.id());
        if (last != null && previewCheck - last < 6) return;
        lastPanelClick.put(p.id(), previewCheck);
        String action = lobby.contains(p.id()) ? "start" : "join";
        command(p, new String[]{action,id});
        if (action.equals("join") && lobby.contains(p.id())) {
            world.sound(p.id(), p.point(), "minecraft:block.wooden_button.click_on", .65f, 1.2f);
            say(p.id(), "Haz clic otra vez para empezar cuando estén listos.");
        }
    }

    private void removeControl() {
        if (control != null) control.run();
        control = null;
        lastPanelClick.clear();
    }

    private void refreshPreview() {
        if (id == null || game != null || ++previewCheck % 20 != 0) return;
        if (!world.loaded(line.world()) || !world.nearby(line)) {
            if (control != null) clear();
            return;
        }
        if (control == null) {
            try {
                validateFloor();
                showPreview();
            } catch (IllegalArgumentException ex) {
                // El propietario puede mover la pista o despejar el suelo antes de la siguiente comprobación.
            }
        }
    }

    private String spinName(UUID id) {
        return switch (spins.getOrDefault(id, 0)) {
            case 1 -> "Izquierda";
            case -1 -> "Derecha";
            default -> "Recto";
        };
    }

    private String skin(UUID id) { return choices.getOrDefault(id, skins.containsKey("azul") ? "azul" : skins.keySet().iterator().next()); }

    private void validateFloor() {
        for (int x : new int[]{-2,2}) for (int z = -3; z <= (int)head + 3; z++) world.prepare(at(x,0,z));
        for (int x = -2; x <= 2; x++) {
            for (int z = -3; z <= (int)head + 3; z++) {
                if (world.clear(at(x,-.1,z)) || !world.clear(at(x,.15,z)) || !world.clear(at(x,1.15,z))) {
                    throw new IllegalArgumentException("La pista necesita suelo plano y dos bloques libres de altura. Revisa el bloque lateral " + x + ", distancia " + z + ".");
                }
            }
        }
    }

    private float yaw() { return (float) Math.atan2(fx, fz); }

    private void resetRack() {
        models.clearPins();
        rack = new Shot.Rack();
        models.drawPins(this::at, head, yaw());
    }

    private Point ballPosition() { return at(shot.x, shot.gutter ? .25 : .29, shot.z); }

    private boolean wall(double x, double z) {
        for (double ox : new double[]{-.17, .17}) for (double oz : new double[]{-.17,.17})
            if (!world.clear(at(x + ox,.27,z + oz))) return true;
        return false;
    }

    public boolean accepts(Player p) {
        return game != null && game.canRoll(p.id()) && inZone(p);
    }

    private boolean inZone(Player p) {
        Point point = p.point();
        return point.world().equals(line.world()) && Math.abs(point.y() - line.y()) < .65 &&
                Math.abs(across(point)) <= 1.65 && depth(point) >= -3.15 && depth(point) < -.22;
    }

    public void input(Player p) {
        if (game == null || !game.canRoll(p.id())) { say(p.id(), "Espera tu turno."); return; }
        if (shot != null) return;
        if (!inZone(p)) { say(p.id(), "Colócate detrás de la línea roja."); return; }
        if (charging < 0) { charging = clock; return; }
        if (clock - charging < 4) return;
        double forward = p.dx() * fx + p.dz() * fz;
        if (forward < .05) { say(p.id(), "Mira hacia los pinos."); return; }
        double slope = (p.dx() * fz - p.dz() * fx) / forward;
        if (Math.abs(slope) > 1) { say(p.id(), "Apunta hacia el carril."); return; }
        double x = Math.clamp(across(p.point()) - depth(p.point()) * slope, -1.78, 1.78);
        double power = power();
        shot = new Shot(x, slope, speed * (min + (max - min) * power), friction, head, rack, power, spins.getOrDefault(p.id(), 0));
        try { models.spawnBall(ballPosition(), yaw(), shot.z, skins.get(skin(p.id()))); }
        catch (RuntimeException ex) { shot = null; charging = -1; say(p.id(), "No se pudo crear la bola."); return; }
        charging = -1;
        sound(ballPosition(), "entity.snowball.throw", .65f, .70f);
    }

    private double power() { return 1 - Math.abs((clock - charging) % 40 - 20) / 20.0; }

    public void tick() {
        refreshPreview();
        if (lobby.isEmpty()) return;
        if (game != null && !world.loaded(line.world())) {
            broadcast("La dimensión de la pista dejó de estar disponible.");
            clear();
            return;
        }
        for (UUID id : List.copyOf(lobby)) {
            Player player = world.player(id);
            if (player == null) disconnect(id);
            else if (!inArea(player.point())) {
                say(id, "Saliste de la zona de bowling.");
                disconnect(id);
            }
        }
        if (game == null) return;
        clock++;
        if (clacks > 0 && clock >= nextClack) { sound(clackPoint, "block.wood.hit", 1.65f, .83f + .10f * clacks); clacks--; nextClack = clock + 2; }
        if (shot != null) {
            if (!shot.done) {
                int before = rack.standing();
                boolean wasGutter = shot.gutter;
                shot.tick(rack, this::wall);
                int hit = before - rack.standing();
                if (hit > 0) {
                    sound(ballPosition(), hit == 1 ? "block.wood.hit" : "block.wood.break", 1.85f, hit == 1 ? 1.18f : .88f);
                    clackPoint = ballPosition();
                    clacks = Math.min(4, clacks + hit - 1);
                    nextClack = clock + 2;
                }
                else if (!wasGutter && shot.gutter) sound(ballPosition(), "block.note_block.bass", 1.55f, .62f);
                else if (!shot.done && clock % 7 == 0) sound(ballPosition(), "block.wood.step", .23f, .76f);
                models.moveBall(ballPosition(), yaw(), shot.z);
                models.updatePins(this::at, head, yaw(), rack);
            } else if (++settle >= 16) {
                int hit = shot.knocked(rack);
                removeBall();
                showScore(game.recordRoll(hit));
            }
        } else if (clock - ready >= timeout) {
            Game.ScoredRoll expired = game.timeExpired();
            broadcast("Tiempo agotado · tiro de " + expired.pins() + " pinos.");
            showScore(expired);
        }
        if (game != null && (charging >= 0 || clock % 4 == 0)) hud();
    }

    private void showScore(Game.ScoredRoll roll) {
        Game.Result result = roll.result();
        switch (result.label()) {
            case "STRIKE" -> sound(at(0,1,-1), "entity.player.levelup", .65f, 1.18f);
            case "SPARE" -> sound(at(0,1,-1), "block.note_block.chime", .8f, 1.32f);
            default -> { }
        }
        broadcast(playerName(roll.player()) + " · " + result.label() + " · " + roll.pins() + " derribados");
        broadcast(scores());
        if (game.current == null) { finish(); return; }
        if (result.rack()) resetRack();
        turn(result.next());
    }

    private void hud() {
        UUID current = game.current;
        Game.Card card = game.cards.get(current);
        String base = playerName(current) + " · Frame " + card.frame + "/10 · Tiro " + card.shot +
                " · " + rack.standing() + " de pie · " + card.score() + " pts";
        for (UUID p : lobby) {
            boolean active = current.equals(p);
            String action = shot != null ? " · " + (shot.gutter ? "Canal" : "Bola en pista")
                    : active ? charging < 0 ? " · Agáchate para cargar" :
                    " · Potencia " + "■".repeat((int)(power() * 10)) + " " + (int)(power() * 100) + "%" : "";
            world.say(p, base + action + (active ? " · " + spinName(p) : ""), true);
        }
    }

    private String playerName(UUID id) {
        Player p = world.player(id);
        return p == null ? "Jugador" : p.name();
    }

    private String scores() {
        StringJoiner text = new StringJoiner(" · ", "Puntuación: ", "");
        game.cards.forEach((player, card) -> text.add(playerName(player) + " " + card.score()));
        return text.toString();
    }

    private void finish() {
        if (!game.cards.isEmpty()) {
            int best = game.cards.values().stream().mapToInt(Game.Card::score).max().orElse(0);
            var winners = game.cards.entrySet().stream().filter(e -> e.getValue().score() == best)
                    .map(e -> playerName(e.getKey())).toList();
            String result = game.cards.size() == 1 ? "Partida completada" :
                    (winners.size() == 1 ? "Ganó " : "Empate: ") + String.join(", ", winners);
            broadcast(config.getProperty("finish-message", "Fin de partida") + " · " + result + " · " + best);
        }
        clear();
    }

    private void turn(boolean move) {
        ready = clock;
        charging = -1;
        settle = 0;
        if (move) {
            world.teleport(game.current, at(0,0,-2), fx, fz);
            broadcast("Turno de " + playerName(game.current));
        }
    }

    public void disconnect(UUID player) { leave(player); choices.remove(player); spins.remove(player); lastPanelClick.remove(player); }

    private void leave(UUID player) {
        if (!lobby.remove(player) || game == null) return;
        boolean current = game.canRoll(player);
        game.remove(player);
        if (game.current == null) { finish(); return; }
        if (current) {
            removeBall();
            resetRack();
            turn(true);
        }
    }

    private void removeBall() {
        clacks = 0;
        models.clearBall();
        shot = null;
    }

    public void clear() {
        removeControl();
        removeBall();
        models.clearPins();
        models.clearFloor();
        game = null;
        charging = -1;
    }
}
