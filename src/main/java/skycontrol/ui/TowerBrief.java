package skycontrol.ui;

import skycontrol.domain.*;
import skycontrol.simulation.*;
import java.util.Comparator;

import static skycontrol.domain.Flight.Phase.*;

/** A short explanation of the decision that matters at this instant. */
record TowerBrief(String title, String detail, boolean warning) {
    private TowerBrief(String title, String detail) { this(title, detail, false); }
    static TowerBrief describe(SimulationEngine e, Flight selected, Flight focus) {
        int now = e.now();
        if (e.finished()) return new TowerBrief(e.result(), "New shift starts fresh. Load restores a saved shift.");
        if (e.empty()) return new TowerBrief("Ready for traffic", e.manual()
            ? "Add flights, then select one and choose a runway to issue a clearance."
            : "Add your flights or try the example. The tower will choose the order.");
        var next = e.runways().stream().min(Comparator.comparingInt(r -> r.remaining(now))).orElseThrow();
        if (e.manual()) {
            if (selected != null && selected.ready()) {
                if (!next.free()) return waitForRunway(selected, next, now);
                if (selected.arrival() && selected.margin(now) < 0)
                    return new TowerBrief("Too little fuel for " + selected.id(), "The flight will divert on the next clock tick.", true);
                String title = "Choose a runway for " + selected.id();
                int wait = selected.occupancy();
                for (var other : e.runways()) if (other != next) wait = Math.min(wait, other.remaining(now));
                for (Flight f : e.flights()) {
                    if (f != selected && f.canRedirect() && f.margin(now) < wait && f.margin(now) >= f.readyAt() - now)
                        return new TowerBrief("Risk of diversion for " + f.id(),
                            "Clearing " + selected.id() + " would block the runway for " + wait
                            + "s. " + f.id() + " can only wait " + f.margin(now) + "s.", true);
                }
                return new TowerBrief(title, selected.arrival() ? fuelBudget(selected, now)
                    : "Takeoff needs " + selected.occupancy() + "s. Leave the flight queued to let another go first.");
            }
            if (selected == null || selected.runway() != null) {
                var suggestion = e.suggestion();
                if (suggestion != null) {
                    String action = suggestion.hold() ? "Keep " + suggestion.runway().id() + " free for "
                        : "Select " + suggestion.flight().id() + " for ";
                    return new TowerBrief("Suggested   ·   " + action +
                        (suggestion.hold() ? suggestion.flight().id() : suggestion.runway().id()), suggestion.reason());
                }
            }
        } else {
            for (var r : e.runways()) {
                var held = e.heldFor(r);
                if (held == null) continue;
                var decision = e.suggestion();
                return new TowerBrief("Holding " + r.id() + " for " + held.id(),
                    decision != null && decision.hold() ? decision.reason() : fuelBudget(held, now), true);
            }
        }

        Flight f = focus;
        if (f == null) return new TowerBrief("Waiting for traffic", "No flight has entered the sector yet.");
        if (f.phase() == REFUELING) return new TowerBrief(f.id() + " needs more fuel",
            "Takeoff needs a 30s reserve. Refueling finishes in " + (f.readyAt() - now) + "s.");
        if (f.runway() != null) {
            String action = f.phase() == VACATING ? " clearing " : f.arrival() ? " landing on " : " departing from ";
            String reason = f.phase() == VACATING ? "Touchdown complete. Runway available in " + f.runway().remaining(now) + "s."
                : f.phase() == APPROACH && f.lowFuel() ? fuelBudget(f, now) : e.reasonFor(f);
            return new TowerBrief(f.id() + action + f.runway().id(), reason, f.airborne() && f.lowFuel());
        }
        if (f.phase() == INBOUND) return new TowerBrief(f.id() + " reaches the holding point in " + (f.readyAt() - now) + "s",
            "It can land after reaching the entry point. " + fuelBudget(f, now));
        if (!next.free()) return waitForRunway(f, next, now);
        return new TowerBrief(f.id() + " is ready", e.manual() ? "Select this flight and choose a runway."
            : "The tower will review all ready flights together when the clock advances.");
    }

    private static TowerBrief waitForRunway(Flight f, Runway next, int now) {
        return new TowerBrief(f.id() + " is waiting for a runway", next.owner().id() + " clears " + next.id()
            + " in " + next.remaining(now) + "s. " + (f.arrival() ? fuelBudget(f, now) :
                "An active clearance stays in place."));
    }

    private static String fuelBudget(Flight f, int now) {
        int remaining = f.phase() == APPROACH ? f.touchdown() - now
            : f.aircraft().approachSeconds() + Math.max(0, f.readyAt() - now);
        int spare = f.fuelLeft(now) - remaining;
        return f.fuelLeft(now) + "s of fuel, " + remaining + "s to land. " +
            (spare < 0 ? "Short by " + (-spare) + "s." : spare + "s to spare.");
    }
}
