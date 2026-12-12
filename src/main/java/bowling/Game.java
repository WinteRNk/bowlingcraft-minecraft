package bowling;

import java.util.*;

public final class Game {
    public record Result(String label, boolean rack, boolean next) {}
    record ScoredRoll(UUID player, int pins, Result result) {}

    public static final class Card {
        private final List<Integer> rolls = new ArrayList<>();
        public int frame = 1;
        public int shot = 1;
        public int standing = 10;
        private int first;

        public Result roll(int pins) {
            if (frame > 10 || pins < 0 || pins > standing) {
                throw new IllegalArgumentException("Tiro inválido");
            }
            rolls.add(pins);
            standing -= pins;
            boolean strike = pins == 10;
            boolean spare = standing == 0 && shot == 2 && first < 10;
            String label = strike ? "STRIKE" : spare ? "SPARE" : pins + " pinos";
            if (frame < 10 && (strike || shot == 2)) {
                frame++;
                shot = 1;
                standing = 10;
                return new Result(strike || spare ? label : "Frame abierto · " + label, true, true);
            }
            if (frame == 10 && (shot == 3 || shot == 2 && first < 10 && !spare)) {
                frame++;
                return new Result(shot == 2 ? "Frame abierto · " + label : label, true, true);
            }
            if (shot == 1) first = pins;
            boolean rack = frame == 10 && standing == 0;
            if (rack) standing = 10;
            shot++;
            return new Result(label, rack, false);
        }

        public int score() {
            int offset = 0;
            int score = 0;
            for (int f = 1; f <= 10 && offset < rolls.size(); f++) {
                int a = rolls.get(offset);
                if (f == 10) {
                    for (int i = offset; i < rolls.size(); i++) score += rolls.get(i);
                    break;
                }
                if (rolls.size() < offset + 2) break;
                int b = rolls.get(offset + 1);
                if (a == 10 || a + b == 10) {
                    if (rolls.size() < offset + 3) break;
                    score += a + b + rolls.get(offset + 2);
                } else {
                    score += a + b;
                }
                offset += a == 10 ? 1 : 2;
            }
            return score;
        }
    }

    public final Map<UUID, Card> cards = new LinkedHashMap<>();
    public UUID current;

    public Game(Collection<UUID> players) {
        players.forEach(id -> cards.put(id, new Card()));
        current = cards.keySet().iterator().next();
    }

    public boolean canRoll(UUID player) {
        return player.equals(current);
    }

    public Result roll(UUID player, int pins) {
        if (!canRoll(player)) throw new IllegalStateException("Fuera de turno");
        Result result = cards.get(player).roll(pins);
        if (result.next()) advance();
        return result;
    }

    ScoredRoll recordRoll(int pins) {
        UUID player = current;
        return new ScoredRoll(player, pins, roll(player, pins));
    }

    ScoredRoll timeExpired() {
        return recordRoll(0);
    }

    public void remove(UUID player) {
        if (canRoll(player)) advance();
        cards.remove(player);
        if (canRoll(player)) current = null;
    }

    private void advance() {
        var order = new ArrayList<>(cards.keySet());
        int index = order.indexOf(current);
        current = null;
        for (int i = 1; i <= order.size(); i++) {
            UUID candidate = order.get((index + i) % order.size());
            if (cards.get(candidate).frame <= 10) {
                current = candidate;
                return;
            }
        }
    }
}

