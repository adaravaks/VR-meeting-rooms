package ru.mirea.vrmeeting.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Совещание — корневой объект: владеет участиями, повесткой, решениями и протоколом.
 * Все записи, которые остаются после встречи, достижимы из этого объекта.
 */
public class Meeting {
    private final long id;
    private final String topic;
    private final LocalDate date;
    private final LocalTime plannedStart;
    private final LocalTime plannedEnd;
    private LocalTime actualStart;
    private LocalTime actualEnd;
    private final List<Participation> participations = new ArrayList<>();
    private final List<AgendaItem> agenda = new ArrayList<>();
    private final List<Decision> decisions = new ArrayList<>();
    private Protocol protocol;
    private String inviteCode;

    /** Состояние совещания (атрибут «статус» сущности «Совещание»), выводится из данных. */
    public enum Status {
        PLANNED("запланировано"),
        LIVE("идёт"),
        ENDED("завершено");

        private final String title;

        Status(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    public Meeting(long id, String topic, LocalDate date, LocalTime plannedStart, LocalTime plannedEnd) {
        this.id = id;
        this.topic = topic;
        this.date = date;
        this.plannedStart = plannedStart;
        this.plannedEnd = plannedEnd;
    }

    public Participation addParticipant(User user, Role role) {
        Participation p = new Participation(this, user, role);
        participations.add(p);
        return p;
    }

    public AgendaItem addAgendaItem(int itemId, int order, String title, long speakerUserId) {
        AgendaItem item = new AgendaItem(itemId, order, title, speakerUserId);
        agenda.add(item);
        return item;
    }

    public void addDecision(Decision decision) {
        decisions.add(decision);
    }

    public Optional<Participation> participationOf(long userId) {
        return participations.stream().filter(p -> p.user().id() == userId).findFirst();
    }

    public Optional<AgendaItem> agendaItem(int itemId) {
        return agenda.stream().filter(a -> a.id() == itemId).findFirst();
    }

    /** Секретарь назначен и сейчас подключён. */
    public boolean secretaryOnline() {
        return participations.stream()
                .anyMatch(p -> p.role() == Role.SECRETARY && p.openSession().isPresent());
    }

    public Optional<Participation> withRole(Role role) {
        return participations.stream().filter(p -> p.role() == role).findFirst();
    }

    /** Пункты повестки в порядке рассмотрения. */
    public List<AgendaItem> agendaInOrder() {
        List<AgendaItem> sorted = new ArrayList<>(agenda);
        sorted.sort(Comparator.comparingInt(AgendaItem::order));
        return sorted;
    }

    public void markStarted(LocalTime time) {
        if (actualStart == null) {
            actualStart = time;
        }
    }

    public void markEnded(LocalTime time) {
        actualEnd = time;
        participations.forEach(p -> p.closeOpenSession(time));
    }

    public LocalTime effectiveStart() {
        return actualStart != null ? actualStart : plannedStart;
    }

    public LocalTime effectiveEnd() {
        return actualEnd != null ? actualEnd : plannedEnd;
    }

    public long durationMinutes() {
        return Math.max(Duration.between(effectiveStart(), effectiveEnd()).toMinutes(), 1);
    }

    /** Имя участника по идентификатору; неизвестный идентификатор выводится номером. */
    public String nameOf(long userId) {
        return participationOf(userId).map(Participation::name).orElse("участник №" + userId);
    }

    public Status status() {
        if (protocol != null) {
            return Status.ENDED;
        }
        return actualStart != null ? Status.LIVE : Status.PLANNED;
    }

    public String inviteCode() { return inviteCode; }
    public void assignInviteCode(String code) { this.inviteCode = code; }
    public long id() { return id; }
    public String topic() { return topic; }
    public LocalDate date() { return date; }
    public LocalTime actualStart() { return actualStart; }
    public LocalTime actualEnd() { return actualEnd; }
    public LocalTime plannedStart() { return plannedStart; }
    public LocalTime plannedEnd() { return plannedEnd; }
    public List<AgendaItem> agenda() { return Collections.unmodifiableList(agenda); }
    public List<Participation> participations() { return Collections.unmodifiableList(participations); }
    public List<Decision> decisions() { return Collections.unmodifiableList(decisions); }
    public Optional<Protocol> protocol() { return Optional.ofNullable(protocol); }
    public void attachProtocol(Protocol protocol) { this.protocol = protocol; }
}
