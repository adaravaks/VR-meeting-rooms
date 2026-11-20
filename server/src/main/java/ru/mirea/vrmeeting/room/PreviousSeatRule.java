package ru.mirea.vrmeeting.room;

import java.util.Optional;
import java.util.function.Predicate;

import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.domain.SeatOccupation;

/** После разрыва связи участник возвращается на прежнее место, если оно свободно. */
public class PreviousSeatRule implements SeatRule {

    @Override
    public Optional<Seat> choose(Participation who, RoomLayout layout, Predicate<Seat> isFree) {
        return who.lastSeat().filter(isFree);
    }

    @Override
    public SeatOccupation.Reason reason() {
        return SeatOccupation.Reason.PREVIOUS_SEAT;
    }
}
