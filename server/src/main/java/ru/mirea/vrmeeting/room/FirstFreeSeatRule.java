package ru.mirea.vrmeeting.room;

import java.util.Optional;
import java.util.function.Predicate;

import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.domain.SeatOccupation;

/** Первое свободное место, ближайшее к экрану; место организатора не выдаётся. */
public class FirstFreeSeatRule implements SeatRule {

    @Override
    public Optional<Seat> choose(Participation who, RoomLayout layout, Predicate<Seat> isFree) {
        return layout.seats().stream().filter(s -> !s.organizerOnly()).filter(isFree).findFirst();
    }

    @Override
    public SeatOccupation.Reason reason() {
        return SeatOccupation.Reason.FIRST_FREE;
    }
}
