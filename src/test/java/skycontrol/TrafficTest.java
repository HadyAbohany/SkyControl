package skycontrol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import skycontrol.domain.Flight;
import skycontrol.simulation.*;
import skycontrol.storage.SessionStore;

import java.io.IOException;
import java.nio.file.*;

import static org.junit.jupiter.api.Assertions.*;
import static skycontrol.simulation.FlightRequest.Direction.*;
import static skycontrol.simulation.FlightRequest.Type.*;
import static skycontrol.simulation.Scenario.*;

class TrafficTest {
    private FlightRequest flight(String id, boolean incoming, int fuel, boolean emergency) {
        return new FlightRequest(0, id, incoming ? ARRIVAL : DEPARTURE, PASSENGER, fuel, emergency, 0);
    }

    private void advance(SimulationEngine engine, int seconds) {
        for (int i = 0; i < seconds && !engine.finished(); i++) engine.step();
    }

    @Test void batchCompetesForOneRunwayBeforeAnyFlightIsCleared() {
        var e = new SimulationEngine(CUSTOM);
        assertTrue(e.empty());
        assertFalse(e.finished());
        Flight normal = e.addFlight(flight("P99",false,150,false));
        assertEquals(0,e.slot(normal).second());
        Flight medical = e.addFlight(flight("MED1",false,150,true));
        Flight inbound = e.addFlight(flight("NG1",true,210,true));
        Flight critical = e.addFlight(flight("NG2",true,55,false));
        assertTrue(e.runways().getFirst().free());
        assertSame(medical,e.departureQueue().getFirst());
        assertEquals(100,e.slot(medical).second());
        assertEquals(125,e.slot(normal).second());
        assertTrue(critical.lowFuel());
        assertFalse(critical.declared());
        assertFalse(inbound.lowFuel());
        assertTrue(inbound.declared());
        advance(e,200);
        assertEquals(0, critical.clearedAt());
        assertEquals(50, inbound.clearedAt());
        assertEquals(100, medical.clearedAt());
        assertEquals(125, normal.clearedAt());
        assertEquals(4, e.completed());
        assertEquals(3, e.rescued());
        assertEquals(475, e.score());
    }

    @Test void lowDepartureFuelRequiresRefuelingEvenWithDeclaredEmergency() {
        var e = new SimulationEngine(CUSTOM);
        Flight f = e.addFlight(new FlightRequest(0,"CG77",DEPARTURE,CARGO,45,true,0));
        assertEquals(Flight.Phase.REFUELING,f.phase());
        advance(e,29);
        assertTrue(e.runways().getFirst().free());
        assertEquals(30,f.fuelLeft(29));
        e.step();
        assertEquals(30,f.clearedAt());
        assertEquals(120,f.fuelLeft(30));
        advance(e,30);
        assertEquals(90,f.fuelLeft(60));
        assertEquals(1,e.completed());
    }

    @Test void previewUsesActualQueueWithoutChangingShift() {
        var e = SimulationEngine.at(PRIORITY_ONE,100);
        var request = new FlightRequest(100,"sky1",ARRIVAL,PASSENGER,80,false,0);
        int oldLogSize = e.events().size();
        var predicted = e.forecast(request);
        assertEquals(125,predicted.clearedAt());
        assertEquals("09L",predicted.runway().id());
        assertEquals(6,e.flights().size());
        assertEquals(oldLogSize,e.events().size());
        assertEquals(100,e.now());
        Flight f = e.addFlight(request);
        assertEquals("SKY1",f.id());
        advance(e,24);
        assertEquals("SC118",e.runways().getFirst().owner().id());
        e.step();
        assertSame(f,e.runways().getFirst().owner());
        assertEquals(predicted.clearedAt(),f.clearedAt());
        assertEquals(55,f.fuelLeft(125));
        advance(e,300);
        assertEquals(7,e.completed());
    }

    @Test void towerProtectsAnInboundBeforeItArrives() {
        var e = new SimulationEngine(CUSTOM);
        Flight dep = e.addFlight(flight("D1",false,100,false));
        Flight in = e.addFlight(new FlightRequest(0,"A1",ARRIVAL,PASSENGER,55,false,10));
        advance(e,9);
        assertTrue(e.runways().getFirst().free());
        assertEquals(1,e.events().stream().filter(x->x.message().contains("held for A1")).count());
        advance(e,80);
        assertEquals(10,in.clearedAt());
        assertEquals(60,dep.clearedAt());
    }

    @Test void diversionDoesNotStopOtherFlightsAndExactFuelCanLand() {
        var e = new SimulationEngine(CUSTOM);
        Flight a = e.addFlight(flight("A1",true,39,true));
        Flight b = e.addFlight(flight("A2",true,40,false));
        e.addFlight(flight("D1",false,100,false));
        advance(e,100);
        assertEquals(Flight.Phase.DIVERTED,a.phase());
        assertEquals(-1,a.clearedAt());
        assertEquals(0,b.fuelLeft(e.now()));
        assertEquals(2,e.completed());
        assertEquals(1,e.diverted());
        assertEquals(225,e.score());
    }

    @Test void diversionOnlyShiftCanBeSavedAndRestored(@TempDir Path dir) throws IOException {
        var e = new SimulationEngine(CUSTOM);
        Flight in = e.addFlight(flight("X1",true,20,false));
        assertEquals("Divert",e.slot(in).runway());
        e.step();
        var store = new SessionStore(dir.resolve("only-diversion.json"));
        store.save(e);
        assertTrue(store.load().finished());
        assertEquals(e.events(),store.load().events());
    }

    @Test void saveAndReplayIncludesBatchesAtDifferentTimes(@TempDir Path dir) throws IOException {
        var store = new SessionStore(dir.resolve("session.json"));
        var e = new SimulationEngine(CUSTOM);
        e.addFlight(flight("X1",false,120,false));
        advance(e,5);
        e.addFlight(new FlightRequest(5,"MED2",ARRIVAL,CARGO,130,true,10));
        e.addFlight(new FlightRequest(5,"Q3",DEPARTURE,PASSENGER,175,false,0));
        store.save(e);
        var restored = store.load();
        assertEquals(e.events(),restored.events());
        var replay = e.replay();
        advance(e,200);
        advance(restored,200);
        advance(replay,200);
        assertEquals(3,e.completed());
        assertEquals(e.events(),restored.events());
        assertEquals(e.events(),replay.events());
    }

    @Test void rejectInvalidCallsAndReadOldSaveFiles(@TempDir Path dir) throws IOException {
        var e = new SimulationEngine(CUSTOM);
        e.addFlight(flight("XX1",true,200,false));
        assertThrows(IllegalArgumentException.class,()->e.addFlight(flight(" xx1 ",false,200,true)));
        assertThrows(IllegalArgumentException.class,()->flight("A",true,40,false));
        assertThrows(IllegalArgumentException.class,()->flight("AX1",true,-1,false));
        assertThrows(IllegalArgumentException.class,()->SimulationEngine.at(CUSTOM, 10));
        assertEquals(1,e.flights().size());
        var file = dir.resolve("state.json");
        var store = new SessionStore(file);
        Files.writeString(file,"""
            {"version":1,"scenario":"PRIORITY_ONE","second":100}
            """);
        assertEquals(100,store.load().now());
        Files.writeString(file,"""
            {"version":2,"scenario":"CUSTOM","second":20,"additions":[{}]}
            """);
        assertThrows(IOException.class,store::load);
    }
}
