package bowling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import bowling.Alley.Model;
import bowling.Alley.Point;
import bowling.Alley.World;
import org.joml.Matrix4f;

final class AlleyModels {
    @FunctionalInterface
    interface LaneCoordinates {
        Point at(double x, double y, double z);
    }

    private final World world;
    private final List<Model> floor = new ArrayList<>();
    private final List<Model> pins = new ArrayList<>();
    private final boolean[] shown = new boolean[10];
    private Model ball;

    AlleyModels(World world) {
        this.world = world;
    }

    boolean hasFloor() { return !floor.isEmpty(); }

    void drawFloor(LaneCoordinates coordinates, double head, float yaw) {
        double end = head + 3.3;
        box(floor, yaw, coordinates.at(0,.015,-1.6), "polished_deepslate", 5.3, .038, 3.2);
        for (int i = 0; i < 4; i++) {
            box(floor, yaw, coordinates.at(-1.5 + i,.015,0), i % 2 == 0 ? "smooth_sandstone" : "birch_planks", .997,.04,end);
        }
        box(floor, yaw, coordinates.at(0,.066,0), "red_concrete", 4,.017,.08);
        for (int side : new int[]{-1, 1}) {
            box(floor, yaw, coordinates.at(side * 2.25, .003, 0), "black_concrete", .49,.035,end);
            box(floor, yaw, coordinates.at(side * 2.56, .015, -3.2), "cyan_concrete", .13,.10,end + 3.2);
        }
        for (int i = -2; i <= 2; i++) box(floor, yaw, coordinates.at(i * .60,.065,4), "brown_concrete", .10,.013,.23);
        box(floor, yaw, coordinates.at(0,.003,end), "polished_deepslate", 5.3,.66,.22);
    }

    void drawControlPedestal(Point point, float yaw) {
        box(floor, yaw, point, "cyan_concrete", .66,.90,.66);
    }

    private void box(List<Model> models, float yaw, Point point, String material, double w, double h, double length) {
        models.add(world.block(point, material, new Matrix4f().rotateY(yaw).translate((float)-w / 2,0,0)
                .scale((float)w,(float)h,(float)length)));
    }

    void clearFloor() { removePieces(floor); }

    void clearPins() { removePieces(pins); }

    void drawPins(LaneCoordinates coordinates, double head, float yaw) {
        Arrays.fill(shown, false);
        for (int i = 0; i < 10; i++) {
            Point point = coordinates.at(Shot.X[i], 0, head + Shot.Z[i]);
            for (int part = 0; part < 5; part++) {
                pins.add(world.block(point, part == 3 ? "red_concrete" : "white_concrete", pin(yaw, false, 0, part)));
            }
        }
    }

    void updatePins(LaneCoordinates coordinates, double head, float yaw, Shot.Rack rack) {
        for (int i = 0; i < 10; i++) {
            if (!rack.down[i] || shown[i]) continue;
            shown[i] = true;
            Point point = coordinates.at(Shot.X[i], 0, head + Shot.Z[i]);
            for (int part = 0; part < 5; part++) {
                pins.get(i * 5 + part).move(point, pin(yaw, true, rack.angle[i], part));
            }
        }
    }

    private static Matrix4f pin(float yaw, boolean down, double angle, int part) {
        float[] sizes = {.31f, .37f, .25f, .20f, .25f};
        float[] y = {0, .07f, .29f, .47f, .56f};
        float[] height = {.07f, .22f, .18f, .09f, .14f};
        float size = sizes[part];
        return new Matrix4f().rotateY(yaw).translate(0,.07f,0).rotateY((float)angle)
                .rotateX(down ? 1.52f : 0).translate(-size / 2,y[part],-size / 2)
                .scale(size,height[part],size);
    }

    private static final float[] BALL_WIDTHS = {.52f, .82f, .97f, .97f, .82f, .52f};
    private static final int BALL_ARMS = 3;

    void spawnBall(Point position, float yaw, double depth, String material) {
        ball = createBall(position, ballPose(yaw, depth), material);
    }

    void moveBall(Point position, float yaw, double depth) {
        ball.move(position, ballPose(yaw, depth));
    }

    void clearBall() {
        if (ball != null) ball.remove();
        ball = null;
    }

    private static Matrix4f ballPose(float yaw, double depth) {
        return new Matrix4f().rotateY(yaw).rotateX((float) (depth / Shot.RADIUS)).scale(.49f);
    }

    private Model createBall(Point position, Matrix4f pose, String material) {
        List<Model> pieces = new ArrayList<>();
        try {
            for (int part = 0; part < BALL_WIDTHS.length * BALL_ARMS; part++) {
                pieces.add(world.block(position, material, ballPiece(pose, part)));
            }
        } catch (RuntimeException ex) {
            removePieces(pieces);
            throw ex;
        }
        return new Model() {
            public void move(Point point, Matrix4f pose) {
                for (int part = 0; part < pieces.size(); part++) {
                    pieces.get(part).move(point, ballPiece(pose, part));
                }
            }

            public void remove() { removePieces(pieces); }
        };
    }

    private static Matrix4f ballPiece(Matrix4f pose, int part) {
        int layer = part / BALL_ARMS;
        int widthBand = part % BALL_ARMS;
        float width = BALL_WIDTHS[layer];
        float band = width / BALL_ARMS;
        float depth = width * (widthBand == 1 ? 1f : .66f);
        float height = 1f / BALL_WIDTHS.length;
        return new Matrix4f(pose)
                .translate(-width / 2 + widthBand * band, -.5f + height * layer, -depth / 2)
                .scale(band, height, depth);
    }

    private static void removePieces(List<Model> pieces) {
        pieces.forEach(Model::remove);
        pieces.clear();
    }
}
