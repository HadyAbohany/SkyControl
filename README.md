# SkyControl

**An air traffic control simulator built with Java and JavaFX for an Advanced Object-Oriented Programming course.**

Run the tower at Nile Gate, a fictional airport. Watch the automatic controller assign runways, or take over and issue landing and takeoff clearances yourself. Change a flight's fuel or declare an emergency while the radar is running to see how the tower changes its plan.

[Watch the 45-second demo](docs/SkyControl-demo.mp4) · [Explore the UML diagrams](docs/design.md) · [Download the offline guide](SkyControl.html)

![SkyControl radar showing NG214 landing on runway 09R with 60 seconds of fuel while SC118 lines up on 09L](docs/radar.png)

## Run the simulator

Install **JDK 21 or 25** and open a terminal in the project folder. The Gradle wrapper downloads Gradle 9.2.0, JavaFX 21.0.6 and the other dependencies on the first build. You can also open `build.gradle` in IntelliJ IDEA and run the Gradle `run` task.

| Task | macOS or Linux | Windows PowerShell |
| --- | --- | --- |
| Start SkyControl | `./gradlew run` | `.\gradlew.bat run` |
| Run the tests | `./gradlew test` | `.\gradlew.bat test` |
| Build a local distribution | `./gradlew installDist` | `.\gradlew.bat installDist` |

The distribution in `build/install/SkyControl` includes a launcher and libraries for the build platform. It requires Java. To browse the screenshots and diagrams without running the simulator, open the downloaded `SkyControl.html` in a browser.

## Try a runway decision

Two flights need the same runway. **MED7** has declared an emergency. **NG80** has 55 seconds of fuel and needs 40 seconds to land. Should MED7 take off first?

1. Select **Manual**, choose **Custom traffic**, then click **Try example**. Leave the clock paused.
2. Select **MED7**. The warning below the radar explains that takeoff takes 25 seconds. NG80 can wait only 15 seconds.
3. Select **NG80** and click **Land 09L**, then **Start**. NG80 touches down after 40 seconds and clears the runway 10 seconds later.
4. Select **MED7** and click **Take off 09L**. Switch to **Auto** to let the tower handle the rest.

To compare outcomes, restart the example in Manual and clear MED7 first. NG80 now needs 65 seconds to wait and land. The simulator diverts it and records the reason in the decision log.

## Control the tower

In **Auto**, the tower checks fuel, emergency status, readiness and runway availability before each clearance. In **Manual**, the tower offers advice and you choose the flight, runway and clearance time. Leave a flight unassigned to keep it waiting. Switching modes preserves active clearances. Flight paths, fuel use, conflict monitoring and automatic diversions continue in both modes.

| Control | Action |
| --- | --- |
| **Auto / Manual** or `M` | Switch control modes during a shift. |
| Click a plane, callsign or active flight row | Inspect the flight, edit its fuel or declare an emergency. |
| **Land** or **Take off** | Issue a manual clearance on a free runway once the flight is ready. |
| **+ Add flight** or `A` | Pause the clock to add one or more flights. |
| **Pause** or `Space` | Pause or resume. You can issue clearances while paused. |
| Speed button or `S` | Cycle through 1×, 2× and 4×. |
| Scroll wheel, **+**, **−**, **1:1** | Zoom the radar or reset its scale. |
| `Esc` or click empty radar space | Return to automatic flight tracking. |
| **Restart** or `R` | Start the current scenario from zero in the selected mode. |
| **Save / Load** | Save one shift locally or restore it at the same simulation second. |

**Read the radar.** Green tracks are arrivals, blue tracks are departures and amber marks emergencies. Dots show past positions. Dashed lines show the projected route. The white ring marks your selection. The traffic board lists flights that overlap on the radar and departures waiting on the ground.

## Add and edit flights

Use **Add another** to enter several flights at the same simulation time. The clock resumes when you close the editor if it was running before you opened it.

| Field | Behavior |
| --- | --- |
| Direction | Choose arrival or departure. |
| Aircraft | Passenger aircraft consume 1 fuel unit per second. Cargo aircraft consume 1.5. |
| Flight number | Accept the suggestion or enter 2–7 letters and digits, starting with a letter. Each flight number is unique within a shift. |
| Fuel units | Enter 1–3000 units for a new flight. Use **Set fuel** to replace the remaining amount on an active flight with 0–3000 units. |
| Ready in | Choose a delay of 0–120 seconds. Inbound aircraft burn fuel during the delay. Departures wait on the ground. |
| Emergency | Declare or clear an emergency in either direction. An airborne arrival with 60 seconds of fuel or less also triggers an independent low-fuel alert. |
| Forecast | Auto predicts a runway and clearance time. Manual shows readiness and the available fuel margin. |

**Try a live edit.** In **First Shift**, use 1× speed and set cargo flight `CA847` to 135 units at `00:05`. Its fuel now lasts 90 seconds. The planned clearance moves from `01:15` to `00:40`. At `00:25`, the tower keeps the runway free for 15 seconds. Giving `SK340` the runway first would leave CA847 short of fuel by 25 seconds.

## Scenarios

| Scenario | Traffic | Runways | Time limit | What to watch |
| --- | --- | --- | --- | --- |
| Priority One | 3 arrivals, 3 departures | 2 | 6 min | A low-fuel arrival competes with two departures. |
| First Shift | 2 arrivals, 1 departure | 1 | 5 min | A fuel edit can change the landing order. |
| Rush Hour | 5 arrivals, 3 departures | 2 | 8 min | The tower predicts a crossing and changes a flight level. |
| Custom traffic | User-defined | 1 | 20 min | Compare manual and automatic scheduling on the same example. |

SkyControl opens at `01:40` in **Priority One** at 4× speed. **Restart** and **New shift** start from `00:00` with the original schedule. Custom traffic starts empty. Added flights, edits, clearances, scores and log entries belong to one shift. **Load** restores the saved shift from `~/.skycontrol/shift.json`. Each save replaces the previous one.

## Simulation rules and results

- A passenger arrival needs 40 seconds to land and 10 to clear the runway. A cargo arrival needs 45 and 15. The tower diverts an arrival if it cannot reach touchdown in time.
- Passenger takeoff takes 25 seconds and cargo takeoff takes 30. Both require a 30-second fuel reserve. A departure with insufficient fuel refuels for 30 seconds. Reducing fuel during takeoff can stop the attempt and release the runway.
- The controller checks the next 20 seconds for same-level conflicts and tries another level for an eligible flight. A continuous separation violation counts once.
- Each completed flight earns 100 points. A completed emergency earns 25 extra points. Each separation violation costs 50 points. Diverted flights earn no points.
- A shift ends when all flights finish or divert, or when time runs out. The report includes waiting time, runway use, emergencies, conflicts and score.

The airport, aircraft performance, separation distances and timing rules are simplified for classroom experiments.

## Project structure

| Path | Responsibility |
| --- | --- |
| `src/main/java/skycontrol/domain` | Aircraft, flights, runway ownership, positions and paths |
| `src/main/java/skycontrol/simulation` | Simulation clock, scenarios, tower decisions and conflict detection |
| `src/main/java/skycontrol/ui` | JavaFX controls, flight editor, radar and decision explanations |
| `src/main/java/skycontrol/storage` | Local JSON saves and replay |
| `src/test/java/skycontrol` | JUnit tests for scheduling, live edits, manual control, paths and persistence |

The [design guide](docs/design.md) explains the object model, flight state transitions and clearance sequence. The simulation engine can run independently of JavaFX.
