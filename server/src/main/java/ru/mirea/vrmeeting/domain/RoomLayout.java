package ru.mirea.vrmeeting.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Расстановка мест в переговорной: место 0 во главе стола, остальные поочерёдно слева и справа. */
public final class RoomLayout {
    private final List<Seat> seats;

    private RoomLayout(List<Seat> seats) {
        this.seats = Collections.unmodifiableList(seats);
    }

    public static RoomLayout standard(int capacity) {
        List<Seat> seats = new ArrayList<>();
        seats.add(new Seat(0, Seat.Side.HEAD, 0, true));
        for (int i = 1; i < capacity; i++) {
            Seat.Side side = i % 2 == 1 ? Seat.Side.LEFT : Seat.Side.RIGHT;
            seats.add(new Seat(i, side, (i + 1) / 2, false));
        }
        return new RoomLayout(seats);
    }

    /** Места в порядке предпочтения: чем меньше номер, тем ближе к экрану. */
    public List<Seat> seats() {
        return seats;
    }

    public Optional<Seat> seat(int number) {
        return number >= 0 && number < seats.size() ? Optional.of(seats.get(number)) : Optional.empty();
    }
}
