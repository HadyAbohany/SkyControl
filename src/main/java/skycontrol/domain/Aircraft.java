package skycontrol.domain;

public abstract class Aircraft {
    public abstract String type();
    public abstract int approachSeconds();
    public abstract int vacateSeconds();
    public abstract int takeoffSeconds();
    public abstract double fuelPerSecond();

    public int endurance(double fuelUnits) {
        return (int) (fuelUnits / fuelPerSecond());
    }
}
