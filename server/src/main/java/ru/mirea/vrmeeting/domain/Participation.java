package ru.mirea.vrmeeting.domain;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Участие конкретного пользователя в конкретном совещании (сущность «Участие»).
 * К нему привязаны сеансы подключения, занятые места и заявки на выступление,
 * поэтому после встречи по нему восстанавливается всё, что происходило с человеком.
 */
public class Participation {
    private final Meeting meeting;
    private final User user;
    private final Role role;
    private final List<ConnectionSession> sessions = new ArrayList<>();
    private final List<SpeakRequest> speakRequests = new ArrayList<>();

    Participation(Meeting meeting, User user, Role role) {
        this.meeting = meeting;
        this.user = user;
        this.role = role;
    }

    /**
     * Подключиться: сеанс создаётся сразу с первым занятым местом, поэтому у каждого сеанса
     * есть хотя бы одно занятие места (кратность 1..* на диаграмме классов).
     */
    public ConnectionSession connect(LocalTime time, Seat seat, SeatOccupation.Reason reason) {
        ConnectionSession session = new ConnectionSession(this, time, seat, reason);
        sessions.add(session);
        return session;
    }

    public Optional<ConnectionSession> openSession() {
        return sessions.stream().filter(ConnectionSession::isOpen).findFirst();
    }

    public void closeOpenSession(LocalTime time) {
        openSession().ifPresent(s -> s.close(time));
    }

    /** Текущее место, если участник подключён и сидит. */
    public Optional<Seat> currentSeat() {
        return openSession().flatMap(ConnectionSession::currentOccupation).map(SeatOccupation::seat);
    }

    /** Последнее занятое место — по нему участнику возвращают место после разрыва связи. */
    public Optional<Seat> lastSeat() {
        for (int i = sessions.size() - 1; i >= 0; i--) {
            List<SeatOccupation> occ = sessions.get(i).occupations();
            if (!occ.isEmpty()) {
                return Optional.of(occ.get(occ.size() - 1).seat());
            }
        }
        return Optional.empty();
    }

    /** Поднять руку: новая заявка сохраняется в истории участия. */
    public SpeakRequest newSpeakRequest(LocalTime time) {
        SpeakRequest request = new SpeakRequest(this, time);
        speakRequests.add(request);
        return request;
    }

    public Meeting meeting() { return meeting; }
    public User user() { return user; }
    public Role role() { return role; }
    public String name() { return user.fullName(); }
    public List<ConnectionSession> sessions() { return Collections.unmodifiableList(sessions); }
    public List<SpeakRequest> speakRequests() { return Collections.unmodifiableList(speakRequests); }
}
