package skycontrol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import skycontrol.domain.*;
import skycontrol.simulation.*;
import skycontrol.storage.SessionStore;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SimulationTest {
    @Test void allScenariosFinishWithoutInput() {
        for (var scenario : List.of(Scenario.FIRST_SHIFT, Scenario.PRIORITY_ONE, Scenario.RUSH_HOUR)) {
            var e = new SimulationEngine(scenario);
            while (!e.finished() && e.now() < scenario.timeLimit()) {
                Set<Flight> reserved = new HashSet<>();
                for (var r : e.runways()) if (!r.free()) assertTrue(reserved.add(r.owner()));
                e.step();
            }
            assertEquals("Shift complete", e.result(), e.events().toString());
            assertEquals(e.flights().size(), e.completed());
            assertTrue(e.runways().stream().allMatch(Runway::free));
            if (scenario == Scenario.RUSH_HOUR) assertTrue(e.resolved() > 0);
            int time = e.now();
            e.step();
            assertEquals(time, e.now());
        }
    }

    @Test void emergencyThenImmediateRunwayReuse() {
        var e = SimulationEngine.at(Scenario.PRIORITY_ONE, 100);
        var left = e.runways().get(0);
        var right = e.runways().get(1);
        Flight priority = right.owner();
        assertEquals("NG214", priority.id());
        assertEquals(60, priority.fuelLeft(100));
        assertEquals("SC118", left.owner().id());
        assertEquals(25, left.remaining(100));
        while (e.now() < 125) e.step();
        assertEquals("CG702", left.owner().id());
        while (e.now() < 140) e.step();
        assertEquals(Flight.Phase.VACATING, priority.phase());
        assertEquals(20, priority.fuelLeft(140));
        while (e.now() < 150) e.step();
        assertEquals("NA306", right.owner().id());
        assertEquals(325, e.score());
        while (!e.finished()) e.step();
        assertEquals(200, e.now());
        assertEquals(625, e.score());
        assertEquals(1, e.rescued());
    }

    @Test void runwayAndFlightCanOnlyBeAssignedOnce() {
        var a = new Runway("A", 200);
        var b = new Runway("B", 320);
        var first = Flight.departure("A1", new CargoAircraft(), 0);
        var next = Flight.departure("B2", new PassengerAircraft(), 0);
        first.update(0);
        next.update(0);
        assertTrue(a.reserve(first, 0));
        assertFalse(a.reserve(next, 0));
        assertFalse(b.reserve(first, 0));
        assertEquals(Flight.Phase.QUEUED, next.phase());
        assertNull(a.releaseIfDue(29));
        assertSame(first, a.releaseIfDue(30));
        assertTrue(a.reserve(next, 30));
        assertEquals(25, a.remaining(30));
    }

    @Test void emergencyOverridesOlderDepartureIndependentlyOfCallsign() {
        var runway = new Runway("A", 200);
        var cargo = Flight.departure("A01", new CargoAircraft(), 0);
        var arrival = Flight.arrival("Z99", new PassengerAircraft(), 0, 10, 69, 2,
            new Position(120,120), new Position(240,240));
        cargo.update(10);
        arrival.update(10);
        new ControlTower(new FuelAwarePolicy()).dispatch(10,List.of(cargo,arrival),List.of(runway),s -> {});
        assertSame(arrival, runway.owner());
        assertTrue(cargo.ready());
    }

    @Test void restoreMidApproachAndRejectBrokenFile(@TempDir Path temp) throws IOException {
        Path file = temp.resolve("session.json");
        var store = new SessionStore(file);
        var e = SimulationEngine.at(Scenario.PRIORITY_ONE, 139);
        store.save(e);
        var restored = store.load();
        while (!e.finished()) { e.step(); restored.step(); }
        assertEquals(e.events(), restored.events());
        assertEquals(625, restored.score());
        Files.writeString(file, "{invalid}");
        assertThrows(IOException.class, store::load);
        assertThrows(IllegalArgumentException.class, () -> SimulationEngine.at(Scenario.FIRST_SHIFT, 9999));
    }

    @Test void rushHourRedirectsBeforeTheTracksMeet() {
        var e = SimulationEngine.at(Scenario.RUSH_HOUR, 13);
        assertEquals(0, e.resolved());
        e.step();
        assertEquals(1, e.resolved());
        assertEquals(0, e.violations());
        assertNotEquals(e.flights().get(0).level(), e.flights().get(1).level());
    }

    @Test void aPredictedDelayCanPromoteAnArrivalBeforeTheWarningThreshold() {
        var older = Flight.departure("A", new CargoAircraft(), 0);
        var inbound = Flight.arrival("B", new PassengerAircraft(), 0, 10, 75, 1,
            new Position(10,100), new Position(150,100));
        older.update(10);
        inbound.update(10);
        assertFalse(inbound.emergency());
        assertEquals(25, inbound.margin(10));
        var policy = new FuelAwarePolicy();
        var ready = List.of(older, inbound);
        Runway r = new Runway("09L", 256);
        assertSame(inbound, policy.select(ready, List.of(r), 10).flight());
        assertSame(older, policy.select(ready, List.of(r, new Runway("09R",328)), 10).flight());
    }

    @Test void aContinuousConflictOnlyCountsOnce() {
        var a = Flight.arrival("A", new PassengerAircraft(), 0, 0, 100, 2,
            new Position(0,0), new Position(200,300));
        var b = Flight.arrival("B", new PassengerAircraft(), 0, 0, 100, 2,
            new Position(0,0), new Position(200,300));
        a.update(0);
        b.update(0);
        assertTrue(new Runway("L",256).reserve(a,0));
        assertTrue(new Runway("R",328).reserve(b,0));
        var detector = new ConflictDetector();
        for (int t = 0; t < 8; t++) detector.check(List.of(a,b), t, ignored -> {});
        assertEquals(1, detector.violations());
        assertEquals(0, detector.resolved());
    }
}
