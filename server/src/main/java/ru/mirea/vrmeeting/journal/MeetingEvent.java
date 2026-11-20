package ru.mirea.vrmeeting.journal;

import java.time.LocalTime;

import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.room.MeetingRoom;

/**
 * Событие входного журнала. Перечень событий закрыт (sealed): каждое событие —
 * неизменяемая запись, которая сама знает, какое действие переговорной вызвать.
 */
public sealed interface MeetingEvent {

    LocalTime time();

    int line();

    long userId();

    void applyTo(MeetingRoom room, Participation actor);

    /** Событие допустимо только от подключённого участника (все, кроме JOIN). */
    default boolean requiresConnection() {
        return true;
    }

    /** Событие допустимо после завершения встречи (только APPROVE). */
    default boolean allowedAfterEnd() {
        return false;
    }

    record Join(LocalTime time, int line, long userId) implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) { room.join(actor); }
        public boolean requiresConnection() { return false; }
    }

    record Leave(LocalTime time, int line, long userId) implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) { room.leave(actor); }
    }

    record RaiseHand(LocalTime time, int line, long userId) implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) { room.raiseHand(actor); }
    }

    record LowerHand(LocalTime time, int line, long userId) implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) { room.lowerHand(actor); }
    }

    record GiveFloor(LocalTime time, int line, long userId) implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) { room.giveFloor(actor); }
    }

    /** SEAT|id|номер — участник выбирает свободное место (новое требование). */
    record ChooseSeat(LocalTime time, int line, long userId, int seatNumber)
            implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) {
            room.chooseSeat(actor, seatNumber);
        }
    }

    /** DECISION|id|пункт|текст|ответственный|срок; itemId == null — строка записана неверно. */
    record RecordDecision(LocalTime time, int line, long userId, Integer itemId, String text,
                          long responsibleId, String deadline) implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) {
            room.recordDecision(actor, itemId, text, responsibleId, deadline, line);
        }
    }

    record End(LocalTime time, int line, long userId) implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) { room.end(actor); }
    }

    record Approve(LocalTime time, int line, long userId) implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) { room.approve(actor); }
        public boolean allowedAfterEnd() { return true; }
    }

    /** Событие неизвестного типа: в ходе совещания отмечается и пропускается. */
    record Unknown(LocalTime time, int line, long userId, String type) implements MeetingEvent {
        public void applyTo(MeetingRoom room, Participation actor) {
            room.unknownEvent(type, line);
        }
        public boolean requiresConnection() { return false; }
        public boolean allowedAfterEnd() { return true; }
    }
}
