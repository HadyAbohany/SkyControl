package skycontrol.ui;

import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.util.Duration;
import javafx.geometry.*;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import skycontrol.domain.*;
import skycontrol.simulation.*;
import skycontrol.storage.SessionStore;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;

import static skycontrol.domain.Flight.Phase.*;

public final class SkyControlApp extends Application {
    private static final int PREVIEW_START = 100;
    private final SessionStore saves = new SessionStore(
        Path.of(System.getProperty("user.home"), ".skycontrol", "shift.json"));
    private SimulationEngine engine;
    private Flight selected;
    private final RadarView radar = new RadarView(this::selectFlight);
    private final TrafficBoard board = new TrafficBoard(this::selectFlight);
    private final VBox controls = new VBox(7);
    private final TextField fuelInput = new TextField();
    private final Button emergency = button("Declare emergency", this::toggleEmergency);
    private final Button clearFocus = button("×", () -> selectFlight(null));
    private final Label selectionHint = label("Click a plane or flight row to edit it", "sub");
    private final StackPane layers = new StackPane();
    private final BorderPane root = new BorderPane();
    private final VBox empty = new VBox(12);
    private final Button add = button("+ Add flight", this::addFlight);
    private boolean editing;
    private final Label toast = label("", "toast");
    private final PauseTransition dismiss = new PauseTransition(Duration.seconds(3));
    private final Label clock = label("", "metric"), count = label("", "metric"), score = label("", "metric");
    private final Label mode = label("", "mode"), name = label("", "flight"), status = label("", "amber");
    private final Label phase = label("", "sub"), fuel = label("", "value"), eta = label("", "value");
    private final Label etaTitle = label("To touchdown", "sub");
    private final Label queue = label("", "sub"), message = label("", "decision"), hint = label("", "sub");
    private final VBox history = new VBox(10), report = new VBox(12);
    private final RunwayPanel strips = new RunwayPanel(this::clearRunway);
    private final ToggleButton auto = new ToggleButton("Auto"), manual = new ToggleButton("Manual");
    private final Label runwayTitle = label("Runways", "heading");
    private final ScrollPane scroll = new ScrollPane(history);
    private final ComboBox<Scenario> scenarios = new ComboBox<>();
    private final Button pause = button("Pause", this::togglePause);
    private final Button restart = button("Restart", this::restart);
    private final Button speed = button("4×", this::cycleSpeed);
    private boolean paused;
    private int rate = 4, logged;
    private double fraction;
    private long lastFrame;
    private final AnimationTimer timer = new AnimationTimer() {
        @Override public void handle(long nanos) {
            if (lastFrame == 0) lastFrame = nanos;
            if (nanos - lastFrame < 16_000_000) return;
            double seconds = (nanos - lastFrame) / 1_000_000_000.0;
            lastFrame = nanos;
            if (!paused && !engine.finished()) {
                fraction += Math.min(seconds, .5) * rate;
                if (fraction >= 1) {
                    while (fraction >= 1 && !engine.finished()) {
                        engine.step();
                        fraction--;
                    }
                    refresh();
                }
            }
            radar.draw(engine, fraction);
        }
    };

    @Override public void start(Stage stage) {
        scenarios.getItems().setAll(Scenario.values());
        scenarios.setValue(Scenario.PRIORITY_ONE);
        scenarios.setOnAction(e -> {
            if (engine != null && scenarios.getValue() != engine.scenario())
                display(new SimulationEngine(scenarios.getValue(), engine.manual()));
        });
        root.setTop(header());
        var zoom = row(5, button("−", () -> radar.setZoom(-.15)),
            button("1:1", () -> radar.setZoom(0)), button("+", () -> radar.setZoom(.15)));
        zoom.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        zoom.getStyleClass().add("zoom");
        StackPane.setAlignment(zoom, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(zoom, new Insets(12));
        report.setAlignment(Pos.CENTER);
        report.getStyleClass().add("report");
        report.setMaxSize(440, Region.USE_PREF_SIZE);
        empty.setAlignment(Pos.CENTER);
        empty.getStyleClass().add("report");
        empty.setMaxSize(460,Region.USE_PREF_SIZE);
        empty.getChildren().addAll(label("Build your traffic", "title"),
            label("One runway   /   Custom traffic", "sub"),
            label("Add your own flights or try a four-flight shift.", "sub"),
            row(10, spacer(), button("+ Add flight",this::addFlight), button("Try example",this::example), spacer()));
        mode.getStyleClass().add("live-badge");
        mode.setMouseTransparent(true);
        StackPane.setAlignment(mode, Pos.TOP_LEFT);
        StackPane.setMargin(mode, new Insets(13));
        var scope = new StackPane(radar, mode, zoom, report, empty);
        VBox.setVgrow(scope,Priority.ALWAYS);
        root.setCenter(new VBox(scope,board));
        root.setRight(sidebar());
        root.setBottom(footer());
        toast.setVisible(false);
        toast.setMouseTransparent(true);
        StackPane.setAlignment(toast,Pos.TOP_CENTER);
        StackPane.setMargin(toast,new Insets(82,0,0,0));
        dismiss.setOnFinished(e -> toast.setVisible(false));
        layers.getChildren().addAll(root,toast);
        var scene = new Scene(layers, 1220, 770);
        scene.getStylesheets().add(getClass().getResource("/tower.css").toExternalForm());
        scene.setOnKeyPressed(e -> {
            if (editing || scenarios.isShowing()) return;
            if (e.getCode() == KeyCode.ESCAPE) { selectFlight(null); return; }
            if (scene.getFocusOwner() instanceof TextInputControl) return;
            if (e.getCode() == KeyCode.A) addFlight();
            if (e.getCode() == KeyCode.SPACE) togglePause();
            if (e.getCode() == KeyCode.R) restart();
            if (e.getCode() == KeyCode.S) cycleSpeed();
            if (e.getCode() == KeyCode.M) changeMode(!engine.manual());
        });
        display(SimulationEngine.at(Scenario.PRIORITY_ONE, PREVIEW_START));
        stage.setTitle("SkyControl  •  Air Traffic Simulator");
        stage.setScene(scene);
        stage.setMinWidth(1010);
        stage.setMinHeight(670);
        stage.show();
        timer.start();
    }

    @Override public void stop() { timer.stop(); }

    private HBox header() {
        var logo = label("✈", "logo");
        var title = label("SkyControl", "title");
        add.getStyleClass().add("primary");
        add.setId("addFlight");
        var group = new ToggleGroup();
        for (var b : new ToggleButton[]{auto, manual}) {
            b.setFocusTraversable(false);
            b.setToggleGroup(group);
            b.setOnAction(event -> changeMode(b == manual));
        }
        manual.setId("manualMode");
        auto.setId("autoMode");
        manual.setTooltip(new Tooltip("Issue landing and takeoff clearances yourself (M)"));
        auto.setTooltip(new Tooltip("Let the tower choose the next flight and runway (M)"));
        var modes = row(2, auto, manual);
        modes.getStyleClass().add("modes");
        var bar = row(12, logo, title, spacer(), modes, scenarios, add, spacer(),
            metric("Elapsed", clock), metric("Flights", count), metric("Score", score));
        bar.getStyleClass().add("header");
        score.getStyleClass().add("mint");
        return bar;
    }

    private VBox sidebar() {
        emergency.setId("liveEmergency");
        emergency.setMaxWidth(Double.MAX_VALUE);
        emergency.getStyleClass().add("emergency-action");
        clearFocus.getStyleClass().add("close-selection");
        clearFocus.setAccessibleText("Clear flight selection");
        fuelInput.setId("liveFuel");
        fuelInput.setPromptText("Fuel units (0–3000)");
        fuelInput.setOnAction(e -> changeFuel());
        HBox.setHgrow(fuelInput,Priority.ALWAYS);
        var setFuel = button("Set fuel", this::changeFuel);
        setFuel.setId("setFuel");
        controls.getStyleClass().add("live-controls");
        controls.getChildren().addAll(emergency, row(8, fuelInput, setFuel));
        var focus = new VBox(7, row(8, name, spacer(), status, clearFocus), phase,
            row(20, metric("Fuel left", fuel), spacer(), new VBox(3, etaTitle, eta)), controls, selectionHint);
        var runways = new VBox(8, runwayTitle, strips, queue);
        var log = new VBox(10, label("Decision log", "heading"), scroll);
        for (var box : new VBox[]{focus, runways, log}) box.getStyleClass().add("section");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinHeight(50);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        VBox.setVgrow(log, Priority.ALWAYS);
        var panel = new VBox(focus, runways, log);
        panel.setPrefWidth(352);
        panel.setMinWidth(342);
        panel.getStyleClass().add("sidebar");
        return panel;
    }

    private HBox footer() {
        var summary = new VBox(4, message, hint);
        summary.setAlignment(Pos.CENTER_LEFT);
        summary.getStyleClass().add("brief");
        summary.setPrefWidth(400);
        summary.setMinWidth(0);
        hint.setWrapText(true);
        hint.setMinHeight(Region.USE_PREF_SIZE);
        message.setId("briefTitle");
        hint.setId("briefDetail");
        pause.getStyleClass().add("transport");
        pause.setTooltip(new Tooltip("Pause or resume (Space)"));
        speed.setTooltip(new Tooltip("Cycle speed (S)"));
        restart.setTooltip(new Tooltip("Start fresh in this mode (R)"));
        add.setTooltip(new Tooltip("Add a flight (A)"));
        HBox.setHgrow(summary, Priority.ALWAYS);
        var bar = row(10, summary, pause, speed, restart,
            button("Save", () -> storage(true)), button("Load", () -> storage(false)));
        bar.getStyleClass().add("footer");
        return bar;
    }

    private void display(SimulationEngine newEngine) {
        engine = newEngine;
        clearSelection();
        board.reset();
        radar.setZoom(0);
        dismiss.stop();
        toast.setVisible(false);
        scenarios.setValue(engine.scenario());
        paused = engine.empty();
        lastFrame = 0;
        fraction = 0;
        logged = 0;
        history.getChildren().clear();
        report.setVisible(false);
        refresh();
    }

    private void restart() { display(engine.restart()); }

    private void changeMode(boolean chooseManual) {
        if (engine.finished()) return;
        if (engine.manual() != chooseManual) {
            engine.setManual(chooseManual);
            notice(chooseManual ? "Manual · Select a flight, then a runway" : "Auto · The tower now issues clearances");
        }
        refresh();
    }

    private void clearRunway(Runway runway) {
        String issue = engine.clearanceIssue(selected, runway);
        if (!issue.isEmpty()) { notice(issue); return; }
        engine.clearFlight(selected, runway);
        notice(selected.id() + (selected.arrival() ? " cleared to land on " : " cleared for takeoff on ") + runway.id());
        refresh();
    }

    private void clearSelection() {
        selected = null;
        radar.select(null);
        fuelInput.clear();
        if (fuelInput.isFocused()) root.requestFocus();
    }

    private void selectFlight(Flight flight) {
        if (editing || engine.finished()) return;
        if (flight != null && (!engine.flights().contains(flight) || !flight.active())) return;
        clearSelection();
        selected = flight;
        radar.select(flight);
        refresh();
    }

    private void toggleEmergency() {
        if (selected == null) return;
        var previous = engine.slot(selected);
        engine.setEmergency(selected, !selected.declared());
        showResponse(previous, selected.declared() ? "Emergency declared" : "Emergency cleared");
    }

    private void changeFuel() {
        if (selected == null) return;
        int units;
        try {
            units = Integer.parseInt(fuelInput.getText().strip());
            if (units < 0 || units > 3000) throw new NumberFormatException();
        } catch (NumberFormatException invalid) {
            notice("Enter a whole number from 0 to 3000 fuel units");
            fuelInput.requestFocus();
            fuelInput.selectAll();
            return;
        }
        var previous = engine.slot(selected);
        engine.setFuel(selected, units);
        fuelInput.clear();
        root.requestFocus();
        showResponse(previous, "Fuel set to " + units + " units");
    }

    private void showResponse(SimulationEngine.Slot before, String change) {
        var after = engine.slot(selected);
        String result;
        if (selected.phase() == DIVERTED) result = "Diverted";
        else if (engine.manual() && selected.runway() == null) result = selected.ready() ? "Awaiting clearance" : "Not ready yet";
        else if (after.second() == Integer.MAX_VALUE) result = after.runway();
        else if (selected.phase() == REFUELING) result = "Refueling · Slot " + time(after.second());
        else if (selected.runway() != null) result = "Keeping " + selected.runway().id();
        else if (!before.equals(after) && before.second() != Integer.MAX_VALUE)
            result = time(before.second()) + " → " + time(after.second()) + " on " + after.runway();
        else result = after.runway() + " at " + time(after.second());
        if (selected.airborne() && selected.lowFuel()) result += " · Low fuel";
        notice(selected.id() + " · " + change + " · " + result);
        refresh();
    }

    private void addFlight() {
        if (editing) return;
        editing = true;
        boolean newShift = engine.finished();
        boolean resume = !paused && !newShift;
        SimulationEngine target = newShift ? new SimulationEngine(Scenario.CUSTOM, engine.manual()) : engine;
        paused = true;
        refresh();
        var shade = new StackPane();
        shade.getStyleClass().add("shade");
        var editor = new FlightEditor(target, newShift, request -> {
            target.addFlight(request);
            if (target != engine) display(target);
            paused = true;
            refresh();
        }, () -> {
            layers.getChildren().remove(shade);
            root.setDisable(false);
            editing = false;
            paused = !resume && !engine.finished();
            lastFrame = 0;
            refresh();
            root.requestFocus();
        });
        shade.getChildren().add(editor);
        toast.setVisible(false);
        root.setDisable(true);
        layers.getChildren().add(shade);
        editor.focusInput();
    }

    private void example() {
        var type = FlightRequest.Type.PASSENGER;
        var out = FlightRequest.Direction.DEPARTURE;
        var in = FlightRequest.Direction.ARRIVAL;
        engine.addFlight(new FlightRequest(0,"SC201",out,type,150,false,0));
        engine.addFlight(new FlightRequest(0,"MED7",out,type,150,true,0));
        engine.addFlight(new FlightRequest(0,"NG80",in,type,55,false,0));
        engine.addFlight(new FlightRequest(0,"CG11",out,FlightRequest.Type.CARGO,40,false,0));
        refresh();
    }

    private void storage(boolean saving) {
        try {
            if (saving) saves.save(engine);
            else display(saves.load());
            notice(saving ? "Shift saved at " + time(engine.now()) : "Saved shift restored");
        } catch (IOException ex) {
            notice(saving ? "Could not save this shift" : "No valid saved shift found");
        }
    }

    private void notice(String text) {
        toast.setText(text);
        toast.setVisible(true);
        dismiss.playFromStart();
    }

    private void togglePause() {
        if (engine.empty()) { addFlight(); return; }
        if (engine.finished()) { restart(); return; }
        paused = !paused;
        lastFrame = 0;
        refresh();
    }

    private void cycleSpeed() {
        rate = rate == 4 ? 1 : rate * 2;
        speed.setText(rate + "×");
    }

    private void refresh() {
        int now = engine.now();
        boolean done = engine.finished();
        if (selected != null && (done || !selected.active())) clearSelection();
        clock.setText(time(now));
        count.setText((engine.completed() + engine.diverted()) + " / " + engine.flights().size());
        score.setText(String.valueOf(engine.score()));
        mode.setText(done ? "SHIFT ENDED" : paused ? "Ⅱ   PAUSED" : "●   LIVE");
        mode.setStyle(paused || done ? "-fx-text-fill:#ffca85;" : "");
        auto.setSelected(!engine.manual());
        manual.setSelected(engine.manual());
        auto.setDisable(done);
        manual.setDisable(done);
        empty.setVisible(engine.empty());
        pause.setDisable(engine.empty());
        pause.setText(done ? "New shift" : paused ? (now == 0 ? "Start" : "Resume") : "Pause");
        restart.setVisible(!done);
        restart.setManaged(!done);
        boolean pinned = selected != null;
        controls.setVisible(pinned);
        controls.setManaged(pinned);
        clearFocus.setVisible(pinned);
        clearFocus.setManaged(pinned);
        selectionHint.setVisible(!pinned && !done && !engine.empty());
        selectionHint.setText(engine.manual() ? "Select a flight to issue a clearance" : "Click a plane or flight row to edit it");
        selectionHint.setManaged(selectionHint.isVisible());
        if (pinned) emergency.setText(selected.declared() ? "Clear emergency" : "Declare emergency");
        var advice = engine.manual() ? engine.suggestion() : null;
        var focus = pinned ? selected : advice != null ? advice.flight() : engine.flights().stream()
            .filter(f -> !f.ended() && f.phase() != SCHEDULED)
            .min(Comparator.comparingInt((Flight f) -> f.airborne() && f.lowFuel() ? 0 :
                f.declared() ? 1 : f.airborne() ? 2 : 3).thenComparingInt(f -> f.fuelLeft(now))).orElse(null);
        name.setText(focus == null ? "Nile Gate" : focus.id());
        status.setText(focus == null ? "" : focus.lowFuel() && focus.airborne() ?
            (focus.declared() ? "⚠ Both alerts" : "⚠ Low fuel") :
            focus.declared() ? "⚠ Emergency" : "");
        phase.setText(focus == null ? (done ? engine.result() : "Monitoring traffic")
            : focus.aircraft().type() + "  ·  " + phaseText(focus));
        fuel.setText(focus == null ? "—" : focus.fuelLeft(now) + " s");
        updateCountdown(focus, now);
        board.refresh(engine, selected);
        runwayTitle.setText(engine.manual() && !done ? "Runway clearances" : "Runways");
        strips.update(engine, selected);
        var waiting = engine.departureQueue().stream().map(Flight::id).toList();
        queue.setText("Departure queue    " + (waiting.isEmpty() ? "Empty" : String.join("  ", waiting)));
        queue.setMaxWidth(294);
        queue.setTooltip(waiting.isEmpty() ? null : new Tooltip(String.join("  ",waiting)));
        while (logged < engine.events().size()) {
            var event = engine.events().get(logged++);
            String[] parts = event.message().split(" · ", 2);
            var lines = new VBox(3);
            for (int i = 0; i < parts.length; i++) {
                var detail = label(parts[i], i == 0 ? "event" : "event-detail");
                detail.setWrapText(true);
                detail.setMaxWidth(236);
                lines.getChildren().add(detail);
            }
            var item = row(12, label(time(event.second()), "timestamp"), lines);
            item.setAlignment(Pos.TOP_LEFT);
            history.getChildren().add(0,item);
            scroll.setVvalue(0);
        }
        var brief = TowerBrief.describe(engine, selected, focus);
        message.setText(brief.title());
        hint.setText(brief.detail());
        message.setStyle(brief.warning() ? "-fx-text-fill:#ffbf69;" : "");
        message.getParent().setStyle(brief.warning() ? "-fx-border-color:#ffbf69;" : "");
        if (done) showReport();
    }

    private void updateCountdown(Flight f, int now) {
        if (f == null) {
            etaTitle.setText("Runway");
            eta.setText("—");
        } else if (f.phase() == APPROACH) {
            etaTitle.setText("To touchdown");
            eta.setText((f.touchdown() - now) + " s");
        } else if (f.runway() != null) {
            etaTitle.setText("Runway clears in");
            eta.setText(f.runway().remaining(now) + " s");
        } else if (!f.ready()) {
            etaTitle.setText("Ready in");
            eta.setText((f.readyAt() - now) + " s");
        } else {
            etaTitle.setText(f.arrival() ? "Can wait" : "Takeoff time");
            eta.setText((f.arrival() ? Math.max(0, f.margin(now)) : f.occupancy()) + " s");
        }
    }

    private String phaseText(Flight f) {
        return switch (f.phase()) {
            case VACATING -> "Vacating " + f.runway().id();
            case APPROACH -> "Final approach to " + f.runway().id();
            case HOLDING -> "Holding  ·  Level " + f.level();
            case REFUELING -> "Refueling  ·  " + (f.readyAt() - engine.now()) + "s left";
            case QUEUED -> "Waiting for takeoff";
            case TAKING_OFF -> (f.departureProgress(engine.now()) < .22 ? "Lining up on " :
                f.departureProgress(engine.now()) < .77 ? "Takeoff roll on " : "Climbing from ") + f.runway().id();
            default -> "Inbound  ·  Level " + f.level();
        };
    }

    private void showReport() {
        long arrivals = engine.flights().stream().filter(f -> f.arrival() && f.phase() == COMPLETED).count();
        report.getChildren().setAll(label(engine.result(), "title"),
            label(engine.completed() + " completed   ·   " + engine.score() + " points", "mode"),
            label("Arrivals  " + arrivals + "     Departures  " + (engine.completed() - arrivals), "sub"),
            label("Emergencies handled   " + engine.rescued(), "value"),
            label("Diverted   " + engine.diverted() + "     Added flights   " + engine.additions().size(), "sub"),
            label("Conflicts resolved   " + engine.resolved() + "     Violations   " + engine.violations(), "sub"),
            label(String.format(Locale.ROOT, "Average wait   %.1f seconds", engine.averageWait()), "sub"));
        for (Runway r : engine.runways()) {
            report.getChildren().add(label(r.id() + " utilization   " +
                100 * r.usedSeconds(engine.now()) / Math.max(1, engine.now()) + "%", "sub"));
        }
        report.setVisible(true);
    }

    static String time(int t) { return String.format(Locale.ROOT, "%02d:%02d", t/60, t%60); }
    private static Label label(String text, String style) {
        var l = new Label(text);
        l.getStyleClass().add(style);
        return l;
    }
    private static VBox metric(String title, Label value) {
        var box = new VBox(3, label(title, "sub"), value);
        box.setMinWidth(79);
        return box;
    }
    private static Button button(String text, Runnable action) {
        var b = new Button(text);
        b.setFocusTraversable(false);
        b.setOnAction(e -> action.run());
        return b;
    }
    private static Region spacer() {
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }
    private static HBox row(double gap, javafx.scene.Node... children) {
        var box = new HBox(gap, children);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }
}
