package skycontrol.simulation;

import java.util.*;
import skycontrol.domain.*;

public final class SimulationEngine {
    public record Event(int second, String message) {}
    public record Slot(int second, String runway) {}
    // A single ordered history preserves edits interleaved with additions in the same second.
    public record Input(int second, String id, FlightRequest addition, Integer units, Boolean emergency,
                        Boolean manual, String runway) {
        public Input {
            int actions = (addition != null ? 1 : 0) + (units != null ? 1 : 0) + (emergency != null ? 1 : 0)
                + (manual != null ? 1 : 0) + (runway != null ? 1 : 0);
            if (actions != 1 || (id == null) != (manual != null) || second < 0)
                throw new IllegalArgumentException("Invalid input");
            if (addition != null && (second != addition.addedAt() || !id.equals(addition.id())))
                throw new IllegalArgumentException("Inconsistent addition");
            if (units != null && (units < 0 || units > 3000)) throw new IllegalArgumentException("Use 0–3000 fuel units.");
        }
        public static Input add(FlightRequest request) {
            return new Input(request.addedAt(), request.id(), request, null, null, null, null);
        }
    }
    private final Map<String, Slot> plan = new HashMap<>();
    private final Scenario scenario;
    private final boolean startedManual;
    private boolean manual;
    private final List<Flight> flights;
    private final List<Input> inputs;
    private int inserted;
    private boolean pending;
    private final List<Runway> runways;
    private final List<Event> events = new ArrayList<>();
    private final ControlTower tower = new ControlTower(new FuelAwarePolicy());
    private final ConflictDetector detector = new ConflictDetector();
    private int now;
    private String result;

    public SimulationEngine(Scenario scenario) {
        this(scenario, false);
    }

    public SimulationEngine(Scenario scenario, boolean manual) {
        this(scenario, manual, List.of());
    }

    private SimulationEngine(Scenario scenario, boolean startedManual, List<Input> timeline) {
        this.scenario = scenario;
        this.startedManual = this.manual = startedManual;
        flights = new ArrayList<>(scenario.flights());
        inputs = new ArrayList<>(timeline);
        var ids = new HashSet<String>();
        for (Flight f : flights) ids.add(f.id());
        int previous = 0;
        for (var input : inputs) {
            if (input == null || input.second() < previous || input.second() >= scenario.timeLimit()
                || (input.manual() == null && (input.addition() != null ? !ids.add(input.id()) : !ids.contains(input.id()))))
                throw new IllegalArgumentException("Invalid flight timeline");
            previous = input.second();
        }
        runways = scenario.runways();
        log((manual ? "Manual control · " : "Auto tower online · ") + scenario);
        update();
        applyInputs();
    }

    public static SimulationEngine at(Scenario scenario, int second) {
        return at(scenario, second, List.of());
    }

    public static SimulationEngine at(Scenario scenario, int second, List<FlightRequest> timeline) {
        return restore(scenario, second, timeline.stream().map(Input::add).toList());
    }

    public static SimulationEngine restore(Scenario scenario, int second, List<Input> timeline) {
        return restore(scenario, second, false, timeline);
    }

    public static SimulationEngine restore(Scenario scenario, int second, boolean startedManual, List<Input> timeline) {
        if (second < 0 || second > scenario.timeLimit()) throw new IllegalArgumentException("Invalid time");
        var engine = new SimulationEngine(scenario, startedManual, timeline);
        while (engine.now < second && !engine.finished() && !engine.empty()) engine.step();
        if (engine.now != second) throw new IllegalArgumentException("Shift already ended");
        return engine;
    }

    public void step() {
        if (finished() || empty()) return;
        // All additions made while paused compete for the same slots, in one batch.
        if (pending) {
            pending = false;
            dispatch();
        }
        now++;
        update();
        applyInputs();
    }

    public SimulationEngine restart() { return new SimulationEngine(scenario, manual); }

    /** Internal reconstruction for projections and tests, never a new user shift. */
    public SimulationEngine replay() {
        return new SimulationEngine(scenario, startedManual, inputs);
    }

    public boolean contains(String id) {
        return flights.stream().anyMatch(f -> f.id().equalsIgnoreCase(id))
            || inputs.stream().anyMatch(a -> id.equalsIgnoreCase(a.id()));
    }

    public Flight addFlight(FlightRequest request) {
        if (finished() || request.addedAt() != now) throw new IllegalArgumentException("This shift is no longer active.");
        if (contains(request.id())) throw new IllegalArgumentException("That flight number is already in this shift.");
        submit(Input.add(request));
        return flights.getLast();
    }

    public void setEmergency(Flight flight, boolean state) {
        requireActive(flight);
        if (flight.declared() != state) submit(new Input(now, flight.id(), null, null, state, null, null));
    }

    public void setFuel(Flight flight, int units) {
        requireActive(flight);
        submit(new Input(now, flight.id(), null, units, null, null, null));
    }

    public boolean manual() { return manual; }
    public boolean startedManual() { return startedManual; }
    public void setManual(boolean value) {
        if (finished()) throw new IllegalArgumentException("Start a new shift first.");
        if (manual != value) submit(new Input(now, null, null, null, null, value, null));
    }

    public ControlTower.Advice suggestion() {
        return finished() ? null : tower.suggest(now, flights, runways);
    }

    public String reasonFor(Flight f) { return tower.reasonFor(f); }

    /** Return the same explanation to the UI and to the command validator. */
    public String clearanceIssue(Flight f, Runway r) {
        if (!manual || finished()) return "Manual control is off.";
        if (!runways.contains(r)) return "Choose a runway in this shift.";
        if (f == null || !flights.contains(f) || !f.active()) return "Select an active flight.";
        if (f.runway() != null) return f.id() + " is already on " + f.runway().id() + ".";
        if (!f.ready()) return f.id() + " needs " + (f.readyAt() - now) + "s before clearance.";
        if (f.arrival() && f.margin(now) < 0) return "Too little fuel to reach touchdown.";
        if (!r.free()) return r.id() + " is in use by " + r.owner().id() + " for " + r.remaining(now) + "s.";
        return "";
    }

    public void clearFlight(Flight f, Runway r) {
        String issue = clearanceIssue(f, r);
        if (!issue.isEmpty()) throw new IllegalArgumentException(issue);
        submit(new Input(now, f.id(), null, null, null, null, r.id()));
    }

    private void requireActive(Flight flight) {
        if (finished() || !flights.contains(flight) || !flight.active())
            throw new IllegalArgumentException("Select an active flight in this shift.");
    }

    private void submit(Input action) {
        inputs.add(inserted, action);
        applyInputs();
    }

    private void applyInputs() {
        while (inserted < inputs.size() && inputs.get(inserted).second() == now) {
            var action = inputs.get(inserted++);
            plan.clear();
            pending = true;
            if (action.manual() != null) {
                manual = action.manual();
                log(manual ? "Manual control · You issue each clearance." : "Auto tower · Scheduling resumed.");
                pending = false;
                dispatch();
                continue;
            }
            if (action.addition() == null) {
                applyEdit(action);
                continue;
            }
            var request = action.addition();
            Flight f = request.create(flights.size());
            flights.add(f);
            f.update(now);
            log(f.id() + (f.arrival() ? " · Arrival" : " · Departure") + " added · " + f.fuelLeft(now)
                + "s fuel" + (f.declared() ? " · Declared emergency" : ""));
            if (f.lowFuel()) log(f.id() + " · Automatic low fuel alert");
            if (f.phase() == Flight.Phase.REFUELING) log(f.id() + " · Refueling for 30s");
        }
    }

    private void applyEdit(Input action) {
        Flight f = flights.stream().filter(item -> item.id().equals(action.id())).findFirst().orElseThrow();
        requireActive(f);
        String prefix = f.id() + " · ";
        if (action.runway() != null) {
            Runway r = runways.stream().filter(item -> item.id().equals(action.runway())).findFirst().orElseThrow();
            String issue = clearanceIssue(f, r);
            if (!issue.isEmpty()) throw new IllegalArgumentException(issue);
            tower.clear(f, r, now, "You cleared this flight. Runway in use for " + f.occupancy() + "s.", this::log);
            pending = false;
            dispatch();
            return;
        } else if (action.emergency() != null) {
            f.declareEmergency(action.emergency());
            log(f.id() + (f.declared() ? " declared an emergency" : " cleared its emergency")
                + (f.lowFuel() && f.airborne() ? " · Low fuel still active" : ""));
        } else {
            int old = f.fuelLeft(now);
            Flight.Phase previous = f.phase();
            boolean wasLow = f.lowFuel();
            f.replaceFuel(action.units(), now);
            log(f.id() + " fuel updated · " + old + "s → " + f.fuelLeft(now) + "s");
            if (f.phase() == Flight.Phase.DIVERTED) {
                log(prefix + "Diverted · Insufficient fuel for touchdown. Runway released");
                return;
            }
            if (f.phase() == Flight.Phase.REFUELING) {
                log(prefix + (previous == Flight.Phase.TAKING_OFF ? "Takeoff stopped · Runway released · " : "")
                    + "Refueling for " + (f.readyAt() - now) + "s");
                return;
            }
            if (wasLow != f.lowFuel()) log(prefix + (f.lowFuel() ? "Low fuel alert" : "Low fuel cleared"));
        }
        if (f.runway() != null) log(f.id() + " stays on " + f.runway().id() + " · Clearance already in progress.");
        else if (f.phase() == Flight.Phase.REFUELING) log(prefix + "Refueling must finish first");
        else if (manual) log(f.id() + " updated · Awaiting your clearance.");
    }

    /** Forecast on an independent replay, using the actual scheduling rules. */
    public Flight forecast(FlightRequest request) {
        var copy = restore(scenario, now, startedManual, inputs);
        Flight proposed = copy.addFlight(request);
        if (manual) return proposed;
        while (!copy.finished() && proposed.clearedAt() < 0 && !proposed.ended()) copy.step();
        return proposed;
    }

    // The projection is invalidated by new inputs, including live fuel and priority edits.
    public Slot slot(Flight flight) {
        if (manual) {
            if (flight.clearedAt() >= 0) return new Slot(flight.clearedAt(), flight.runway().id());
            String status = flight.ended() ? "Divert" : finished() ? "Time limit" : !flight.ready() ? "Pending"
                : flight.arrival() && flight.margin(now) < 0 ? "Divert"
                : runways.stream().anyMatch(Runway::free) ? "Your call" : "Waiting";
            return new Slot(Integer.MAX_VALUE, status);
        }
        if (plan.isEmpty()) {
            var projection = replay();
            while (!projection.finished() && !projection.empty()) projection.step();
            for (Flight f : projection.flights) {
                Slot slot = f.clearedAt() >= 0 ? new Slot(f.clearedAt(),f.runway().id())
                    : new Slot(Integer.MAX_VALUE, f.phase() == Flight.Phase.DIVERTED ? "Divert" : "Time limit");
                plan.put(f.id(),slot);
            }
        }
        return plan.get(flight.id());
    }

    public List<Flight> departureQueue() {
        return flights.stream().filter(f -> f.phase() == Flight.Phase.QUEUED)
            .sorted(manual ? Comparator.comparing((Flight f) -> !f.emergency()).thenComparingInt(Flight::readyAt)
                : Comparator.comparingInt(f -> slot(f).second())).toList();
    }

    private void update() {
        for (Flight f : flights) {
            var previous = f.phase();
            boolean urgent = f.lowFuel();
            f.update(now);
            if (!urgent && f.lowFuel()) log(f.id() + " · Low fuel, " + f.fuelLeft(now) + "s left");
            if (previous != f.phase() && f.phase() == Flight.Phase.REFUELING) log(f.id() + " · Refueling for 30s");
            if (previous == Flight.Phase.REFUELING && f.phase() == Flight.Phase.QUEUED)
                log(f.id() + " · Refueled · Ready for takeoff");
            if (previous != f.phase() && f.phase() == Flight.Phase.VACATING)
                log(f.id() + " · Touchdown with " + f.fuelLeft(now) + "s of fuel");
        }
        for (Runway runway : runways) {
            Flight done = runway.releaseIfDue(now);
            if (done != null) log(done.id() + " · " + runway.id() + " clear  +" + (done.emergency() ? 125 : 100));
        }
        if (!checkEnd()) {
            dispatch();
            checkEnd();
        }
    }

    private void dispatch() {
        tower.dispatch(now, flights, runways, manual, this::log);
        detector.check(flights, now, this::log);
        for (Flight f : flights) {
            if (f.ready() && f.readyAt() == now) {
                String text = f.id() + (manual ? " ready for clearance" : " waiting for a runway");
                if (events.stream().noneMatch(e -> e.second() == now && e.message().equals(text))) log(text);
            }
        }
    }

    private boolean checkEnd() {
        if (!flights.isEmpty() && flights.stream().allMatch(Flight::ended) && inserted == inputs.size()) {
            finish(diverted() > 0 ? "Shift with diversions" :
                detector.violations() == 0 ? "Shift complete" : "Shift needs review");
        } else if (now >= scenario.timeLimit()) finish("Time limit reached");
        return finished();
    }

    private void log(String text) { events.add(new Event(now, text)); }
    private void finish(String text) { result = text; log(text + " · " + score() + " pts"); }
    public int completed() {
        return (int) flights.stream().filter(f -> f.phase() == Flight.Phase.COMPLETED).count();
    }
    public int rescued() {
        return (int) flights.stream().filter(f -> f.phase() == Flight.Phase.COMPLETED && f.emergency()).count();
    }
    public int diverted() { return (int) flights.stream().filter(f -> f.phase() == Flight.Phase.DIVERTED).count(); }
    public boolean empty() { return flights.isEmpty() && inputs.stream().noneMatch(i -> i.addition() != null); }
    public List<Input> inputs() { return List.copyOf(inputs); }
    public List<FlightRequest> additions() {
        return inputs.stream().map(Input::addition).filter(Objects::nonNull).toList();
    }
    public int score() { return 100 * completed() + 25 * rescued() - 50 * detector.violations(); }
    public double averageWait() {
        return flights.stream().filter(f -> f.clearedAt() >= 0)
            .mapToInt(f -> f.clearedAt() - f.readyAt()).average().orElse(0);
    }
    public int now() { return now; }
    public boolean finished() { return result != null; }
    public String result() { return result; }
    public Scenario scenario() { return scenario; }
    public List<Flight> flights() { return Collections.unmodifiableList(flights); }
    public List<Runway> runways() { return runways; }
    public Flight heldFor(Runway runway) { return tower.heldFor(runway); }
    public List<Event> events() { return Collections.unmodifiableList(events); }
    public int violations() { return detector.violations(); }
    public int resolved() { return detector.resolved(); }
}
