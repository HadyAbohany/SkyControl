package skycontrol.simulation;

import skycontrol.domain.*;
import java.util.Locale;

/** One input to the simulation. The injection time also makes replay deterministic. */
public record FlightRequest(int addedAt, String id, Direction direction, Type type,
                            int fuel, boolean emergency, int readyIn) {
    public enum Direction { ARRIVAL, DEPARTURE }
    public enum Type {
        PASSENGER, CARGO;
        public Aircraft aircraft() {
            return this == CARGO ? new CargoAircraft() : new PassengerAircraft();
        }
    }

    public FlightRequest {
        id = id == null ? "" : id.strip().toUpperCase(Locale.ROOT);
        if (!id.matches("[A-Z][A-Z0-9]{1,6}"))
            throw new IllegalArgumentException("Use 2–7 letters or digits, starting with a letter.");
        if (direction == null || type == null || addedAt < 0)
            throw new IllegalArgumentException("Missing flight details.");
        if (fuel < 1 || fuel > 3000) throw new IllegalArgumentException("Enter 1–3000 fuel units.");
        if (readyIn < 0 || readyIn > 120) throw new IllegalArgumentException("Ready in must be 0–120 seconds.");
    }

    public Flight create(int index) {
        Aircraft aircraft = type.aircraft();
        if (direction == Direction.DEPARTURE)
            return Flight.departure(id, aircraft, addedAt + readyIn, fuel, emergency);

        // Distribute added arrivals around the sector instead of stacking them at one fix.
        double angle = 2 * Math.PI * (index % 12) / 12;
        double dx = Math.cos(angle), dy = Math.sin(angle);
        Position entry = new Position(430 + 350 * dx, 253 + 196 * dy);
        Position fix = new Position(430 + 227 * dx, 244 + 157 * dy);
        return Flight.arrival(id, aircraft, addedAt, addedAt + readyIn, fuel, index % 6 + 1,
            entry, fix, emergency);
    }
}
