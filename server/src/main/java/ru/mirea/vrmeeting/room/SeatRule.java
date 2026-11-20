package ru.mirea.vrmeeting.room;

import java.util.Optional;
import java.util.function.Predicate;

import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.domain.SeatOccupation;

/**
 * Одно правило выбора места. Правила применяются по очереди, пока какое-нибудь не
 * подберёт место; новое правило добавляется новым классом без правки остальных.
 */
public interface SeatRule {

    Optional<Seat> choose(Participation who, RoomLayout layout, Predicate<Seat> isFree);

    /** Как будет записан способ назначения в «Занятии места». */
    SeatOccupation.Reason reason();
}
