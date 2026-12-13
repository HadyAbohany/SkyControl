package skycontrol.simulation;

import skycontrol.domain.*;
import java.util.*;
import java.util.function.Consumer;

/** Both modes use the same advice. Only the automatic tower acts on it. */
public final class ControlTower {
    public record Advice(Flight flight, Runway runway, boolean hold, String reason) {}
    private final SchedulingPolicy policy;
    private final Map<Flight, String> reasons = new HashMap<>();
    private Advice hold;

    public ControlTower(SchedulingPolicy policy) { this.policy = policy; }

    Flight heldFor(Runway runway) {
        return hold != null && hold.runway() == runway ? hold.flight() : null;
    }

    String reasonFor(Flight flight) { return reasons.getOrDefault(flight, ""); }

    public Advice suggest(int now, List<Flight> flights, List<Runway> runways) {
        var free = runways.stream().filter(Runway::free).findFirst();
        if (free.isEmpty()) return null;
        var ready = flights.stream().filter(Flight::ready)
            .filter(f -> !f.arrival() || f.margin(now) >= 0).toList();
        if (ready.isEmpty()) return null;
        var decision = policy.select(ready, runways, now);
        Flight next = decision.flight();
        Runway preferred = runways.get(next.arrival() ? runways.size() - 1 : 0);
        Runway runway = preferred.free() ? preferred : free.get();

        // Compare the next available slot with each inbound flight's fuel budget.
        int nextSlot = next.occupancy();
        for (Runway other : runways) if (other != runway) nextSlot = Math.min(nextSlot, other.remaining(now));
        Flight inbound = null;
        for (Flight f : flights) {
            if (f.phase() != Flight.Phase.INBOUND || f.margin(now) >= nextSlot || f.margin(now) < f.readyAt() - now) continue;
            if (next.arrival() && next.margin(now) < f.readyAt() - now + f.occupancy()) continue;
            if (inbound == null || f.margin(now) < inbound.margin(now)) inbound = f;
        }
        if (inbound != null) {
            int shortfall = nextSlot - inbound.margin(now);
            return new Advice(inbound, runway, true, "Clearing " + next.id() + " first would leave "
                + inbound.id() + " short of fuel by " + shortfall + "s.");
        }
        return new Advice(next, runway, false, decision.reason());
    }

    void clear(Flight f, Runway runway, int now, String reason, Consumer<String> log) {
        if (!runway.reserve(f, now)) throw new IllegalArgumentException("Runway or flight unavailable.");
        reasons.put(f, reason);
        log.accept(f.id() + (f.arrival() ? " landing on " : " departing from ") + runway.id() + " · " + reason);
    }

    public void dispatch(int now, List<Flight> flights, List<Runway> runways, Consumer<String> log) {
        dispatch(now, flights, runways, false, log);
    }

    void dispatch(int now, List<Flight> flights, List<Runway> runways, boolean manual, Consumer<String> log) {
        Advice previous = hold;
        hold = null;
        while (true) {
            int wait = runways.stream().mapToInt(r -> r.remaining(now)).min().orElseThrow();
            for (Flight f : flights) {
                if (!f.canRedirect()) continue;
                int earliest = Math.max(wait, f.readyAt() - now) + f.aircraft().approachSeconds();
                if (f.fuelLeft(now) < earliest) {
                    f.divert(now);
                    log.accept(f.id() + " diverted · Landing needs " + earliest + "s. Only " + f.fuelLeft(now) + "s of fuel left.");
                }
            }
            if (manual || wait > 0) return;
            Advice advice = suggest(now, flights, runways);
            if (advice == null) return;
            if (advice.hold()) {
                hold = advice;
                if (previous == null || previous.flight() != hold.flight() || previous.runway() != hold.runway())
                    log.accept(hold.runway().id() + " held for " + hold.flight().id() + " · " + hold.reason());
                return;
            }
            clear(advice.flight(), advice.runway(), now, advice.reason(), log);
        }
    }
}
