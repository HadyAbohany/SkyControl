package skycontrol.simulation;

import skycontrol.domain.*;
import java.util.Comparator;
import java.util.List;

public final class FuelAwarePolicy implements SchedulingPolicy {
    @Override
    public Decision select(List<Flight> ready, List<Runway> runways, int now) {
        // Ordinary ties preserve the order in which flights entered the schedule.
        var byTime = Comparator.comparingInt(Flight::readyAt);
        Flight first = ready.stream().min(byTime).orElseThrow();
        Flight declared = ready.stream().filter(Flight::declared)
            .min(Comparator.comparingInt((Flight f) -> f.arrival() ? f.margin(now) : Integer.MAX_VALUE)
                .thenComparing(byTime)).orElse(null);
        Flight candidate = declared == null ? first : declared;

        // How long would another arrival have to wait if the candidate took this slot?
        int delay = candidate.occupancy();
        int available = 0;
        for (Runway r : runways) {
            if (r.free()) available++;
            else delay = Math.min(delay, r.remaining(now));
        }
        int nextSlot = available > 1 ? 0 : delay;
        Flight urgent = ready.stream().filter(Flight::arrival)
            .filter(f -> f.lowFuel() || f.margin(now) < nextSlot)
            .min(Comparator.comparingInt((Flight f) -> f.margin(now))
                .thenComparing(f -> !f.declared()).thenComparing(byTime)).orElse(null);
        if (urgent != null) {
            int spare = urgent.margin(now);
            String reason = urgent.fuelLeft(now) + "s of fuel left. Landing takes "
                + urgent.aircraft().approachSeconds() + "s, leaving " + spare + "s to spare.";
            if (urgent != candidate && spare < nextSlot)
                reason = "Can wait " + spare + "s. Clearing " + candidate.id() + " first would take " + nextSlot + "s.";
            return new Decision(urgent, reason);
        }
        if (declared != null) return new Decision(declared, "Declared an emergency and gets priority over routine flights.");
        return new Decision(first, ready.size() == 1
            ? "The only flight ready for a free runway." : "Ready first. No urgent flight needs this runway.");
    }
}
