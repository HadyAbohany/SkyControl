# SkyControl design guide

[Back to the README](../README.md) · [Radar walkthrough](radar.html)

The simulation engine owns the clock, aircraft and runway decisions. JavaFX displays that state and submits commands. The same engine runs in the desktop app, the schedule forecast and the automated tests.

## Code map

| Component | Responsibility |
| --- | --- |
| `Main` and `SkyControlApp` | Launch the desktop application, process input and advance the clock. |
| `Flight` and `Aircraft` | Track one flight's state and define aircraft performance. |
| `FlightPath` and `Position` | Compute the coordinates used by both the radar and the conflict detector. |
| `Runway` | Own one active reservation and track occupied time. |
| `SimulationEngine` | Manage a shift, accept commands, predict slots and calculate results. |
| `ControlTower` and `FuelAwarePolicy` | Recommend, explain and issue clearances. |
| `ConflictDetector` | Predict close encounters and look for a safe flight level within the simulation. |
| `RadarView`, `TrafficBoard` and `FlightEditor` | Draw the radar, select aircraft and add flights. |
| `RunwayPanel` and `TowerBrief` | Display runway status, manual clearance buttons and the reasoning behind a decision. |
| `SessionStore` | Save and reconstruct a shift using Gson. |

## Class relationships

An `Aircraft` describes performance shared by many flights. A `Flight` represents one trip with its own callsign, direction, fuel and current state. Either aircraft type can arrive or depart. A completed flight keeps its runway reference for reporting. Only `Runway.owner` identifies the current occupant.

```mermaid
classDiagram
    direction TB
    class Aircraft {
        <<abstract>>
        +type() String*
        +fuelPerSecond() double*
        +takeoffSeconds() int*
        +approachSeconds() int*
        +vacateSeconds() int*
        +endurance(fuelUnits) int
    }
    class PassengerAircraft {
        +takeoffSeconds() int
        +fuelPerSecond() double
    }
    class CargoAircraft {
        +takeoffSeconds() int
        +fuelPerSecond() double
    }
    class Flight {
        -String id
        -Phase phase
        -int endurance
        -int measuredAt
        -boolean declared
        -boolean lowFuel
        -int clearedAt
        +update(now)
        +active() boolean
        +replaceFuel(units, now)
        +declareEmergency(enabled)
        +fuelLeft(now) int
        +margin(now) int
        +position(now) Position
    }
    class Position {
        +double x
        +double y
        +distance(other) double
        +towards(end, progress) Position
    }
    class Runway {
        -String id
        -Flight owner
        -int releaseAt
        +reserve(flight, now) boolean
        ~cancel(flight, now)
        +releaseIfDue(now) Flight
        +remaining(now) int
    }
    class SimulationEngine {
        +setManual(enabled)
        +clearFlight(flight, runway)
        +suggestion() Advice
        +addFlight(request) Flight
        +setFuel(flight, units)
        +setEmergency(flight, state)
        +restart() SimulationEngine
        +heldFor(runway) Flight
        +forecast(request) Flight
        +slot(flight) Slot
        +step()
        +finished() boolean
        +events() List
        +score() int
    }
    class ControlTower {
        +suggest(now, flights, runways) Advice
        +dispatch(now, flights, runways, log)
    }
    class FlightPath {
        ~inbound(time) Position
        ~lineUp(clearedAt, y)
        ~approach(progress, aircraft) Position
        ~rollOut(y, t) Position
        ~departure(y, t) Position
    }
    Flight *-- "0..1" FlightPath
    class SchedulingPolicy {
        <<interface>>
        +select(ready, runways, now) Decision
    }
    class FuelAwarePolicy {
        +select(ready, runways, now) Decision
    }
    Aircraft <|-- PassengerAircraft
    Aircraft <|-- CargoAircraft
    class FlightRequest {
        +String id
        +int addedAt
        +Direction direction
        +Type type
        +int fuel
        +boolean emergency
        +int readyIn
    }
    class Input {
        +int second
        +String id
        +Integer units
        +Boolean emergency
        +Boolean manual
        +String runway
    }
    SimulationEngine "1" *-- "0..*" Input
    Input --> "0..1" FlightRequest : addition
    SimulationEngine *-- ControlTower
    SimulationEngine *-- ConflictDetector
    SimulationEngine "1" *-- "1..2" Runway
    SimulationEngine "1" *-- "0..*" Flight
    ControlTower --> SchedulingPolicy
    SchedulingPolicy <|.. FuelAwarePolicy
    Runway --> "0..1" Flight : active owner
    Flight --> "1" Aircraft : performance
    Flight ..> Position
```

### From a click to a scheduling change

1. `RadarView` records each symbol and label rectangle as it draws the frame. It translates a click back into radar coordinates using the current zoom and padding.
2. Selecting a radar track or a board row pins the same `Flight` object in the sidebar. The engine checks that the flight is active and belongs to the current shift.
3. `setFuel` or `setEmergency` records the command, applies it and invalidates cached predictions. Fuel consumption resumes from the new measurement time.
4. In Auto, `slot` runs the scheduling rules on a separate replay and returns the next predicted clearance. In Manual, the board shows whether a flight still needs a clearance. The operator controls the time and runway.

The add-flight editor uses an immutable `FlightRequest` to preview a proposed flight. Only confirmation adds it to the live simulation. Flights added while the clock is paused can compete for the same slots on the next step.

## Flight lifecycle

```mermaid
stateDiagram-v2
    [*] --> SCHEDULED
    SCHEDULED --> INBOUND : Arrival enters
    SCHEDULED --> QUEUED : Departure ready
    SCHEDULED --> REFUELING : Low ground fuel
    REFUELING --> QUEUED : Refueled
    INBOUND --> DIVERTED : Insufficient fuel
    HOLDING --> DIVERTED : No slot in time
    DIVERTED --> [*]
    INBOUND --> HOLDING : Reach entry point
    HOLDING --> APPROACH : Tower assigns runway
    APPROACH --> DIVERTED : Fuel cannot cover remaining approach
    APPROACH --> VACATING : Touchdown
    VACATING --> COMPLETED : Runway cleared
    QUEUED --> REFUELING : Insufficient fuel
    QUEUED --> TAKING_OFF : Tower assigns runway
    TAKING_OFF --> REFUELING : Fuel below required reserve
    TAKING_OFF --> COMPLETED : Departure complete
    COMPLETED --> [*]
```

`Flight.Phase` models the steps of a trip. A flight can enter `HOLDING` or `QUEUED` and receive clearance in the same second. Emergency status is independent of phase. Clearing a manual declaration leaves an active low-fuel alert in place.

When a fuel edit makes touchdown impossible during an approach, the flight diverts. When a departure loses its required reserve during the takeoff roll, it returns for refueling. In either case, `Runway.cancel` releases the reservation and counts only the time already used.

### Motion on the radar

The incoming path joins a circular hold along its tangent. At clearance, `FlightPath` uses the aircraft's position and heading to compare left and right turns at both ends of the approach. It joins the turns with a tangent segment and chooses the shortest valid route. A straight final aligns the aircraft with the runway. The end speed matches the beginning of the ground roll. The aircraft then slows down and turns off the runway.

A departure curves from the apron onto the centerline, accelerates along it and turns away as it climbs. Both the radar and the conflict detector call `Flight.position`. The animation interpolates fractional seconds between simulation decisions.

## How the tower decides

```mermaid
sequenceDiagram
    participant E as SimulationEngine
    participant T as ControlTower
    participant P as FuelAwarePolicy
    participant R as Runway
    participant F as Flight
    participant C as ConflictDetector
    E->>E: Update flights and release runways
    E->>T: dispatch
    T->>T: Divert infeasible arrivals
    alt Manual
        E->>T: Request advice for the operator
        T-->>E: Suggest a flight or keep a runway free
        opt Operator chooses a ready flight and a free runway
            E->>T: Validate and clear the chosen flight
            T->>R: reserve
            R->>F: clear
        end
    else Auto
      loop While a runway and eligible flight exist
        T->>P: select ready flights
        P-->>T: Flight and reason
        alt Protect inbound with limited fuel
            T-->>E: Hold slot and log reason
        else Issue clearance
            T->>R: reserve selected flight
            R->>F: clear
            R-->>T: Confirm reservation
            T-->>E: Log decision
        end
      end
    end
    E->>C: check next 20 seconds
    opt Conflict predicted and alternative available
        C->>F: changeLevel
        C-->>E: Log resolution
    end
```

### Automatic and manual clearances

`ControlTower.suggest` returns a flight, a runway, a reason and a flag indicating whether to hold the runway open. Auto acts on the advice and evaluates the remaining traffic again. Manual shows the recommendation and waits for the operator to choose. `clearanceIssue` checks the mode, shift, flight readiness, fuel and runway occupancy before `clearFlight` reserves a runway.

The controller computes an arrival's **waiting margin** by subtracting the approach duration from its remaining fuel time. It prioritizes arrivals that have a low-fuel alert or cannot wait for another operation. Among those arrivals, the smallest margin comes first. Declared emergencies take priority over routine requests. Routine traffic follows readiness time, with schedule order breaking ties. If both runways are available, the tower prefers 09R for arrivals and 09L for departures.

### Priority One walkthrough

| Time | What happens in Auto |
| --- | --- |
| `01:40` | NG214 has 60 seconds of fuel and needs 40 to land. Giving both runways to departures would delay it by at least 25 seconds. The tower assigns NG214 to 09R and SC118 to 09L. |
| `02:05` | SC118 clears 09L. Cargo flight CG702 begins takeoff. |
| `02:20` | NG214 touches down with 20 seconds of fuel. The runway stays occupied for 10 more seconds. |
| `02:30` | NG214 clears 09R and NA306 starts its approach. The score reaches 325. |
| `02:35` | CG702 frees 09L for SC505. |
| `03:20` | Six flights have completed, including one emergency. The score is 625, with mean waiting time around 4.7 seconds. Runway use is 40% on 09L and 75% on 09R. |

### Why a runway can stay empty

In First Shift, change CA847 to 135 units of fuel at second 5. A cargo aircraft burns 1.5 units per second, so it has 90 seconds left. It becomes ready at second 40 and needs 45 seconds to land. Starting its approach then leaves 10 seconds of fuel.

If SK340 uses the runway from second 25 to second 75, CA847 cannot touch down until second 120. Its fuel runs out at second 95. The tower keeps the runway free for 15 seconds. `heldFor` reports the protected flight, while the utilization calculation excludes that idle time.

### Manual comparison

In Custom traffic, choose **Try example**. Auto predicts these start times before the clock moves.

| Flight | Initial condition | Clearance | Reason |
| --- | --- | --- | --- |
| SC201 | Routine departure | `01:15` | Waits for the low-fuel arrival and emergency departure. |
| MED7 | Emergency departure | `00:50` | Takes off after NG80 vacates the runway. |
| NG80 | Passenger arrival with 55 fuel units | `00:00` | Only 15 seconds of waiting margin remain. |
| CG11 | Cargo departure with 40 fuel units | `01:40` | Spends the first 30 seconds refueling, then waits its turn. |

The unedited example finishes at `02:10` with 450 points. In Manual, choosing MED7 first causes NG80 to divert. The warning under the radar explains the consequence before you issue clearance.

### Conflict detection

In Rush Hour, NA201 and NA202 initially share level 2. The detector looks 20 seconds ahead for a distance under 34 radar coordinates between flights at the same level. At second 14 it moves NA202 to level 1 after checking other traffic. Only inbound and holding aircraft can change levels. If all six levels are unavailable, the system logs a warning. The detector tracks each pair until it separates, so one continuous violation produces one penalty.

## Object-oriented design

| Concept | Implementation |
| --- | --- |
| Encapsulation | A runway checks ownership and readiness before reserving or releasing a flight. |
| Abstraction | The abstract `Aircraft` class defines the operations that each aircraft type must implement. |
| Inheritance | `PassengerAircraft` and `CargoAircraft` extend `Aircraft`. |
| Polymorphism | The same call to `takeoffSeconds()` returns 25 for passenger aircraft and 30 for cargo aircraft. |
| Composition | Each `SimulationEngine` owns its tower, detector, flights and runways. |
| Strategy | `ControlTower` accepts a `SchedulingPolicy`. A different policy can change flight selection without changing the radar. |
| Collections | Lists preserve event order. Sets track active conflict pairs. A map caches predicted slots. |
| Exception handling | Invalid input is rejected before a clearance is issued. A failed load leaves the current shift intact. |

## Time, persistence and testing

`AnimationTimer` converts elapsed display time into complete simulation seconds. Each call to `step()` advances the model by one second. Display speed changes how often steps occur without changing the order of decisions.

`restart()` creates an independent engine using the original scenario and the selected control mode. The new shift gets fresh flights, runways, events and scores. The internal `replay()` method reconstructs the shift with its recorded commands for forecasting.

`SessionStore` writes version 4 JSON with the scenario, starting mode, elapsed second and an ordered list of inputs. Each input represents one addition, fuel change, emergency change, mode switch or manual clearance. Loading applies commands in their original order, including several commands issued during the same second. Versions 1–3 load in Auto. Only explicit saves write to `~/.skycontrol/shift.json`.

Run `./gradlew test` to execute the JUnit suite. The five test classes cover scheduling, conflict detection, custom traffic, live edits, mode changes, persistence and motion. The heading continuity test checks 12 entry directions, 12 clearance times and both runways for a total of 288 combinations.
