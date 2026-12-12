package bowling;

import bowling.Alley.Point;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

final class LaneFile {
    record Layout(String id, Point line, Point waitingPoint, int fx, int fz, double head) {}

    private LaneFile() {}

    static Layout load(Path path) throws IOException {
        if (!Files.exists(path)) return null;
        Properties data = new Properties();
        try (var input = Files.newInputStream(path)) {
            data.load(input);
        }
        String id = data.getProperty("id");
        if (id == null) return null;
        return new Layout(id, readPoint(data, "line"), readPoint(data, "wait"),
                Integer.parseInt(data.getProperty("fx")), Integer.parseInt(data.getProperty("fz")),
                Double.parseDouble(data.getProperty("head")));
    }

    static void save(Path path, Layout layout) throws IOException {
        Properties data = new Properties();
        if (layout != null) {
            data.setProperty("id", layout.id());
            writePoint(data, "line", layout.line());
            writePoint(data, "wait", layout.waitingPoint());
            data.setProperty("fx", Integer.toString(layout.fx()));
            data.setProperty("fz", Integer.toString(layout.fz()));
            data.setProperty("head", Double.toString(layout.head()));
        }
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path temp = path.resolveSibling(path.getFileName() + ".tmp");
        try (var output = Files.newOutputStream(temp)) {
            data.store(output, "BowlingCraft");
        }
        try {
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Point readPoint(Properties data, String key) {
        return new Point(data.getProperty(key + ".world"),
                Double.parseDouble(data.getProperty(key + ".x")),
                Double.parseDouble(data.getProperty(key + ".y")),
                Double.parseDouble(data.getProperty(key + ".z")));
    }

    private static void writePoint(Properties data, String key, Point point) {
        data.setProperty(key + ".world", point.world());
        data.setProperty(key + ".x", Double.toString(point.x()));
        data.setProperty(key + ".y", Double.toString(point.y()));
        data.setProperty(key + ".z", Double.toString(point.z()));
    }
}
