package ru.mirea.vrmeeting.domain;

import java.time.LocalTime;

/** Заявка на выступление — поднятая рука (сущность «Заявка на выступление»). */
public final class SpeakRequest {

    /** Чем закончилась заявка. */
    public enum Outcome {
        WAITING("ожидает"),
        FLOOR_GIVEN("слово предоставлено"),
        LOWERED("рука опущена"),
        CANCELLED_ON_LEAVE("снята при отключении");

        private final String title;

        Outcome(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    private final Participation participation;
    private final LocalTime raisedAt;
    private LocalTime closedAt;
    private Outcome outcome = Outcome.WAITING;
    private Participation grantedBy;

    SpeakRequest(Participation participation, LocalTime raisedAt) {
        this.participation = participation;
        this.raisedAt = raisedAt;
    }

    public void grantFloor(Participation organizer, LocalTime time) {
        close(Outcome.FLOOR_GIVEN, time);
        grantedBy = organizer;
    }

    public void close(Outcome result, LocalTime time) {
        outcome = result;
        closedAt = time;
    }

    public Participation participation() { return participation; }
    public LocalTime raisedAt() { return raisedAt; }
    public LocalTime closedAt() { return closedAt; }
    public Outcome outcome() { return outcome; }
    public Participation grantedBy() { return grantedBy; }
}
