package bowling;

public final class Shot {
    public static final double WIDTH = 2, RADIUS = .23;
    public static final double[] X = {0, -.42, .42, -.84, 0, .84, -1.26, -.42, .42, 1.26};
    public static final double[] Z = {0, .73, .73, 1.46, 1.46, 1.46, 2.19, 2.19, 2.19, 2.19};

    @FunctionalInterface public interface Wall { boolean blocks(double x, double z); }

    public static final class Rack {
        public final boolean[] down = new boolean[10];
        public final double[] angle = new double[10];

        public int standing() {
            int count = 0;
            for (boolean pin : down) if (!pin) count++;
            return count;
        }

        private int hit(double x, double z, double dx, double dz, double speed, double power, boolean freshRack) {
            int hits = 0;
            for (int i = 0; i < 10; i++) {
                if (down[i]) continue;
                if (Math.hypot(X[i] - x, Z[i] - z) > RADIUS + .19) continue;
                double offset = Math.abs(x - z * dx / dz);
                double pocket = Math.max(0, 1 - Math.abs(offset - .23) / .15);
                if (freshRack && power < .90) pocket *= .22;
                // El primer pino transfiere más energía cuando recibe un golpe inclinado en el bolsillo.
                double energy = i == 0 ? .56 + speed * (.65 + pocket * 1.2) : .55 + speed * .85;
                hits += cascade(i, dx, dz, Math.min(1.8, energy));
            }
            return hits;
        }

        private int cascade(int hit, double dx, double dz, double energy) {
            down[hit] = true;
            angle[hit] = Math.atan2(dx, dz);
            if (energy < .55) return 1;
            int hits = 1;
            for (int i = hit + 1; i < 10; i++) {
                if (down[i]) continue;
                double x = X[i] - X[hit], z = Z[i] - Z[hit];
                double distance = Math.hypot(x, z);
                if (distance <= .89 && (x * dx + z * dz) / distance > .47) {
                    hits += cascade(i, dx * .55 + x / distance * .45,
                            dz * .55 + z / distance * .45, energy * .69);
                }
            }
            return hits;
        }
    }

    public double x, z;
    private double speed;
    private final double dx, dz, friction, head, power;
    private final int spin;
    private final int before;
    private int ticks;
    public boolean done;
    public boolean gutter;

    public Shot(double x, double slope, double speed, double friction, double head, Rack rack, double power, int spin) {
        this.x = x;
        dz = 1 / Math.hypot(slope, 1);
        dx = slope * dz;
        this.speed = speed;
        this.friction = friction;
        this.head = head;
        this.power = power;
        this.spin = spin;
        before = rack.standing();
    }

    public int knocked(Rack rack) { return before - rack.standing(); }

    private double curveAt(double depth) {
        double progress = Math.clamp((depth / head - .45) / .55, 0, 1.12);
        return spin * .82 * progress * progress;
    }

    public void tick(Rack rack, Wall wall) {
        if (done) return;
        int steps = Math.max(1, (int) Math.ceil(speed / .065));
        for (int i = 0; i < steps; i++) {
            double step = speed / steps;

            double nextZ = z + (gutter ? 1 : dz) * step;
            double shift = gutter ? 0 : dx * step + curveAt(nextZ) - curveAt(z);
            double nextX = x + shift;
            double localDx = shift / step;
            if (nextZ > head + 3.1 || wall.blocks(nextX, nextZ)) {
                done = true;
                break;
            }
            if (!gutter && Math.abs(nextX) >= WIDTH - .10) {
                gutter = true;
                nextX = Math.copySign(WIDTH + .25, nextX);
                if (wall.blocks(nextX, nextZ)) {
                    done = true;
                    break;
                }
            }
            x = nextX;
            z = nextZ;
            if (!gutter && rack.hit(x, z - head, localDx, dz, speed, power, before == 10) > 0) speed *= .94;
        }
        speed *= friction;
        if (++ticks >= 260 || speed < .034) done = true;
    }
}
