package skycontrol.simulation;

import java.util.*;
import java.util.function.Consumer;
import skycontrol.domain.Flight;

public final class ConflictDetector {
    private static final double SEPARATION = 34; // Two simulator units in radar coordinates.
    private final Set<String> active = new HashSet<>();
    private final Set<String> warnings = new HashSet<>();
    private int violations, resolved;

    public void check(List<Flight> flights, int now, Consumer<String> log) {
        var airborne = flights.stream().filter(Flight::airborne).toList();
        Set<String> current = new HashSet<>();
        Set<String> pending = new HashSet<>();
        for (int i = 0; i < airborne.size(); i++) {
            for (int j = i + 1; j < airborne.size(); j++) {
                Flight a = airborne.get(i), b = airborne.get(j);
                if (a.level() != b.level()) continue;
                String pair = a.id() + " / " + b.id();
                if (close(a, b, now)) {
                    current.add(pair);
                    if (!active.contains(pair)) {
                        violations++;
                        log.accept(pair + " · Separation lost");
                    }
                }
                if (!predicted(a, b, now)) continue;
                Flight move = a.margin(now) > b.margin(now) ? a : b;
                if (!move.canRedirect()) move = move == a ? b : a;
                if (move.canRedirect() && redirect(move, airborne, now)) {
                    resolved++;
                    log.accept(pair + " · Predicted conflict. " + move.id() + " moved to level " + move.level());
                } else {
                    pending.add(pair);
                    if (!warnings.contains(pair)) log.accept(pair + " · No safe level available");
                }
            }
        }
        active.clear();
        active.addAll(current);
        warnings.clear();
        warnings.addAll(pending);
    }

    private boolean redirect(Flight flight, List<Flight> others, int now) {
        for (int level = 1; level <= 6; level++) {
            if (level == flight.level()) continue;
            boolean safe = true;
            for (Flight other : others) {
                if (other.level() == level && predicted(flight, other, now)) safe = false;
            }
            if (safe) {
                flight.changeLevel(level);
                return true;
            }
        }
        return false;
    }

    private boolean predicted(Flight a, Flight b, int now) {
        for (int t = now; t <= now + 20; t++) {
            if (a.clearedAt() >= 0 && t >= a.touchdown()) break;
            if (b.clearedAt() >= 0 && t >= b.touchdown()) break;
            if (close(a, b, t)) return true;
        }
        return false;
    }

    private boolean close(Flight a, Flight b, int t) {
        return a.position(t).distance(b.position(t)) < SEPARATION;
    }

    public int violations() { return violations; }
    public int resolved() { return resolved; }
}
