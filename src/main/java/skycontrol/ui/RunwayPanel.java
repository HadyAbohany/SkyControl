package skycontrol.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.*;
import skycontrol.domain.Flight;
import skycontrol.domain.Runway;
import skycontrol.simulation.SimulationEngine;

import java.util.function.Consumer;

/** Keep the buttons in place while the countdown changes under the mouse. */
final class RunwayPanel extends VBox {
    private final Consumer<Runway> clear;
    private SimulationEngine current;

    RunwayPanel(Consumer<Runway> clear) {
        super(6);
        this.clear = clear;
    }

    void update(SimulationEngine engine, Flight selected) {
        if (current != engine) {
            current = engine;
            getChildren().clear();
            for (Runway runway : engine.runways()) getChildren().add(new Strip(runway));
        }
        for (var node : getChildren()) ((Strip)node).update(selected);
    }

    private final class Strip extends HBox {
        private final Runway runway;
        private final Label state = new Label(), time = new Label();
        private final Button issue = new Button();
        private final Tooltip explanation = new Tooltip();

        Strip(Runway runway) {
            super(9);
            this.runway = runway;
            setAlignment(Pos.CENTER_LEFT);
            var name = new Label(runway.id());
            name.getStyleClass().add("runway");
            state.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(state, Priority.ALWAYS);
            issue.getStyleClass().add("clearance");
            issue.setId("clear" + runway.id());
            issue.setFocusTraversable(false);
            issue.setOnAction(e -> clear.accept(runway));
            issue.setTooltip(explanation);
            getChildren().addAll(name, state, time, issue);
        }

        void update(Flight selected) {
            Flight held = current.heldFor(runway);
            boolean free = runway.free() && held == null;
            state.setText(held != null ? "Held for " + held.id() : free ? "Available" : runway.owner().id());
            state.getStyleClass().setAll("label", held != null ? "amber" : free ? "mint" : "assigned");
            int seconds = held != null ? held.readyAt() - current.now() : runway.remaining(current.now());
            time.setText(free ? "" : seconds + " s");
            time.getStyleClass().setAll("label", "amber");
            boolean manual = current.manual() && !current.finished();
            issue.setManaged(manual);
            issue.setVisible(manual);
            if (manual) {
                String problem = current.clearanceIssue(selected, runway);
                issue.setText(!free ? "Busy" : selected == null ? "Select flight" :
                    selected.runway() != null ? "Assigned" : !selected.ready() ? "Not ready" :
                    (selected.arrival() ? "Land " : "Take off ") + runway.id());
                issue.setDisable(!problem.isEmpty());
                explanation.setText(problem.isEmpty() ? "Clear " + selected.id() + " on " + runway.id() : problem);
            }
        }
    }
}
