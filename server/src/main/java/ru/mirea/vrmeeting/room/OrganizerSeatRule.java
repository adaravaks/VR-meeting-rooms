package ru.mirea.vrmeeting.room;

import java.util.Optional;
import java.util.function.Predicate;

import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Role;
import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.domain.SeatOccupation;

/** Организатор садится во главе стола. */
public class OrganizerSeatRule implements SeatRule {

    @Override
    public Optional<Seat> choose(Participation who, RoomLayout layout, Predicate<Seat> isFree) {
        if (who.role() != Role.ORGANIZER) {
            return Optional.empty();
        }
        return layout.seats().stream().filter(Seat::organizerOnly).filter(isFree).findFirst();
    }

    @Override
    public SeatOccupation.Reason reason() {
        return SeatOccupation.Reason.ORGANIZER_SEAT;
    }
}
