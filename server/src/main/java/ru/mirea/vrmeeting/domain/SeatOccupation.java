package ru.mirea.vrmeeting.domain;

import java.time.LocalTime;

/** Занятие места в течение сеанса подключения (сущность «Занятие места»). */
public class SeatOccupation {

    /** Как было выбрано место. */
    public enum Reason {
        PREVIOUS_SEAT("прежнее место"),
        ORGANIZER_SEAT("место организатора"),
        FIRST_FREE("первое свободное место"),
        CHOSEN_BY_PARTICIPANT("выбрано участником");

        private final String title;

        Reason(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    private final ConnectionSession session;
    private final Seat seat;
    private final LocalTime from;
    private LocalTime to;
    private final Reason reason;

    SeatOccupation(ConnectionSession session, Seat seat, LocalTime from, Reason reason) {
        this.session = session;
        this.seat = seat;
        this.from = from;
        this.reason = reason;
    }

    void release(LocalTime time) {
        if (to == null) {
            to = time;
        }
    }

    public boolean isActive() {
        return to == null;
    }

    public ConnectionSession session() { return session; }
    public Seat seat() { return seat; }
    public LocalTime from() { return from; }
    public LocalTime to() { return to; }
    public Reason reason() { return reason; }
}
