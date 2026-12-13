package skycontrol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import skycontrol.domain.Flight;
import skycontrol.simulation.*;
import skycontrol.storage.SessionStore;

import java.io.IOException;
import java.nio.file.*;

import static org.junit.jupiter.api.Assertions.*;
import static skycontrol.domain.Flight.Phase.*;
import static skycontrol.simulation.FlightRequest.Direction.*;
import static skycontrol.simulation.FlightRequest.Type.*;
import static skycontrol.simulation.Scenario.*;

class LiveEditTest {
    private Flight departure(SimulationEngine e, String id) {
        return e.addFlight(new FlightRequest(e.now(),id,DEPARTURE,PASSENGER,160,false,0));
    }

    private Flight arrival(SimulationEngine e, String id) {
        return e.addFlight(new FlightRequest(e.now(),id,ARRIVAL,PASSENGER,200,false,0));
    }

    private void advanceTo(SimulationEngine engine, int time) {
        while (!engine.finished() && !engine.empty() && engine.now() < time) engine.step();
    }

    @Test void editingCargoFuelProtectsTheRunwayUntilTheFlightIsReady() {
        var e = SimulationEngine.at(FIRST_SHIFT,5);
        Flight cargo = e.flights().stream().filter(f -> f.id().equals("CA847")).findFirst().orElseThrow();
        var runway = e.runways().getFirst();
        assertEquals(75,e.slot(cargo).second());
        e.setFuel(cargo,135);
        assertEquals(40,e.slot(cargo).second());
        advanceTo(e,25);
        assertSame(cargo,e.heldFor(runway));
        assertNull(runway.owner());
        assertEquals(25,runway.usedSeconds(e.now()));
        advanceTo(e,40);
        assertNull(e.heldFor(runway));
        assertSame(cargo,runway.owner());
        assertEquals(1,e.events().stream().filter(event -> event.message().contains("held for CA847")).count());
    }

    @Test void emergencyReordersWaitingFlightsWithoutMovingTheCurrentOwner() {
        var e = new SimulationEngine(CUSTOM);
        Flight owner = departure(e,"D1");
        Flight first = departure(e,"D2");
        Flight second = departure(e,"D3");
        advanceTo(e,8);
        assertEquals(50,e.slot(second).second());
        e.setEmergency(second,true);
        assertEquals(25,e.slot(second).second());
        assertEquals(50,e.slot(first).second());
        assertSame(second,e.departureQueue().getFirst());
        assertSame(owner,e.runways().getFirst().owner());
        e.setEmergency(second,false);
        assertSame(first,e.departureQueue().getFirst());
        e.setEmergency(second,true);
        advanceTo(e,25);
        assertEquals(TAKING_OFF,second.phase());
        assertEquals(QUEUED,first.phase());
    }

    @Test void replacementFuelIsMeasuredFromNowAndIndependentOfDeclaredStatus() {
        var e = new SimulationEngine(CUSTOM);
        departure(e,"D1");
        departure(e,"D2");
        Flight f = arrival(e,"A1");
        advanceTo(e,15);
        assertEquals(50,e.slot(f).second());
        e.setFuel(f,55);
        assertEquals(55,f.fuelLeft(e.now()));
        assertTrue(f.lowFuel());
        assertEquals(25,e.slot(f).second());
        e.setEmergency(f,true);
        e.setEmergency(f,false);
        assertTrue(f.emergency());
        e.setFuel(f,190);
        assertFalse(f.emergency());
        assertEquals(50,e.slot(f).second());
        e.step();
        assertEquals(189,f.fuelLeft(e.now()));
    }

    @Test void anInterruptedFinalReleasesOnlyItsOwnRunway() {
        var e = SimulationEngine.at(PRIORITY_ONE,110);
        var left = e.runways().get(0);
        var right = e.runways().get(1);
        Flight approaching = right.owner();
        int elapsedOnRunway = right.usedSeconds(e.now());
        e.setFuel(approaching,29);
        assertEquals(DIVERTED,approaching.phase());
        assertEquals("Divert",e.slot(approaching).runway());
        assertEquals("SC118",left.owner().id());
        assertTrue(right.free());
        assertEquals(60,elapsedOnRunway); // 50s for NG101 and 10s of NG214's approach
        assertEquals(elapsedOnRunway,right.usedSeconds(110));
        e.step();
        assertEquals("CG702",right.owner().id());
        assertThrows(IllegalArgumentException.class,()->e.setEmergency(approaching,true));
        advanceTo(e,360);
        assertEquals(5,e.completed());
        assertEquals(1,e.diverted());
    }

    @Test void exactFuelAndFuelChangesOnTheGroundAreHandled() {
        var e = SimulationEngine.at(PRIORITY_ONE,110);
        Flight f = e.runways().get(1).owner();
        e.setFuel(f,30);
        advanceTo(e,140);
        assertEquals(VACATING,f.phase());
        assertEquals(0,f.fuelLeft(e.now()));
        e.setFuel(f,90);
        advanceTo(e,150);
        assertEquals(COMPLETED,f.phase());
        assertEquals(90,f.fuelLeft(150));
    }

    @Test void takeoffReevaluatesReserveAndRefuelsBeforeAnotherAttempt() {
        var e = new SimulationEngine(CUSTOM);
        Flight f = departure(e,"D1");
        Flight other = departure(e,"D2");
        advanceTo(e,10);
        e.setFuel(f,45);
        assertEquals(TAKING_OFF,f.phase());
        assertEquals(45,f.fuelLeft(e.now()));
        e.setFuel(f,44);
        assertEquals(REFUELING,f.phase());
        assertEquals(40,f.readyAt());
        e.step();
        assertEquals(TAKING_OFF,other.phase());
        assertEquals(10,other.clearedAt());
        advanceTo(e,40);
        assertEquals(120,f.fuelLeft(40));
        assertEquals(TAKING_OFF,f.phase());
        advanceTo(e,90);
        assertEquals(65,e.now());
        assertEquals(2,e.completed());
    }

    @Test void restartBeforeAndAfterCompletionDropsEveryUserAction() {
        var e = SimulationEngine.at(PRIORITY_ONE,100);
        var f = arrival(e,"ADD1");
        e.setEmergency(f,true);
        e.setFuel(e.runways().get(0).owner(),10);
        assertTrue(e.inputs().size() >= 3);
        for (int end : new int[]{100,360}) {
            advanceTo(e,end);
            var fresh = e.restart();
            assertEquals(0,fresh.now());
            assertFalse(fresh.contains("ADD1"));
            assertTrue(fresh.inputs().isEmpty());
            assertEquals(0,fresh.score());
            assertTrue(fresh.runways().stream().allMatch(r->r.free()));
            assertThrows(IllegalArgumentException.class,()->fresh.setFuel(f,50));
            advanceTo(fresh,360);
            assertEquals(625,fresh.score());
            assertEquals(6,fresh.completed());
            assertFalse(fresh.contains("ADD1"));
        }
        var custom = new SimulationEngine(CUSTOM);
        var customFlight = departure(custom,"NEW1");
        custom.setEmergency(customFlight,true);
        advanceTo(custom,60);
        var empty = custom.restart();
        assertTrue(empty.empty());
        assertFalse(empty.finished());
        assertTrue(empty.inputs().isEmpty());
        assertFalse(departure(empty,"NEW1").emergency());
    }

    @Test void saveRestoresOrderedEditsButRestartDoesNot(@TempDir Path dir) throws IOException {
        var e = new SimulationEngine(CUSTOM);
        var first = departure(e,"D1");
        e.setEmergency(first,true);
        var second = arrival(e,"A1");
        e.setFuel(second,55);
        advanceTo(e,9);
        e.setFuel(second,145);
        e.setEmergency(second,true);
        e.setFuel(first,10);
        var store = new SessionStore(dir.resolve("live.json"));
        store.save(e);
        var copy = store.load();
        assertEquals(e.events(),copy.events());
        assertEquals(e.inputs(),copy.inputs());
        assertEquals(145,copy.flights().get(1).fuelLeft(copy.now()));
        assertTrue(copy.flights().get(1).declared());
        assertTrue(copy.restart().empty());
        advanceTo(e,300);
        advanceTo(copy,300);
        assertEquals(e.events(),copy.events());
        assertEquals(e.score(),copy.score());
    }

    @Test void invalidInputsCannotModifyShiftAndV2StillLoads(@TempDir Path dir) throws IOException {
        Path save = dir.resolve("v2.json");
        Files.writeString(save,"""
            {"version":2,"scenario":"CUSTOM","second":5,"additions":[{"id":"C1","addedAt":0,
              "direction":"ARRIVAL","type":"CARGO","fuel":180,"emergency":false,"readyIn":20}]}
            """);
        var e = new SessionStore(save).load();
        Flight f = e.flights().getFirst();
        assertThrows(IllegalArgumentException.class,()->e.setFuel(f,-10));
        assertThrows(IllegalArgumentException.class,()->e.setFuel(f,3001));
        assertEquals(115,f.fuelLeft(5));
        e.setFuel(f,150);
        assertEquals(100,f.fuelLeft(5));
        assertEquals(2,e.inputs().size());
        assertEquals(1,e.additions().size());
    }
}
