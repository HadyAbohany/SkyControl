package skycontrol;

import org.junit.jupiter.api.Test;
import skycontrol.domain.*;
import skycontrol.simulation.*;

import static org.junit.jupiter.api.Assertions.*;
import static skycontrol.simulation.FlightRequest.*;

class FlightPathTest {
    @Test void changingClearanceTimeNeverReversesAnArrivingPlane() {
        for (int i=0; i<12; i++) for (int wait=0; wait<36; wait+=3) {
            for (Runway runway : Scenario.PRIORITY_ONE.runways()) {
                var f = new FlightRequest(0,"A1",Direction.ARRIVAL,Type.PASSENGER,300,false,12).create(i);
                int start = 12 + wait;
                f.update(start);
                assertTrue(runway.reserve(f,start));
                Position last = f.position(start - .1);
                double heading = 0;
                for (int step=0; step<=400; step++) {
                    var p = f.position(start + step / 10.0);
                    double angle = Math.toDegrees(Math.atan2(p.y()-last.y(),p.x()-last.x()));
                    if (step>0) assertTrue(Math.abs(Math.IEEEremainder(angle-heading,360)) < 4,
                        "Turn too sharp for entry " + i + " after " + wait + "s");
                    last = p;
                    heading = angle;
                }
            }
        }
    }

    @Test void everyEntryJoinsTheRunwayAndRollsOffWithoutJumping() {
        for (var type : Type.values()) for (int index=0; index<12; index++) {
            for (var runway : Scenario.PRIORITY_ONE.runways()) {
                var flight = new FlightRequest(0,"A1",Direction.ARRIVAL,type,600,false,20).create(index);
                int clear = 20 + index;
                flight.update(clear);
                var before = flight.position(clear);
                assertTrue(runway.reserve(flight,clear));
                assertEquals(before,flight.position(clear));
                int touchdown = flight.touchdown();
                assertEquals(runway.y(),flight.position(touchdown-2).y(),.001);
                assertEquals(415,flight.position(touchdown).x(),.001);
                assertTrue(flight.position(touchdown - 2).x() < flight.position(touchdown - 1).x());
                var last = before;
                for (int i=1; i<=10*flight.occupancy(); i++) {
                    var p = flight.position(clear+i/10.0);
                    assertTrue(last.distance(p) < 3.0, "Movement too large per 0.1 second");
                    last = p;
                }
                assertEquals(20,Math.abs(last.y()-runway.y()),.001);
                assertTrue(flight.position(touchdown).distance(flight.position(touchdown+1))
                    > last.distance(flight.position(clear+flight.occupancy()-1)));
            }
        }
    }

    @Test void departureMovesFromApronToCenterlineThenAcceleratesAndClimbs() {
        for (var runway : Scenario.PRIORITY_ONE.runways()) {
            Flight f = Flight.departure("D9",new PassengerAircraft(),0);
            f.update(0);
            var apron = f.position(0);
            assertTrue(runway.reserve(f,0));
            assertEquals(apron,f.position(0));
            assertEquals(runway.y(),f.position(7).y());
            assertEquals(runway.y(),f.position(18).y());
            assertTrue(f.position(18).x()-f.position(17).x() > f.position(8).x()-f.position(7).x());
            assertTrue(f.position(25).x() > 559);
            assertTrue(Math.abs(f.position(25).y()-runway.y()) > 10);
        }
    }

    @Test void holdingIsTangentToInboundAndCanBeExitedAtAnyTime() {
        Flight f = Flight.arrival("A4",new PassengerAircraft(),0,30,180,2,
            new Position(80,140),new Position(220,140));
        f.update(30);
        assertEquals(220,f.position(30).x(),.001);
        assertTrue(f.position(30.1).x() > 220);
        assertEquals(140,f.position(30.1).y(),.01);
        assertEquals(0,f.position(30).distance(f.position(66)),.001);
        var p = f.position(43);
        assertTrue(new Runway("09R",328).reserve(f,43));
        assertEquals(p,f.position(43));
    }
}
