package skycontrol.domain;

/** Radar coordinates for a single approach. Timing stays in the simulation clock. */
final class FlightPath {
    static final Position APRON = new Position(394, 292);
    private static final double RADIUS = 24;
    private static final double TURN_RATE = Math.PI / 18;
    private final Position start, fix;
    private final int entryTime, readyTime;
    private final double bearing;
    private Route route;

    FlightPath(Position start, Position fix, int entryTime, int readyTime) {
        this.start = start;
        this.fix = fix;
        this.entryTime = entryTime;
        this.readyTime = readyTime;
        bearing = Math.atan2(fix.y() - start.y(), fix.x() - start.x());
    }

    Position inbound(double time) {
        if (time < readyTime && readyTime > entryTime)
            return start.towards(fix, (time - entryTime) / (readyTime - entryTime));
        // Enter the orbit tangent to the incoming track.
        double angle = bearing + Math.max(0, time - readyTime) * TURN_RATE;
        return new Position(fix.x() + RADIUS * (Math.sin(angle) - Math.sin(bearing)),
                            fix.y() + RADIUS * (Math.cos(bearing) - Math.cos(angle)));
    }

    // Join a straight line tangent to two circles, one at each end of the turn.
    // Testing both turn directions avoids reversing the nose at a waypoint.
    private static final double TURN_RADIUS = 40;
    private record Track(Position p, double heading) {
        Position center(int side) {
            return new Position(p.x() - side * TURN_RADIUS * Math.sin(heading),
                p.y() + side * TURN_RADIUS * Math.cos(heading));
        }
        Track turn(int side, double distance) {
            if (distance <= 0) return this;
            double angle = heading + side * distance / TURN_RADIUS;
            Position center = center(side);
            return new Track(new Position(center.x() + side * TURN_RADIUS * Math.sin(angle),
                center.y() - side * TURN_RADIUS * Math.cos(angle)), angle);
        }
        Track straight(double distance) {
            return new Track(new Position(p.x() + distance * Math.cos(heading),
                p.y() + distance * Math.sin(heading)), heading);
        }
    }

    private record Route(Track start, int first, int last, double arcIn, double line, double arcOut) {
        double length() { return arcIn + line + arcOut; }

        Position at(double distance) {
            if (distance <= arcIn) return start.turn(first, distance).p();
            Track tangent = start.turn(first, arcIn);
            double remaining = distance - arcIn;
            if (remaining <= line) return tangent.straight(remaining).p();
            return tangent.straight(line).turn(last, remaining - line).p();
        }
    }

    private static double arcLength(double angle) {
        double turn = angle % (2 * Math.PI);
        return TURN_RADIUS * (turn < 0 ? turn + 2 * Math.PI : turn);
    }

    void lineUp(int clearedAt, int y) {
        Track start = new Track(inbound(clearedAt), bearing + (clearedAt - readyTime) * TURN_RATE);
        Track finish = new Track(new Position(318, y), 0);
        route = null;
        for (int first : new int[]{-1, 1}) {
            for (int last : new int[]{-1, 1}) {
                Position a = start.center(first), b = finish.center(last);
                double d = a.distance(b);
                double offset = TURN_RADIUS * (last - first);
                if (d < Math.abs(offset)) continue;  // No internal tangent for overlapping circles.
                double course = d == 0 ? start.heading() :
                    Math.atan2(b.y() - a.y(), b.x() - a.x()) - Math.asin(offset / d);
                var candidate = new Route(start, first, last, arcLength(first * (course - start.heading())),
                    Math.sqrt(d * d - offset * offset), arcLength(-last * course));
                if (route == null || candidate.length() < route.length()) route = candidate;
            }
        }
    }

    Position approach(double progress, Aircraft aircraft) {
        double length = route.length();
        double total = length + 97;
        // A straight final ending at x=415. Match the speed of the first ground-roll frame.
        double touchdownRate = 183.0 * aircraft.approachSeconds() / aircraft.vacateSeconds();
        double cruise = (total - .075 * touchdownRate) / .925;
        double finalLeg = Math.max(0, progress - .85);
        double distance = cruise * progress + (touchdownRate - cruise) * finalLeg * finalLeg / .30;
        if (distance >= length) return new Position(318 + distance - length, route.at(length).y());
        return route.at(distance);
    }

    static Position rollOut(int y, double t) {
        int exit = y < APRON.y() ? 20 : -20;
        return curve(new Position(415, y), new Position(476, y),
            new Position(533, y), new Position(544, y + exit), t);
    }

    static Position departure(int y, double t) {
        if (t < .22) {
            return curve(APRON, new Position(405, APRON.y()), new Position(413, y),
                new Position(426, y), t / .22);
        }
        if (t < .77) {
            double roll = (t - .22) / .55;
            return new Position(426 + 82 * roll + 30 * roll * roll, y);
        }
        double climb = t - .77;
        return new Position(538 + (142 / .55) * climb + 240 * climb * climb,
            y + (y < APRON.y() ? -320 : 320) * climb * climb);
    }

    private static Position curve(Position a, Position b, Position c, Position d, double t) {
        Position middle = b.towards(c, t);
        return a.towards(b, t).towards(middle, t).towards(middle.towards(c.towards(d, t), t), t);
    }
}
