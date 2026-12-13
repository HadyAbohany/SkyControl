package skycontrol.simulation;

import skycontrol.domain.Flight;
import skycontrol.domain.Runway;
import java.util.List;

public interface SchedulingPolicy {
    record Decision(Flight flight, String reason) {}
    Decision select(List<Flight> ready, List<Runway> runways, int now);
}
