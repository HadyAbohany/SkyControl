package skycontrol.storage;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import skycontrol.simulation.*;

public final class SessionStore {
    private record Save(int version, Scenario scenario, Integer second, List<FlightRequest> additions,
                        List<SimulationEngine.Input> inputs, boolean startedManual) {}
    private final Gson gson = new Gson();
    private final Path file;

    public SessionStore(Path file) { this.file = file; }

    public void save(SimulationEngine engine) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        var data = new Save(4, engine.scenario(), engine.now(), null, engine.inputs(), engine.startedManual());
        Files.writeString(temp, gson.toJson(data));
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    public SimulationEngine load() throws IOException {
        try {
            Save save = gson.fromJson(Files.readString(file), Save.class);
            if (save == null || save.scenario == null || save.second == null)
                throw new IOException("Invalid or unsupported save");
            if (save.version == 1) return SimulationEngine.at(save.scenario, save.second);
            if (save.version == 2 && save.additions != null)
                return SimulationEngine.at(save.scenario, save.second, save.additions);
            if (save.version == 3 && save.inputs != null)
                return SimulationEngine.restore(save.scenario, save.second, save.inputs);
            if (save.version == 4 && save.inputs != null)
                return SimulationEngine.restore(save.scenario, save.second, save.startedManual, save.inputs);
            throw new IOException("Unsupported save version");
        } catch (RuntimeException ex) {
            // Gson wraps failed record validation in a RuntimeException.
            throw new IOException("Invalid save data", ex);
        }
    }
}
