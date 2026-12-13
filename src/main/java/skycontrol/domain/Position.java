package skycontrol.domain;

public record Position(double x, double y) {
    public Position towards(Position end, double progress) {
        double t = Math.clamp(progress, 0, 1);
        return new Position(x + (end.x - x) * t, y + (end.y - y) * t);
    }

    public double distance(Position other) {
        return Math.hypot(x - other.x, y - other.y);
    }
}
