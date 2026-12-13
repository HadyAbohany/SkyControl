package skycontrol.domain;

public final class Runway {
    private final String id;
    private final int y;
    private Flight owner;
    private int releaseAt;
    private int reservedSeconds;

    public Runway(String id, int y) {
        this.id = id;
        this.y = y;
    }

    public boolean reserve(Flight flight, int now) {
        if (owner != null || !flight.ready() || now < flight.readyAt()) return false;
        flight.clear(this, now);
        owner = flight;
        releaseAt = now + flight.occupancy();
        reservedSeconds += flight.occupancy();
        return true;
    }

    public Flight releaseIfDue(int now) {
        if (owner == null || now < releaseAt) return null;
        Flight finished = owner;
        finished.finish();
        owner = null;
        return finished;
    }

    void cancel(Flight flight, int now) {
        if (owner != flight) throw new IllegalStateException("Reservation owner mismatch");
        reservedSeconds -= remaining(now);
        releaseAt = now;
        owner = null;
    }

    public boolean free() { return owner == null; }
    public String id() { return id; }
    public int y() { return y; }
    public Flight owner() { return owner; }
    public int remaining(int now) { return Math.max(0, releaseAt - now); }
    public int usedSeconds(int now) { return reservedSeconds - remaining(now); }
}
