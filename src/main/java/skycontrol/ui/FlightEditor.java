package skycontrol.ui;

import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import skycontrol.domain.Flight;
import skycontrol.simulation.FlightRequest;
import skycontrol.simulation.SimulationEngine;

import java.util.function.Consumer;

import static skycontrol.simulation.FlightRequest.Direction.*;
import static skycontrol.simulation.FlightRequest.Type.*;

/** In-window editor. All estimates run on a separate replay, never on the live tower. */
final class FlightEditor extends VBox {
    private final SimulationEngine shift;
    private final TextField id = new TextField(), fuel = new TextField("150"), delay = new TextField("0");
    private final ToggleButton arrival = new ToggleButton("Arrival");
    private final ToggleButton cargo = new ToggleButton("Cargo");
    private final CheckBox emergency = new CheckBox("Declare emergency");
    private final Label estimate = new Label(), detail = new Label(), conversion = new Label();
    private final Button add = new Button("Add flight"), another = new Button("Add another");
    private FlightRequest request;

    FlightEditor(SimulationEngine shift, boolean newShift, Consumer<FlightRequest> commit, Runnable close) {
        super(14);
        this.shift = shift;
        getStyleClass().add("editor");
        setMaxSize(484, USE_PREF_SIZE);
        var heading = new Label("Add flight");
        heading.getStyleClass().add("title");
        String context = newShift ? "New custom shift" : shift.scenario().toString();
        var contextLabel = new Label(context + "   ·   " + SkyControlApp.time(shift.now()) + "   ·   Clock paused");
        contextLabel.getStyleClass().add("sub");

        var movement = choice(arrival, new ToggleButton("Departure"));
        var aircraft = choice(new ToggleButton("Passenger"), cargo);
        var fields = new HBox(12, field("Flight number", id), field("Fuel units", fuel), field("Ready in (s)", delay));
        id.setId("callsign");
        fuel.setId("fuelInput");
        delay.setId("delay");
        emergency.setId("emergency");
        conversion.getStyleClass().add("sub");
        emergency.getStyleClass().add("emergency-check");
        var hint = new Label("Low arrival fuel is detected automatically, even when unchecked.");
        hint.getStyleClass().add("sub");
        hint.setWrapText(true);
        var prediction = new VBox(6, estimate, detail);
        prediction.getStyleClass().add("prediction");
        estimate.getStyleClass().add("heading");
        detail.setWrapText(true);
        detail.setMinHeight(36);
        detail.getStyleClass().add("event");

        Button cancel = new Button("Cancel");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> close.run());
        add.getStyleClass().add("primary");
        add.setDefaultButton(true);
        add.setId("confirmFlight");
        add.setOnAction(e -> {
            commit.accept(request);
            close.run();
        });
        another.setOnAction(e -> {
            commit.accept(request);
            cancel.setText("Done");
            emergency.setSelected(false);
            nextNumber();
        });
        var gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        var actions = new HBox(9, cancel, gap, another, add);
        actions.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(new VBox(3, heading, contextLabel), movement, aircraft, fields,
            conversion, new VBox(5, emergency, hint), prediction, actions);
        for (var input : new TextField[]{id, fuel, delay})
            input.textProperty().addListener((obs, old, value) -> preview());
        arrival.selectedProperty().addListener(obs -> preview());
        cargo.selectedProperty().addListener(obs -> preview());
        emergency.selectedProperty().addListener(obs -> preview());
        nextNumber();
    }

    private void nextNumber() {
        int serial = 201;
        while (shift.contains("SC" + serial)) serial++;
        id.setText("SC" + serial);
        focusInput();
    }

    void focusInput() {
        id.requestFocus();
        id.selectAll();
    }

    private HBox choice(ToggleButton left, ToggleButton right) {
        ToggleGroup group = new ToggleGroup();
        for (var b : new ToggleButton[]{left, right}) {
            b.setToggleGroup(group);
            b.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(b, Priority.ALWAYS);
        }
        left.setSelected(true);
        group.selectedToggleProperty().addListener((obs, old, selected) -> {
            if (selected == null) group.selectToggle(old);
        });
        return new HBox(6, left, right);
    }

    private VBox field(String title, TextField input) {
        var label = new Label(title);
        label.getStyleClass().add("sub");
        label.setLabelFor(input);
        var column = new VBox(6, label, input);
        HBox.setHgrow(column, Priority.ALWAYS);
        return column;
    }

    private void preview() {
        try {
            var type = cargo.isSelected() ? CARGO : PASSENGER;
            var direction = arrival.isSelected() ? ARRIVAL : DEPARTURE;
            var next = new FlightRequest(shift.now(), id.getText(), direction, type,
                Integer.parseInt(fuel.getText().strip()), emergency.isSelected(),
                Integer.parseInt(delay.getText().strip()));
            Flight projected = shift.forecast(next);
            request = next;
            int seconds = type.aircraft().endurance(next.fuel());
            conversion.setText(seconds + "s endurance   ·   " + type.aircraft().fuelPerSecond() + " units/s   ·   " +
                (direction == ARRIVAL ? type.aircraft().approachSeconds() + "s approach" :
                    (type.aircraft().takeoffSeconds()+30) + "s required for departure"));
            showPrediction(projected, seconds);
        } catch (IllegalArgumentException ex) {
            request = null;
            conversion.setText("Fuel 1–3000 units   ·   Ready in 0–120 seconds");
            estimate.setText("Check flight details");
            estimate.setStyle("-fx-text-fill:#ffb575;");
            detail.setText(ex instanceof NumberFormatException ? "Fuel and ready time must be whole numbers." : ex.getMessage());
        }
        add.setDisable(request == null);
        another.setDisable(request == null);
    }

    private void showPrediction(Flight flight, int seconds) {
        estimate.setStyle("-fx-text-fill:#66f4ce;");
        if (shift.manual()) {
            int readyIn = flight.readyAt() - shift.now();
            estimate.setText("Manual   ·   Ready at " + SkyControlApp.time(flight.readyAt()));
            int spare = seconds - readyIn - flight.aircraft().approachSeconds();
            if (flight.arrival() && spare < 0) {
                estimate.setText("Manual   ·   Too little fuel");
                estimate.setStyle("-fx-text-fill:#ffb575;");
                detail.setText("Even with a free runway, touchdown needs " + (-spare) + "s more fuel.");
            } else if (!flight.arrival() && readyIn > request.readyIn()) {
                detail.setText("Refueling adds 30s. Select this departure after refueling to clear it.");
            } else {
                detail.setText(flight.arrival() ? "You issue clearance. At most " + spare + "s to wait after arrival."
                    : "You issue clearance. Takeoff will occupy your chosen runway for " + flight.occupancy() + "s.");
            }
        } else if (flight.phase() == Flight.Phase.DIVERTED) {
            estimate.setStyle("-fx-text-fill:#ffb575;");
            estimate.setText("Forecast  ·  Divert");
            detail.setText("Not enough fuel to reach touchdown. The tower will divert this arrival and keep the shift running.");
        } else if (flight.clearedAt() < 0) {
            estimate.setText("Forecast  ·  Out of time");
            detail.setText("No clearance before this shift ends.");
        } else {
            estimate.setText("Forecast  ·  " + flight.runway().id() + " at " + SkyControlApp.time(flight.clearedAt()));
            int wait = flight.clearedAt() - shift.now();
            String reason = request.emergency() ? "Declared emergency" : "Normal priority";
            if (flight.arrival()) {
                if (flight.lowFuel()) reason = "Automatic low fuel alert";
                detail.setText(reason + ". Touchdown at " + SkyControlApp.time(flight.touchdown())
                    + " with " + (seconds - wait - flight.aircraft().approachSeconds()) + "s of fuel left.");
            } else {
                if (seconds < flight.aircraft().takeoffSeconds() + 30) reason = "30s refueling required";
                detail.setText(reason + ". Takeoff starts in " + wait + "s and occupies the runway for " + flight.occupancy() + "s.");
            }
        }
    }
}
