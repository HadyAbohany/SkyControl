package skycontrol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import skycontrol.domain.*;
import skycontrol.simulation.*;
import skycontrol.storage.SessionStore;
import java.nio.file.*;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static skycontrol.simulation.Scenario.*;
import static skycontrol.domain.Flight.Phase.*;
import static skycontrol.simulation.FlightRequest.Direction.*;

class ManualControlTest {
    private static void advance(SimulationEngine e, int second) {
        while (e.now() < second && !e.finished() && !e.empty()) e.step();
    }

    private static Flight add(SimulationEngine e, String id, boolean arrival, int fuel) {
        return e.addFlight(new FlightRequest(e.now(), id, arrival ? ARRIVAL : DEPARTURE,
            FlightRequest.Type.PASSENGER, fuel, false, 0));
    }

    @Test void manualShiftWaitsForThePlayerEvenWhenThereIsAdvice() {
        var e = new SimulationEngine(FIRST_SHIFT, true);
        var r = e.runways().getFirst();
        Flight first = e.flights().getFirst(), arrival = e.flights().get(1);
        advance(e, 15);
        assertSame(first, e.suggestion().flight());
        assertTrue(r.free());
        assertEquals(QUEUED, first.phase());
        assertEquals(HOLDING, arrival.phase());
        e.clearFlight(arrival, r);
        assertSame(arrival, r.owner());
        assertEquals(15, arrival.clearedAt());
        advance(e, 70);
        assertTrue(r.free());
        assertEquals(QUEUED, first.phase());
        assertEquals(1, e.completed());
    }

    @Test void manualDecisionsRespectBusyRunwaysReadinessAndShiftIdentity() {
        var e = new SimulationEngine(PRIORITY_ONE, true);
        var r = e.runways().getFirst();
        var other = e.runways().getLast();
        Flight f = e.flights().getFirst();
        assertThrows(IllegalArgumentException.class, () -> e.clearFlight(f, r));
        advance(e,20);
        assertThrows(IllegalArgumentException.class, () -> e.clearFlight(f, e.restart().runways().getFirst()));
        e.clearFlight(f, r);
        assertThrows(IllegalArgumentException.class, () -> e.clearFlight(f, other));
        var dep = add(e,"D10",false,160);
        assertThrows(IllegalArgumentException.class, () -> e.clearFlight(dep, r));
        assertTrue(other.free());
        assertEquals(2,e.inputs().size());
        e.clearFlight(dep, other);
        assertSame(f,r.owner());
        assertSame(dep,other.owner());
    }

    @Test void switchingBackToAutoKeepsActiveClearancesAndResumesScheduling() {
        var e = SimulationEngine.at(PRIORITY_ONE, 102);
        e.setManual(true);
        assertEquals("SC118",e.runways().getFirst().owner().id());
        advance(e,126);
        var landing = e.runways().getLast().owner();
        assertTrue(e.runways().getFirst().free());
        e.setManual(false);
        assertSame(landing,e.runways().getLast().owner());
        assertEquals("CG702",e.runways().getFirst().owner().id());
        assertThrows(IllegalArgumentException.class, () -> e.clearFlight(landing,e.runways().getLast()));
        advance(e,350);
        assertEquals(6,e.completed());
    }

    @Test void wrongOrderCanCauseADiversionAndLowGroundFuelStillRequiresRefueling() {
        var e = new SimulationEngine(CUSTOM, true);
        var r = e.runways().getFirst();
        var dep = add(e,"D11",false,150);
        var low = add(e,"A55",true,55);
        var ground = add(e,"D12",false,30);
        assertSame(low,e.suggestion().flight());
        assertTrue(e.suggestion().reason().contains("15s"));
        assertThrows(IllegalArgumentException.class, () -> e.clearFlight(ground, r));
        e.clearFlight(dep,r);
        assertEquals(DIVERTED,low.phase());
        assertEquals(1,e.diverted());
        advance(e,30);
        assertEquals(QUEUED,ground.phase());
        e.clearFlight(ground,r);
        advance(e,80);
        assertEquals(2,e.completed());
        assertEquals(200,e.score());
    }

    @Test void manualAdviceExplainsWhyAnUnusedRunwayCanSaveAnArrival() {
        var e = new SimulationEngine(FIRST_SHIFT,true);
        var r = e.runways().getFirst();
        e.clearFlight(e.flights().getFirst(),r);
        advance(e,5);
        e.setFuel(e.flights().get(2),135);
        advance(e,25);
        assertTrue(e.suggestion().hold());
        assertTrue(e.suggestion().reason().contains("25s"));
        assertTrue(r.free());
        assertNull(e.heldFor(r));
        e.setManual(false);
        assertEquals("CA847",e.heldFor(r).id());
        advance(e,40);
        assertEquals("CA847", r.owner().id());
    }

    @Test void saveRestoresModeEditsAndExplicitRunwayChoicesInOrder(@TempDir Path dir) throws IOException {
        var store = new SessionStore(dir.resolve("shift.json"));
        var e = new SimulationEngine(PRIORITY_ONE,true);
        advance(e,20);
        e.clearFlight(e.flights().getFirst(),e.runways().getFirst());
        e.setManual(false);
        advance(e,90);
        e.setManual(true);
        advance(e,100);
        var flight = e.flights().get(1);
        e.setFuel(flight,100);
        e.setEmergency(flight,true);
        e.clearFlight(flight,e.runways().getFirst());
        store.save(e);
        var copy = store.load();
        assertTrue(copy.manual());
        assertEquals(e.events(),copy.events());
        assertEquals(e.inputs(),copy.inputs());
        assertTrue(copy.runways().getLast().free());
        assertEquals("NG214",copy.runways().getFirst().owner().id());
        e.setManual(false);
        copy.setManual(false);
        advance(e,360);
        advance(copy,360);
        assertEquals(e.events(),copy.events());
        assertEquals(e.score(),copy.score());
    }

    @Test void changingModesOnAnEmptyShiftDoesNotAddTrafficOrLeakEdits(@TempDir Path dir) throws IOException {
        var store = new SessionStore(dir.resolve("empty.json"));
        var e = new SimulationEngine(CUSTOM);
        e.setManual(true);
        assertTrue(e.empty());
        store.save(e);
        var copy = store.load();
        assertTrue(copy.manual());
        assertTrue(copy.empty());
        var f = add(copy,"MA1",false,140);
        copy.clearFlight(f,copy.runways().getFirst());
        var fresh = copy.restart();
        assertTrue(fresh.manual());
        assertTrue(fresh.empty());
        assertTrue(fresh.inputs().isEmpty());
        assertTrue(fresh.runways().getFirst().free());
    }

    @Test void versionThreeRemainsReadable(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("old.json");
        Files.writeString(file, """
            {"version":3,"scenario":"FIRST_SHIFT","second":5,
             "inputs":[{"second":5,"id":"CA847","units":135}]}
            """);
        var e = new SessionStore(file).load();
        assertFalse(e.manual());
        assertEquals(40,e.slot(e.flights().get(2)).second());
    }
}
