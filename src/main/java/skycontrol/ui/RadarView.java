package skycontrol.ui;

import javafx.geometry.VPos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.input.MouseButton;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import skycontrol.domain.*;
import skycontrol.simulation.SimulationEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static skycontrol.domain.Flight.Phase.*;

final class RadarView extends Pane {
    private static final Color MINT = Color.web("#66f4ce");
    private static final Color AMBER = Color.web("#ffbf69");
    private static final Color PALE = Color.web("#d2e7f3");
    private static final Color OUTBOUND = Color.web("#8cc8ff");
    private final Canvas canvas = new Canvas();
    private final Image map = new Image(getClass().getResource("/radar.png").toExternalForm());
    private final GraphicsContext g = canvas.getGraphicsContext2D();
    private final List<Rectangle2D> occupied = new ArrayList<>();
    private record Target(Flight flight, Position position, Rectangle2D tag) {}
    private final List<Target> targets = new ArrayList<>();
    private Flight selected;
    private double zoom = 1;
    private double scale;

    RadarView(Consumer<Flight> select) {
        getChildren().add(canvas);
        setMinSize(0, 0);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        setStyle("-fx-background-color: #071927;");
        setOnScroll(event -> setZoom(event.getDeltaY() > 0 ? .1 : -.1));
        canvas.setOnMouseMoved(e -> canvas.setCursor(
            pick(e.getX(), e.getY()) == null ? Cursor.DEFAULT : Cursor.HAND));
        canvas.setOnMousePressed(e -> {
            if (e.getButton() == MouseButton.PRIMARY) select.accept(pick(e.getX(), e.getY()));
        });
    }

    void select(Flight flight) { selected = flight; }

    // Hit-test the very frame the viewer clicked, including padding, zoom and label placement.
    private Flight pick(double px, double py) {
        if (scale <= 0) return null;
        Position click = new Position((px - getWidth()/2)/scale + 430, (py - getHeight()/2)/scale + 270);
        double best = Math.max(21, 15 / scale);
        Flight nearest = null;
        for (Target t : targets) {
            double distance = click.distance(t.position());
            if (distance <= best) {
                nearest = t.flight();
                best = distance;
            }
        }
        if (nearest != null) return nearest;
        for (Target t : targets) if (t.tag().contains(click.x(), click.y())) return t.flight();
        return null;
    }

    void setZoom(double delta) {
        zoom = delta == 0 ? 1 : Math.clamp(zoom + delta, 1, 1.8);
    }

    void draw(SimulationEngine engine, double fraction) {
        targets.clear();
        scale = Math.min(getWidth() / 860, getHeight() / 540) * zoom;
        if (scale <= 0) return;
        g.clearRect(0, 0, getWidth(), getHeight());
        g.save();
        g.translate(getWidth() / 2, getHeight() / 2);
        g.scale(scale, scale);
        g.translate(-430, -270);
        g.drawImage(map, 0, 0, 860, 540);
        occupied.clear();
        occupied.add(new Rectangle2D(356, 238, 218, 104));
        for (Flight f : engine.flights()) {
            if (f.phase() == SCHEDULED || f.ended() || f.phase() == REFUELING) continue;
            Position p = f.position(engine.now() + fraction);
            occupied.add(new Rectangle2D(p.x()-18, p.y()-18, 36, 36));
        }
        for (Runway r : engine.runways()) drawRunway(r, engine.heldFor(r) != null);
        var queue = engine.departureQueue();
        Flight atApron = queue.isEmpty() ? null : queue.getFirst();
        // The next departure comes into view once the aircraft ahead has left the stop line.
        if (atApron != null) {
            Position apron = atApron.position(engine.now());
            for (Flight f : engine.flights()) {
                if (f.phase() == TAKING_OFF && f.position(engine.now() + fraction).distance(apron) < 31) atApron = null;
            }
        }
        if (selected != null && (selected.phase() == QUEUED || selected.phase() == REFUELING)) atApron = selected;
        for (Flight f : engine.flights()) {
            if (!f.active()) continue;
            if ((f.phase() == QUEUED || f.phase() == REFUELING) && f != atApron) continue;
            drawFlight(f, engine.now() + fraction);
        }
        g.restore();
    }

    private void drawRunway(Runway r, boolean held) {
        Color color = r.free() && !held ? MINT : AMBER;
        g.setStroke(Color.web("#60859c", .60));
        g.setLineDashes(4, 7);
        g.strokeLine(300, r.y(), 400, r.y());
        g.setLineDashes();
        g.setLineWidth(1.5);
        g.setStroke(color);
        g.setFill(Color.web("#243e50"));
        g.fillRect(400, r.y() - 8, 159, 16);
        g.strokeRect(400, r.y() - 8, 159, 16);
        g.setLineWidth(1);
        for (int x : new int[]{405, 409, 550, 554}) g.strokeLine(x, r.y()-5, x, r.y()+5);
        g.setLineDashes(8, 5);
        g.strokeLine(415, r.y(), 543, r.y());
        g.setLineDashes();
        label(r.id(), 361, r.y()-14, 15, color);
    }

    private void drawFlight(Flight f, double time) {
        Position p = f.position(time);
        Position next = f.position(time + .22), prev = f.position(time - .22);
        double heading = Math.toDegrees(Math.atan2(next.y() - prev.y(), next.x() - prev.x())) + 90;
        Color color = f.emergency() && f.phase() != VACATING ? AMBER : f.arrival() ? MINT : OUTBOUND;
        if (f.airborne() || f.phase() == TAKING_OFF || f.phase() == VACATING) {
            // A fading history and a dashed forecast distinguish movement from intent.
            for (int i = 1; i <= 6; i++) {
                Position past = f.position(time - i * 1.4);
                if (past.distance(p) < 15) continue;
                g.setFill(color.deriveColor(0, 1, 1, .86 - i * .12));
                g.fillOval(past.x() - 2, past.y() - 2, 4, 4);
            }
            g.setStroke(color.deriveColor(0, 1, 1, f == selected ? .92 : .52));
            g.setLineWidth(f == selected ? 1.9 : 1.3);
            g.setLineDashes(6, 5);
            g.beginPath();
            g.moveTo(p.x(), p.y());
            double until = f.clearedAt() >= 0 ? f.clearedAt() + f.occupancy()
                : f.phase() == INBOUND ? Math.min(f.readyAt(), time + 20) : time + 15;
            for (double t = time + .5; t < until + .5; t += .5) {
                Position q = f.position(t);
                g.lineTo(q.x(), q.y());
            }
            g.stroke();
            g.setLineDashes();
        }
        g.save();
        g.translate(p.x(), p.y());
        if (f.emergency() && f.phase() != VACATING) {
            g.setStroke(AMBER);
            g.strokeOval(-24,-24,48,48);
        }
        if (f == selected) {
            g.setStroke(Color.WHITE);
            g.setLineWidth(2.5);
            g.setLineDashes(13, 6);
            g.strokeOval(-29, -29, 58, 58);
            g.setLineDashes();
        }
        g.rotate(heading);
        double height = switch (f.phase()) {
            case APPROACH -> Math.clamp((f.touchdown() - time) / 9, 0, 1);
            case TAKING_OFF -> Math.clamp((f.departureProgress(time) - .72) / .28, 0, 1);
            default -> f.airborne() ? 1 : 0;
        };
        double size = .67 + .29 * height;
        g.scale(size, size);
        g.setFill(color);
        g.beginPath();
        g.appendSVGPath("M0 -18 Q2 -18 2.5 -13 L3 -6 16 3 16 6 3 2 2 12 7 15 7 17 0 15 -7 17 -7 15 -2 12 -3 2 -16 6 -16 3 -3 -6 -2.5 -13 Q-2 -18 0 -18Z");
        g.fill();
        g.restore();

        boolean queue = f.phase() == QUEUED || f.phase() == REFUELING;
        boolean right = queue || f.phase() == TAKING_OFF || p.x() < 150;
        boolean below = queue || (p.y() > 290 && p.y() < 430);
        double x = p.x() + (right ? 38 : -118);
        double y = p.y() + (below ? 62 : -48);
        if (queue) x = 536;
        // Try the opposite side or a higher row if two tracks cross.
        var tag = placeTag(p, x, y);
        targets.add(new Target(f, p, tag));
        if (f == selected) {
            g.setFill(Color.web("#103346", .92));
            g.fillRoundRect(tag.getMinX()-3, tag.getMinY(), tag.getWidth()+6, tag.getHeight(), 8, 8);
            g.setStroke(Color.web("#9ecada"));
            g.strokeRoundRect(tag.getMinX()-3, tag.getMinY(), tag.getWidth()+6, tag.getHeight(), 8, 8);
        }
        x = tag.getMinX() + 4;
        y = tag.getMinY() + 12;
        right = x > p.x();
        below = y > p.y();
        g.setStroke(color.deriveColor(0, 1, 1, .8));
        g.setLineWidth(1);
        g.strokeLine(p.x(), p.y() + (below ? 16 : -16), x + (right ? 0 : 78), y + 8);
        label(f.id(), x, y, 18, color);
        String detail = switch (f.phase()) {
            case TAKING_OFF -> f.departureProgress(time) < .22 ? "Line up" :
                f.departureProgress(time) < .77 ? "Takeoff" : "Climb";
            case APPROACH -> "Land " + (f.touchdown() - (int)time) + "s";
            case REFUELING -> "Refuel";
            case QUEUED -> "Queued";
            case VACATING -> "Landed";
            case HOLDING -> "Hold " + f.fuelLeft((int) time) + "s";
            default -> "L" + f.level() + " · " + f.fuelLeft((int)time) + "s";
        };
        label(detail, x, y + 21, 14, PALE);
    }

    private Rectangle2D placeTag(Position p, double x, double y) {
        for (double height : new double[]{y, p.y()-65, p.y()+60, p.y()-112, p.y()+110}) {
            for (double left : new double[]{x, p.x()+35, p.x()-120}) {
                var tag = new Rectangle2D(left-4, height-12, 99, 45);
                if (tag.getMinX() < 7 || tag.getMinY() < 7 || tag.getMaxX() > 852 || tag.getMaxY() > 532) continue;
                if (occupied.stream().noneMatch(other -> other.intersects(tag))) {
                    occupied.add(tag);
                    return tag;
                }
            }
        }
        return new Rectangle2D(x-4, y-12, 99, 45);
    }

    private void label(String text, double x, double y, int size, Color color) {
        g.setFont(Font.font("Monospaced", FontWeight.BOLD, size));
        g.setTextBaseline(VPos.CENTER);
        g.setStroke(Color.web("#071927"));
        g.setLineWidth(4);
        g.strokeText(text, x, y);
        g.setFill(color);
        g.fillText(text, x, y);
        g.setLineWidth(1);
    }
}
