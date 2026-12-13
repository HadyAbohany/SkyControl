package skycontrol.domain;

public final class CargoAircraft extends Aircraft {
    @Override public String type() { return "Cargo"; }
    @Override public int approachSeconds() { return 45; }
    @Override public int vacateSeconds() { return 15; }
    @Override public int takeoffSeconds() { return 30; }
    @Override public double fuelPerSecond() { return 1.5; }
}
