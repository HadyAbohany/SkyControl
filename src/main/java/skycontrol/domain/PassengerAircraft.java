package skycontrol.domain;

public final class PassengerAircraft extends Aircraft {
    @Override public String type() { return "Passenger"; }
    @Override public int approachSeconds() { return 40; }
    @Override public int vacateSeconds() { return 10; }
    @Override public int takeoffSeconds() { return 25; }
    @Override public double fuelPerSecond() { return 1; }
}
