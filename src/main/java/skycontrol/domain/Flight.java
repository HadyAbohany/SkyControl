package skycontrol.domain;

import static skycontrol.domain.Flight.Phase.*;

public final class Flight {
    public enum Phase { SCHEDULED, INBOUND, HOLDING, REFUELING, QUEUED, APPROACH, VACATING, TAKING_OFF, COMPLETED, DIVERTED }

    private final String id;
    private final Aircraft aircraft;
    private final int entersAt;
    private int readyAt, endurance, measuredAt;
    private boolean declared;
    private final FlightPath path;
    private Phase phase = SCHEDULED;
    private int level, clearedAt = -1;
    private Runway runway;
    private boolean lowFuel;
    private int divertedAt = -1;

    private Flight(String id, Aircraft aircraft, int entersAt, int readyAt, int fuel,
                   int level, Position entry, Position fix, boolean emergency) {
        if (entersAt < 0 || readyAt < entersAt || fuel < 0) throw new IllegalArgumentException(id);
        this.id = id;
        this.aircraft = aircraft;
        this.entersAt = entersAt;
        this.measuredAt = entersAt;
        this.endurance = aircraft.endurance(fuel);
        this.declared = emergency;
        boolean refuel = entry == null && endurance < aircraft.takeoffSeconds() + 30;
        this.readyAt = readyAt + (refuel ? 30 : 0);
        this.level = level;
        this.path = entry == null ? null : new FlightPath(entry, fix, entersAt, readyAt);
    }

    public static Flight arrival(String id, Aircraft plane, int start, int ready, int fuel,
                                 int level, Position from, Position fix) {
        return arrival(id, plane, start, ready, fuel, level, from, fix, false);
    }

    public static Flight arrival(String id, Aircraft plane, int start, int ready, int fuel,
                                 int level, Position from, Position fix, boolean emergency) {
        return new Flight(id, plane, start, ready, fuel, level, from, fix, emergency);
    }

    public static Flight departure(String id, Aircraft plane, int ready) {
        return departure(id, plane, ready, 180, false);
    }

    public static Flight departure(String id, Aircraft plane, int ready, int fuel, boolean emergency) {
        return new Flight(id, plane, ready, ready, fuel, 0, null, null, emergency);
    }

    public void update(int now) {
        if (phase == SCHEDULED && now >= entersAt) {
            if (arrival()) phase = INBOUND;
            else phase = readyAt > now ? REFUELING : QUEUED;
        }
        if (phase == REFUELING && now >= readyAt) {
            endurance = 120;
            measuredAt = now;
            phase = QUEUED;
        }
        if (phase == INBOUND && now >= readyAt) phase = HOLDING;
        if (phase == APPROACH && now >= touchdown()) phase = VACATING;
        if (airborne() && fuelLeft(now) <= 60) lowFuel = true;
    }

    public boolean active() { return phase != SCHEDULED && !ended(); }

    public void declareEmergency(boolean enabled) {
        if (!active()) throw new IllegalStateException("Flight is not active");
        declared = enabled;
    }

    /** Replace the amount left now. Earlier flight time has already been paid for. */
    public void replaceFuel(int units, int now) {
        if (!active()) throw new IllegalStateException("Flight is not active");
        if (units < 0 || units > 3000) throw new IllegalArgumentException("Use 0–3000 fuel units.");
        endurance = aircraft.endurance(units);
        measuredAt = now;
        if (arrival()) {
            if (airborne()) lowFuel = endurance <= 60;
            if (phase == APPROACH && endurance < touchdown() - now) {
                cancelClearance(now);
                divertedAt = now;
                phase = DIVERTED;
            }
            return;
        }
        int remaining = phase == TAKING_OFF ? runway.remaining(now) : aircraft.takeoffSeconds();
        if (endurance < remaining + 30) {
            if (phase == TAKING_OFF) cancelClearance(now);
            if (phase != REFUELING) readyAt = now + 30;
            phase = REFUELING;
        } else if (phase == REFUELING) {
            readyAt = now;
            phase = QUEUED;
        }
    }

    private void cancelClearance(int now) {
        runway.cancel(this, now);
        runway = null;
        clearedAt = -1;
    }

    public void divert(int now) {
        if (!canRedirect()) throw new IllegalStateException(id);
        divertedAt = now;
        phase = DIVERTED;
    }

    // Only Runway can issue a clearance, without exposing a public phase setter.
    void clear(Runway assigned, int now) {
        if (!ready()) throw new IllegalStateException(id + " is not ready");
        clearedAt = now;
        runway = assigned;
        if (arrival()) path.lineUp(now, assigned.y());
        phase = arrival() ? APPROACH : TAKING_OFF;
    }

    void finish() {
        if (phase != VACATING && phase != TAKING_OFF) throw new IllegalStateException(id);
        phase = COMPLETED;
    }

    public void changeLevel(int target) {
        if (!canRedirect() || target < 1 || target > 6) throw new IllegalStateException(id);
        level = target;
    }

    public int occupancy() {
        return arrival() ? aircraft.approachSeconds() + aircraft.vacateSeconds() : aircraft.takeoffSeconds();
    }

    public int touchdown() { return clearedAt + aircraft.approachSeconds(); }
    public int fuelLeft(int now) {
        if (!arrival()) {
            if (clearedAt < 0) return endurance;
            int until = Math.min(now, clearedAt + aircraft.takeoffSeconds());
            return Math.max(0, endurance - Math.max(0, until - Math.max(clearedAt, measuredAt)));
        }
        int until = divertedAt >= 0 ? divertedAt : clearedAt < 0 ? now : Math.min(now, touchdown());
        return Math.max(0, endurance - Math.max(0, until - measuredAt));
    }
    public int margin(int now) { return fuelLeft(now) - aircraft.approachSeconds(); }
    public boolean arrival() { return path != null; }
    public boolean ready() { return phase == HOLDING || phase == QUEUED; }
    public boolean airborne() { return canRedirect() || phase == APPROACH; }
    public boolean canRedirect() { return phase == INBOUND || phase == HOLDING; }
    public boolean declared() { return declared; }
    public boolean lowFuel() { return lowFuel; }
    public boolean emergency() { return declared || lowFuel; }
    public boolean ended() { return phase == COMPLETED || phase == DIVERTED; }
    public int divertedAt() { return divertedAt; }
    public int readyAt() { return readyAt; }
    public int clearedAt() { return clearedAt; }
    public int level() { return level; }
    public String id() { return id; }
    public Phase phase() { return phase; }
    public Aircraft aircraft() { return aircraft; }
    public Runway runway() { return runway; }

    public Position position(double now) {
        if (clearedAt < 0 || now < clearedAt) return arrival() ? path.inbound(now) : FlightPath.APRON;
        if (!arrival()) return FlightPath.departure(runway.y(), departureProgress(now));
        if (now >= touchdown()) return FlightPath.rollOut(runway.y(), (now - touchdown()) / aircraft.vacateSeconds());
        return path.approach((now - clearedAt) / aircraft.approachSeconds(), aircraft);
    }

    public double departureProgress(double now) {
        return Math.clamp((now - clearedAt) / aircraft.takeoffSeconds(), 0, 1);
    }
}
