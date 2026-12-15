package bowling;

import bowling.Alley.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.joml.Matrix4f;

public final class BowlingTest {
    private static int checks;

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        checks++;
        System.out.println("OK " + name);
    }

    public static void main(String[] args) throws IOException {
        scorecards();
        multiplayer();
        physics();
        runtime();
        multipleLanes();
        laneCommands();
        System.out.println("Verificaciones superadas: " + checks);
    }

    private static void scorecards() {
        var perfect = new Game.Card();
        for (int i = 0; i < 12; i++) perfect.roll(10);
        check(perfect.score() == 300 && perfect.frame == 11, "Partida perfecta: 300");
        var spare = new Game.Card();
        for (int i = 0; i < 20; i++) spare.roll(5);
        spare.roll(5);
        check(spare.score() == 150 && spare.frame == 11, "Diez spares: 150 y tiro de bonificación");
        var mixed = new Game.Card();
        for (int n : new int[]{10,7,3,9,0,10,0,8,8,2,0,6,10,10,10,8,1}) mixed.roll(n);
        check(mixed.score() == 167 && mixed.frame == 11, "Puntuación mixta: 167");
        var open = new Game.Card();
        for (int i = 0; i < 20; i++) open.roll(4);
        check(open.score() == 80 && open.frame == 11, "Diez frames abiertos: 80");
        var tenth = new Game.Card();
        for (int i = 0; i < 18; i++) tenth.roll(0);
        check(tenth.roll(10).rack() && !tenth.roll(7).rack() && tenth.standing == 3,
                "Décimo: strike repone, derribo parcial conserva lo restante");
        tenth.roll(3);
        check(tenth.score() == 20 && tenth.frame == 11, "Décimo: termina con tercer tiro");
        try {
            tenth.roll(0);
            throw new AssertionError("Aceptó un frame 11");
        } catch (IllegalArgumentException ex) { check(true, "Rechaza tiros tras la partida"); }
    }

    private static void multiplayer() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();
        var game = new Game(List.of(a,b,c,d));
        check(game.current.equals(a) && !game.canRoll(b), "Orden y validación de turno");
        try {
            game.roll(b, 10);
            throw new AssertionError("Aceptó tiro fuera de turno");
        } catch (IllegalStateException ex) { check(true, "Rechaza el tiro fuera de turno"); }
        game.roll(a, 5);
        check(game.current.equals(a) && game.cards.get(a).shot == 2, "El primer tiro parcial conserva turno");
        game.roll(a, 5);
        check(game.current.equals(b) && game.cards.get(a).frame == 2, "Spare avanza frame y jugador");
        game.remove(b);
        check(game.current.equals(c), "Abandono actual avanza al siguiente");
        game.remove(d);
        game.roll(c, 10);
        check(game.current.equals(a), "Strike avanza y omite jugador retirado");
        while (game.current != null) game.roll(game.current, 0);
        check(game.cards.values().stream().allMatch(card -> card.frame == 11), "Completa diez frames por jugador activo");
    }

    private static int roll(Shot shot, Shot.Rack rack, Shot.Wall wall) {
        for (int i = 0; i < 280 && !shot.done; i++) shot.tick(rack,wall);
        if (!shot.done) throw new AssertionError("Bola activa tras límite");
        return shot.knocked(rack);
    }

    private static void physics() {
        for (int spin : new int[]{-1,1}) {
            var curvedRack = new Shot.Rack();
            var curved = new Shot(-spin * .59,0,.78,.996,17,curvedRack,1,spin);
            check(roll(curved,curvedRack,(x,z) -> false) == 10 && Math.signum(curved.x) == spin,
                    "El efecto " + spin + " curva hacia un strike");
        }
        var partial = new Shot.Rack();
        var belowWindow = new Shot(.23,0,.70,.996,17,partial,.80,0);
        check(roll(belowWindow,partial,(x,z) -> false) < 10, "80% deja pinos aunque se acierte el bolsillo");
        var spare = new Shot(-.85,0,.60,.996,17,partial,.55,0);
        check(roll(spare,partial,(x,z) -> false) > 0, "El tiro recto recoge pinos en el segundo tiro");
        var rack = new Shot.Rack();
        var shot = new Shot(0,0,.75,.996,17,rack,1,0);
        check(roll(shot,rack,(x,z) -> false) < 10, "Un tiro potente al centro deja pinos");
        for (double side : new double[]{-.23,.23}) {
            rack = new Shot.Rack();
            shot = new Shot(side,0,.68,.996,17,rack,1,0);
            check(roll(shot,rack,(x,z) -> false) == 10, "Strike posible en el bolsillo " + side);
        }
        rack = new Shot.Rack();
        shot = new Shot(.23,0,.36,.996,17,rack,1,0);
        check(roll(shot,rack,(x,z) -> false) < 10, "Un tiro suave al bolsillo deja pinos");
        rack = new Shot.Rack();
        shot = new Shot(1.21,0,.78,.996,17,rack,1,0);
        int hits = roll(shot,rack,(x,z) -> false);
        check(hits > 0 && hits < 10, "Tiro lateral derriba solo parte del rack");
        int standing = rack.standing();
        var next = new Shot(1.21,0,.78,.996,17,rack,1,0);
        check(roll(next,rack,(x,z) -> false) == 0 && rack.standing() == standing, "Pinos caídos quedan fuera del siguiente tiro");
        rack = new Shot.Rack();
        shot = new Shot(0,.6,.8,.996,17,rack,1,0);
        check(roll(shot,rack,(x,z) -> false) == 0 && shot.gutter, "Canal lateral sin pinos derribados");
        shot = new Shot(0,0,1.5,1,17,rack,1,0);
        check(roll(shot,rack,(x,z) -> z >= 6) == 0 && shot.z < 6, "Alta velocidad no atraviesa pared");
        shot = new Shot(0,0,.09,.95,17,rack,1,0);
        check(roll(shot,rack,(x,z) -> false) == 0 && shot.z < 4, "Fricción detiene un tiro sin potencia");
    }

    private static final class FakeWorld implements World {
        boolean nearby;
        boolean panel;
        final Map<String,Alley> controls = new HashMap<>();
        public boolean nearby(Point point) { return nearby; }
        public Runnable control(Alley lane, Point point, String label) { panel = true; controls.put(lane.id(),lane); return () -> { controls.values().remove(lane); panel = !controls.isEmpty(); }; }
        final Map<UUID,Player> online = new HashMap<>();
        final List<String> messages = new ArrayList<>();
        final Set<String> sounds = new HashSet<>();
        final Map<String,Integer> models = new HashMap<>();
        public Player player(UUID id) { return online.get(id); }
        public boolean loaded(String world) { return world.equals("world"); }
        public boolean clear(Point p) { return p.y() >= 64; }
        public boolean valid(String material) { return material.endsWith("_concrete"); }
        int count(String key) { return models.getOrDefault(key,0); }
        public Model block(Point p, String key, Matrix4f pose) {
            models.merge(key,1,Integer::sum);
            return new Model() {
                boolean live = true;
                public void move(Point point, Matrix4f matrix) {
                    if (!live) throw new AssertionError("Modelo retirado");
                }
                public void remove() {
                    if (!live) throw new AssertionError("Doble eliminación");
                    live = false;
                    models.merge(key,-1,Integer::sum);
                }
            };
        }
        public void say(UUID id,String message,boolean action) { if (!action) messages.add(message); }
        public void sound(UUID id,Point point,String key,float volume,float pitch) { sounds.add(key); }
        public void teleport(UUID id,Point point,int fx,int fz) {
            Player old = online.get(id);
            online.put(id,new Player(id,old.name(),point,fx,fz,old.admin()));
        }
    }

    private static void runtime() throws IOException {
        var world = new FakeWorld();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        world.online.put(a,new Player(a,"Winter",new Point("world",.5,64,.5),0,1,true));
        world.online.put(b,new Player(b,"Invitada",new Point("world",.5,64,.5),0,1,false));
        Path file = Files.createTempDirectory("bowling-test-").resolve("lane.properties");
        var config = new Properties();
        config.setProperty("skin.azul","blue_concrete");
        config.setProperty("skin.morada","purple_concrete");
        var alley = new Alley(world,file,config);
        command(alley,world,a,"create","prueba");
        check(Files.exists(file), "Guarda la pista");
        check(world.panel && world.count("white_concrete") == 40, "Panel y diez pinos visibles al crear");
        alley.clear();
        alley = new Alley(world,file,config);
        world.nearby = true;
        tick(alley,20);
        check(world.panel, "La pista guardada reaparece al acercarse");
        command(alley,world,b,"remove","prueba");
        alley.click(world.player(a));
        check(world.messages.getLast().contains("Haz clic otra vez"), "Primer clic une al jugador");
        alley.click(world.player(a));
        check(!alley.accepts(world.player(a)), "Un clic duplicado no inicia la partida");
        command(alley,world,b,"join","prueba");
        tick(alley,6);
        alley.click(world.player(a));
        check(world.count("white_concrete") == 40, "Aparecen 10 pinos al iniciar");
        command(alley,world,b,"roll");
        check(world.count("blue_concrete") == 0, "El otro jugador no genera una bola");
        command(alley,world,a,"efecto","derecha");
        check(world.messages.getLast().contains("Efecto: Derecha"), "El comando confirma el efecto seleccionado");
        command(alley,world,a,"efecto","recto");
        command(alley,world,a,"skin","morada");
        aimAtPocket(world,a);
        command(alley,world,a,"roll");
        tick(alley,20);
        command(alley,world,a,"roll");
        command(alley,world,a,"roll");
        check(world.count("purple_concrete") == 18, "Skin seleccionada y una sola bola compuesta");
        tick(alley,100);
        check(world.count("purple_concrete") == 0 && world.count("white_concrete") == 40 &&
                world.messages.stream().anyMatch(m -> m.contains("STRIKE")), "Reporta strike y reinicia bola y rack");
        check(world.sounds.containsAll(Set.of("minecraft:entity.snowball.throw", "minecraft:block.wood.step",
                "minecraft:block.wood.break", "minecraft:block.wood.hit", "minecraft:entity.player.levelup")), "Sonidos de salida, rodaje, golpe y strike");
        alley.disconnect(b);
        check(alley.accepts(world.player(a)), "Desconexión cede el turno al jugador restante");
        command(alley,world,a,"stop","prueba");
        check(world.models.values().stream().allMatch(n -> n == 0), "Stop elimina todos los displays");
        command(alley,world,a,"start","prueba");
        for (int i = 0; i < 12; i++) {
            aimAtPocket(world,a);
            command(alley,world,a,"roll");
            tick(alley,20);
            command(alley,world,a,"roll");
            tick(alley,100);
        }
        check(world.messages.stream().anyMatch(m -> m.contains("Partida completada · 300")) &&
                world.count("purple_concrete") == 0 && world.panel && world.count("white_concrete") == 40, "Partida completa, sin bola y con vista previa repuesta");
        command(alley,world,a,"start","prueba");
        check(world.count("white_concrete") == 40, "Se puede volver a jugar sin reiniciar");
        alley.clear();
        check(world.models.values().stream().allMatch(n -> n == 0), "Cierre limpia todas las entidades");
        Files.delete(file);
        Files.delete(file.getParent());
    }

    private static void command(Alley alley, FakeWorld world, UUID id, String... words) {
        alley.command(world.player(id),words);
    }

    private static void multipleLanes() throws IOException {
        var world = new FakeWorld();
        var config = new Properties();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        Path root = Files.createTempDirectory("bowling-multiple-");
        position(world,a,.5,.5,true);
        position(world,b,8.5,.5,false);
        var legacy = new Alley(world,root.resolve("lane.properties"),config);
        legacy.place(world.player(a),"prueba",false);
        legacy.clear();
        var bowling = new Bowling(world,root,config);
        world.nearby = true;
        for (int i = 0; i < 20; i++) bowling.tick();
        check(world.controls.containsKey("prueba"), "Pista antigua se conserva");
        position(world,a,8.5,.5,true);
        bowling.command(world.player(a),new String[]{"modelo"});
        Alley first = world.controls.get("pista-1");
        check(first != null && first.inArea(new Point("world",8.5,64,1.5)), "Modelo automático coloca una pista delante");
        bowling.command(world.player(a),new String[]{"modelo"});
        check(world.controls.size() == 2 && world.messages.getLast().contains("superpone"), "Impide pistas superpuestas");
        position(world,a,16.5,.5,true);
        bowling.command(world.player(a),new String[]{"modelo"});
        Alley second = world.controls.values().stream().filter(lane -> lane != first && !lane.id().equals("prueba"))
                .findFirst().orElseThrow();
        bowling.click(second,world.player(a));
        bowling.click(first,world.player(b));
        for (int i = 0; i < 6; i++) bowling.tick();
        bowling.click(second,world.player(a));
        bowling.click(first,world.player(b));
        check(first.accepts(world.player(b)) && second.accepts(world.player(a)), "Dos partidas simultáneas por clic");
        position(world,b,30.5,.5,false);
        bowling.tick();
        check(!first.joined(b) && second.accepts(world.player(a)), "Al alejarse solo afecta a la pista propia");
        bowling.clear();
        bowling = new Bowling(world,root,config);
        for (int i = 0; i < 20; i++) bowling.tick();
        check(world.controls.size() == 3, "Las pistas múltiples se guardan y recargan");
        bowling.clear();
        try (var files = Files.walk(root)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
        }
    }

    private static void laneCommands() throws IOException {
        var world = new FakeWorld();
        UUID admin = UUID.randomUUID(), guest = UUID.randomUUID();
        Path root = Files.createTempDirectory("bowling-commands-");
        Path file = root.resolve("lane.properties");
        position(world, admin, .5, .5, true);
        position(world, guest, 12.5, 2.5, false);
        var alley = new Alley(world, file, new Properties());
        command(alley, world, admin, "create", "prueba");
        var initial = LaneFile.load(file);
        command(alley, world, guest, "setlane", "prueba");
        check(initial.equals(LaneFile.load(file)) && world.messages.getLast().contains("administración"),
                "Un invitado no puede mover la pista");
        position(world, admin, 12.5, 2.5, true);
        command(alley, world, admin, "setlane", "prueba");
        var moved = LaneFile.load(file);
        check(moved.line().equals(world.player(admin).point()) && moved.head() == 17, "Mover la pista guarda la línea");
        alley.spacing(area -> false);
        var areaBefore = alley.area();
        world.online.put(admin, new Player(admin, "Winter", new Point("world", 40.5, 64, 3.5), 1, 0, true));
        command(alley, world, admin, "setlane", "prueba");
        check(areaBefore.equals(alley.area()) && moved.equals(LaneFile.load(file)), "Superposición conserva pista y orientación");
        alley.spacing(area -> true);
        position(world, admin, 13.5, 22.5, true);
        command(alley, world, admin, "setpins", "prueba");
        check(moved.equals(LaneFile.load(file)) && world.messages.getLast().contains("centro"), "Pinos fuera del centro no cambian la pista");
        position(world, admin, 12.5, 22.5, true);
        command(alley, world, admin, "setpins", "prueba");
        check(LaneFile.load(file).head() == 20, "Se guarda la distancia de los pinos");
        position(world, admin, 12.5, -2.5, true);
        command(alley, world, admin, "setspawn", "prueba");
        var waiting = world.player(admin).point();
        check(waiting.equals(LaneFile.load(file).waitingPoint()), "Se guarda el punto de espera");
        command(alley, world, guest, "join", "prueba");
        check(alley.joined(guest) && waiting.equals(world.player(guest).point()), "Entrar usa el punto de espera guardado");
        command(alley, world, guest, "join", "prueba");
        check(world.messages.getLast().contains("Ya estás"), "Entrar dos veces no duplica a la persona");
        alley.clear();
        Files.delete(file);
        Files.delete(root);
    }

    private static void position(FakeWorld world, UUID player, double x, double z, boolean admin) {
        world.online.put(player,new Player(player,admin ? "Winter" : "Invitada",new Point("world",x,64,z),0,1,admin));
    }

    private static void aimAtPocket(FakeWorld world, UUID id) {
        Player p = world.player(id);
        world.online.put(id,new Player(id,p.name(),p.point(),.23 / 19,1,p.admin()));
    }

    private static void tick(Alley alley,int count) {
        for (int i = 0; i < count; i++) alley.tick();
    }
}
