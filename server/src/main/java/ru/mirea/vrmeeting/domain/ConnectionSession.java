package ru.mirea.vrmeeting.domain;

import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Один сеанс подключения участника (сущность «Сеанс подключения»). */
public class ConnectionSession {
    private final Participation participation;
    private final LocalTime joinedAt;
    private LocalTime leftAt;
    private final List<SeatOccupation> occupations = new ArrayList<>();

    ConnectionSession(Participation participation, LocalTime joinedAt, Seat firstSeat,
                      SeatOccupation.Reason reason) {
        this.participation = participation;
        this.joinedAt = joinedAt;
        occupations.add(new SeatOccupation(this, firstSeat, joinedAt, reason));
    }

    public boolean isOpen() {
        return leftAt == null;
    }

    public void close(LocalTime time) {
        currentOccupation().ifPresent(o -> o.release(time));
        leftAt = time;
    }

    /** Занять место в этом сеансе; предыдущее место, если было, освобождается. */
    public SeatOccupation occupy(Seat seat, LocalTime time, SeatOccupation.Reason reason) {
        currentOccupation().ifPresent(o -> o.release(time));
        SeatOccupation occupation = new SeatOccupation(this, seat, time, reason);
        occupations.add(occupation);
        return occupation;
    }

    public Optional<SeatOccupation> currentOccupation() {
        if (occupations.isEmpty()) {
            return Optional.empty();
        }
        SeatOccupation last = occupations.get(occupations.size() - 1);
        return last.isActive() ? Optional.of(last) : Optional.empty();
    }

    public long minutes() {
        return leftAt == null ? 0 : Duration.between(joinedAt, leftAt).toMinutes();
    }

    public Participation participation() { return participation; }
    public LocalTime joinedAt() { return joinedAt; }
    public LocalTime leftAt() { return leftAt; }
    public List<SeatOccupation> occupations() {
        return Collections.unmodifiableList(occupations);
    }
}
