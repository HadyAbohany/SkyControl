package skycontrol.ui;

import javafx.geometry.Insets;
import javafx.scene.Cursor;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import skycontrol.domain.Flight;
import skycontrol.simulation.SimulationEngine;

import java.util.*;
import java.util.function.Consumer;

import static skycontrol.domain.Flight.Phase.*;

/** Shows every active flight even when several departures share one radar symbol. */
final class TrafficBoard extends VBox {
    private final VBox rows = new VBox(5);
    private final ScrollPane scroll = new ScrollPane(rows);
    private final Map<Flight,HBox> entries = new LinkedHashMap<>();
    private final Consumer<Flight> select;
    private final Label slotTitle;

    TrafficBoard(Consumer<Flight> select) {
        super(8);
        this.select = select;
        setPadding(new Insets(10,18,8,18));
        getStyleClass().add("board");
        setPrefHeight(146);
        setMinHeight(108);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scroll,Priority.ALWAYS);
        var titles = row("Flight", "Traffic", "Fuel left", "Priority", "Status", "Planned slot");
        slotTitle = (Label)titles.getChildren().getLast();
        titles.getStyleClass().add("titles");
        getChildren().addAll(titles,scroll);
    }

    private HBox row(String... values) {
        var row = new HBox();
        int[] widths = {72,110,68,98,113,96};
        for (int i=0;i<values.length;i++) {
            Label label = new Label(values[i]);
            label.setPrefWidth(widths[i]);
            label.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(label,Priority.ALWAYS);
            row.getChildren().add(label);
        }
        return row;
    }

    void reset() {
        rows.getChildren().clear();
        entries.clear();
        scroll.setVvalue(0);
    }

    void refresh(SimulationEngine engine, Flight selected) {
        setVisible(!engine.empty());
        setManaged(isVisible());
        if (!isVisible()) {
            reset();
            return;
        }
        int now = engine.now();
        slotTitle.setText(engine.manual() ? "Clearance" : "Planned slot");
        entries.keySet().removeIf(f -> !engine.flights().contains(f));
        for (Flight f : engine.flights()) {
            HBox line = entries.computeIfAbsent(f, flight -> {
                HBox item = row(flight.id(), (flight.arrival() ? "IN   " : "OUT   ") +
                    flight.aircraft().type(), "", "", "", "");
                item.setOnMousePressed(e -> {
                    if (flight.active() && !engine.finished()) select.accept(flight);
                });
                return item;
            });
            boolean clickable = f.active() && !engine.finished();
            line.setCursor(clickable ? Cursor.HAND : Cursor.DEFAULT);
            line.setStyle(f == selected ? "-fx-background-color:#1a475a; -fx-border-color:#66f4ce; -fx-border-width:0 0 0 2;" : "");
            line.getStyleClass().setAll(clickable ? "active-flight" : "inactive-flight");
            var slot = engine.slot(f);
            var plan = (Label)line.getChildren().get(5);
            plan.setText(slot.second() == Integer.MAX_VALUE ? slot.runway() :
                SkyControlApp.time(slot.second()) + "   " + slot.runway());
            plan.setStyle(engine.manual() && !f.ready() && !f.ended() && f.runway() == null
                ? "-fx-text-fill:#90aabd;" : slot.second() == Integer.MAX_VALUE ? "-fx-text-fill:#ffbf69;" : "-fx-text-fill:#66f4ce;");
            var fuel = (Label)line.getChildren().get(2);
            fuel.setText(f.fuelLeft(now) + " s");
            var priority = (Label)line.getChildren().get(3);
            priority.setText(f.lowFuel() ? (f.declared() ? "Both alerts" : "Low fuel") :
                f.declared() ? "Emergency" : "Normal");
            priority.setStyle(f.emergency() ? "-fx-text-fill:#ffbf69;" : "-fx-text-fill:#a9c7d5;");
            String state = switch (f.phase()) {
                case SCHEDULED -> "Ready " + SkyControlApp.time(f.readyAt());
                case INBOUND -> "Inbound · L" + f.level();
                case HOLDING -> "Holding · L" + f.level();
                case QUEUED -> "Queued";
                case REFUELING -> "Refuel · " + (f.readyAt()-now) + "s";
                case APPROACH -> "Landing · " + f.runway().id();
                case TAKING_OFF -> (f.departureProgress(now) < .22 ? "Line up" : f.departureProgress(now) < .77
                    ? "Takeoff" : "Climb") + " · " + f.runway().id();
                case VACATING -> "Clearing " + f.runway().id();
                case COMPLETED -> "Complete";
                case DIVERTED -> "Diverted";
            };
            ((Label)line.getChildren().get(4)).setText(state);
            line.setOpacity(f.ended() && !engine.finished() ? .65 : 1);
        }
        var ordered = entries.keySet().stream().sorted(Comparator.comparing(Flight::ended)
            .thenComparingInt(f -> engine.slot(f).second()))
            .map(entries::get).toList();
        if (!ordered.equals(rows.getChildren())) rows.getChildren().setAll(ordered);
    }
}
