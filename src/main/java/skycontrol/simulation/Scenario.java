package skycontrol.simulation;

import skycontrol.domain.*;
import java.util.List;

import static skycontrol.domain.Flight.arrival;
import static skycontrol.domain.Flight.departure;

public enum Scenario {
    PRIORITY_ONE("Priority One", 360),
    FIRST_SHIFT("First Shift", 300),
    RUSH_HOUR("Rush Hour", 480),
    CUSTOM("Custom traffic", 1200);

    private final String title;
    private final int timeLimit;

    Scenario(String title, int limit) {
        this.title = title;
        this.timeLimit = limit;
    }

    public int timeLimit() { return timeLimit; }
    @Override public String toString() { return title; }

    public List<Runway> runways() {
        Runway left = new Runway("09L", 256);
        return this == FIRST_SHIFT || this == CUSTOM ? List.of(left) : List.of(left, new Runway("09R", 328));
    }

    public List<Flight> flights() {
        var passenger = new PassengerAircraft();
        var cargo = new CargoAircraft();
        var north = new Position(236, 165);
        var south = new Position(232, 385);
        var east = new Position(724, 106);
        var west = new Position(75, 95);
        return switch (this) {
            case CUSTOM -> List.of();
            case PRIORITY_ONE -> List.of(
                arrival("NG101", passenger, 0, 20, 172, 2, west, south),
                arrival("NG214", passenger, 40, 100, 120, 3, west, north),
                departure("SC118", passenger, 100),
                departure("CG702", cargo, 100),
                arrival("NA306", passenger, 90, 150, 190, 4, east, north),
                departure("SC505", passenger, 152));
            case FIRST_SHIFT -> List.of(
                departure("NX109", passenger, 0),
                arrival("SK340", passenger, 0, 12, 180, 2, west, north),
                arrival("CA847", cargo, 0, 40, 320, 3, east, south));
            case RUSH_HOUR -> List.of(
                arrival("NA201", passenger, 0, 60, 185, 2, west, south),
                arrival("NA202", passenger, 0, 60, 203, 2, new Position(75,455), north),
                departure("CG815", cargo, 0),
                departure("SC401", passenger, 10),
                arrival("NG388", cargo, 40, 78, 330, 4, east, north),
                departure("SC532", passenger, 80),
                arrival("NX775", passenger, 70, 121, 230, 5, west, south),
                arrival("NG901", passenger, 96, 156, 240, 6, east, north));
        };
    }
}
