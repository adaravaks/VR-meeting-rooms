package ru.mirea.vrmeeting.live;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Protocol;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.journal.MeetingEvent;
import ru.mirea.vrmeeting.protocol.ProtocolFormatter;
import ru.mirea.vrmeeting.room.MeetingRoom;
import ru.mirea.vrmeeting.storage.MeetingRepository;

/**
 * Идущее совещание: переговорная (MeetingRoom) с её правилами, журнал, хранилище и
 * подключённые браузеры. Любое действие участника проходит один путь: событие журнала →
 * MeetingRoom.dispatch → запись в журнал → сохранение в базе → рассылка состояния.
 */
public final class LiveMeeting {

    /** Создание события по времени, номеру строки журнала и идентификатору участника. */
    @FunctionalInterface
    public interface EventFactory {
        MeetingEvent create(LocalTime time, int line, long userId);
    }

    /** Слайд: тип содержимого и изображение. */
    public record Slide(String contentType, byte[] data) { }

    private final Meeting meeting;
    private final MeetingRoom room;
    private final JournalWriter journal;
    private final MeetingRepository repository;
    private final MeetingClock clock;
    private final Map<Long, ClientChannel> channels = new ConcurrentHashMap<>();
    private final Map<Long, Integer> avatars = new ConcurrentHashMap<>();
    private final List<Slide> slides = new ArrayList<>();
    private int slideIndex;
    private LocalTime lastTime;

    LiveMeeting(Meeting meeting, JournalWriter journal, MeetingRepository repository, MeetingClock clock) {
        this.meeting = meeting;
        this.room = MeetingRoom.standard(meeting);
        this.journal = journal;
        this.repository = repository;
        this.clock = clock;
    }

    /** Выполнить событие и вернуть строки, добавленные в ход совещания. */
    public synchronized List<String> perform(long userId, EventFactory factory) {
        LocalTime now = clock.time();
        if (lastTime != null && now.isBefore(lastTime)) {
            now = lastTime;                        // журнал требует хронологического порядка
        }
        lastTime = now;
        MeetingEvent event = factory.create(now, journal.nextLine(), userId);
        int before = room.narrative().size();
        room.dispatch(event);
        journal.append(event);
        repository.save(meeting);
        List<String> added = new ArrayList<>(room.narrative().subList(before, room.narrative().size()));
        broadcastState();
        return added;
    }

    // ---------------------------------------------------------------- подключения

    void attach(ClientChannel channel, int avatar) {
        ClientChannel old = channels.put(channel.userId(), channel);
        if (old != null && old != channel) {
            old.close();
        }
        avatars.put(channel.userId(), avatar);
    }

    synchronized boolean detach(ClientChannel channel) {
        return channels.remove(channel.userId(), channel);
    }

    boolean hasChannel(long userId) {
        return channels.containsKey(userId);
    }

    public boolean isConnected(long userId) {
        return meeting.participationOf(userId).flatMap(Participation::openSession).isPresent();
    }

    // ---------------------------------------------------------------- рассылка

    public void broadcastState() {
        Map<String, Object> state = state();
        channels.values().forEach(c -> c.send("state", state));
    }

    public void broadcastExcept(long userId, String event, Object data) {
        channels.forEach((id, c) -> {
            if (id != userId) {
                c.send(event, data);
            }
        });
    }

    public boolean sendTo(long userId, String event, Object data) {
        ClientChannel c = channels.get(userId);
        if (c == null) {
            return false;
        }
        c.send(event, data);
        return true;
    }

    /** Снимок состояния совещания для браузеров. */
    public synchronized Map<String, Object> state() {
        Map<String, Object> s = new LinkedHashMap<>();
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("id", meeting.id());
        info.put("topic", meeting.topic());
        info.put("date", meeting.date().toString());
        info.put("inviteCode", meeting.inviteCode());
        info.put("status", meeting.status().name());
        info.put("statusTitle", meeting.status().title());
        s.put("meeting", info);

        List<Participation> queue = room.queueOrder();
        Optional<Participation> speaker = room.currentSpeaker();
        List<Object> people = new ArrayList<>();
        for (Participation p : meeting.participations()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", p.user().id());
            m.put("name", p.name());
            m.put("role", p.role().name());
            m.put("roleTitle", p.role().title());
            m.put("online", p.openSession().isPresent());
            m.put("seat", p.currentSeat().map(Seat::number).orElse(null));
            m.put("avatar", avatars.getOrDefault(p.user().id(), (int) (p.user().id() % 6)));
            int pos = queue.indexOf(p);
            m.put("queuePosition", pos < 0 ? null : pos + 1);
            m.put("speaking", speaker.isPresent() && speaker.get() == p);
            people.add(m);
        }
        s.put("participants", people);
        s.put("queue", queue.stream().map(p -> p.user().id()).toList());
        s.put("speaker", speaker.map(p -> p.user().id()).orElse(null));
        s.put("secretaryOnline", meeting.secretaryOnline());

        List<Object> agenda = new ArrayList<>();
        for (AgendaItem item : meeting.agendaInOrder()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", item.id());
            m.put("title", item.title());
            m.put("speaker", item.speakerUserId() == 0 ? null : meeting.nameOf(item.speakerUserId()));
            agenda.add(m);
        }
        s.put("agenda", agenda);
        List<Object> decisions = new ArrayList<>();
        for (Decision d : meeting.decisions()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("item", d.agendaItemId());
            m.put("text", d.text());
            m.put("responsible", meeting.nameOf(d.responsibleUserId()));
            m.put("deadline", d.deadlineText());
            decisions.add(m);
        }
        s.put("decisions", decisions);
        s.put("slides", Map.of("count", slides.size(), "index", slideIndex));
        Optional<Protocol> protocol = meeting.protocol();
        if (protocol.isPresent()) {
            Map<String, Object> pr = new LinkedHashMap<>();
            pr.put("status", protocol.get().status().name());
            pr.put("errors", protocol.get().errorCount());
            pr.put("text", new ProtocolFormatter().format(protocol.get(), meeting));
            s.put("protocol", pr);
        } else {
            s.put("protocol", null);
        }
        List<String> log = room.narrative();
        s.put("log", new ArrayList<>(log.subList(Math.max(0, log.size() - 40), log.size())));
        return s;
    }

    // ---------------------------------------------------------------- слайды

    synchronized void replaceSlides(List<Slide> newSlides) {
        slides.clear();
        slides.addAll(newSlides);
        slideIndex = 0;
        broadcastState();
    }

    synchronized void showSlide(int index) {
        if (index < 0 || index >= slides.size()) {
            throw RequestException.badRequest("слайда " + (index + 1) + " нет");
        }
        slideIndex = index;
        broadcastState();
    }

    synchronized Optional<Slide> slide(int index) {
        return index >= 0 && index < slides.size() ? Optional.of(slides.get(index)) : Optional.empty();
    }

    public Meeting meeting() {
        return meeting;
    }

    public MeetingRoom room() {
        return room;
    }

    public JournalWriter journal() {
        return journal;
    }
}
