package ru.mirea.vrmeeting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ru.mirea.vrmeeting.journal.JournalParser;
import ru.mirea.vrmeeting.journal.MeetingEvent;
import ru.mirea.vrmeeting.journal.ParsedJournal;
import ru.mirea.vrmeeting.live.ClientChannel;
import ru.mirea.vrmeeting.live.LiveMeetingService;
import ru.mirea.vrmeeting.live.MeetingClock;
import ru.mirea.vrmeeting.live.RequestException;
import ru.mirea.vrmeeting.protocol.ProtocolFormatter;
import ru.mirea.vrmeeting.room.MeetingRoom;
import ru.mirea.vrmeeting.storage.Database;
import ru.mirea.vrmeeting.storage.SqliteMeetingRepository;
import ru.mirea.vrmeeting.storage.SqliteUserRepository;

@DisplayName("Сервер совещаний: создание, вход по коду, действия участников, журнал")
class LiveMeetingServiceTest {

    /** Часы, которые тест переводит вручную. */
    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-12-02T07:00:00Z");   // 10:00 по Москве

        void advanceMinutes(long minutes) {
            now = now.plus(Duration.ofMinutes(minutes));
        }

        @Override public ZoneId getZone() { return ZoneId.of("Europe/Moscow"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @TempDir
    Path dir;
    private Database db;
    private TestClock clock;
    private SqliteMeetingRepository meetings;
    private LiveMeetingService service;

    @BeforeEach
    void setUp() {
        db = Database.open(dir.resolve("test.db").toString());
        SqliteUserRepository users = new SqliteUserRepository(db);
        for (String name : List.of("Смирнова А.В.", "Козлов Д.С.", "Петрова Е.Н.", "Иванов П.Р.", "Орлов К.М.")) {
            users.create(name, null);
        }
        clock = new TestClock();
        meetings = new SqliteMeetingRepository(db);
        service = new LiveMeetingService(meetings, users, new MeetingClock(clock, 1), dir.resolve("journals"), 50);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    private static Map<String, Object> person(long userId, String role) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userId", userId);
        m.put("role", role);
        return m;
    }

    private static Map<String, Object> meetingBody(List<Map<String, Object>> people) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("topic", "Планирование выпуска");
        body.put("date", "2026-12-02");
        body.put("start", "10:00");
        body.put("end", "11:00");
        body.put("participants", people);
        body.put("agenda", List.of(Map.of("title", "Итоги спринта", "speakerUserId", 4L),
                Map.of("title", "План выпуска")));
        return body;
    }

    private static List<Map<String, Object>> team() {
        return List.of(person(1, "ORGANIZER"), person(2, "SECRETARY"), person(3, "PARTICIPANT"),
                person(4, "PARTICIPANT"));
    }

    private static Map<String, Object> act(String type) {
        return new LinkedHashMap<>(Map.of("type", type));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> participant(long meetingId, long userId) {
        Map<String, Object> state = service.live(meetingId).orElseThrow().state();
        return ((List<Map<String, Object>>) state.get("participants")).stream()
                .filter(p -> ((Number) p.get("userId")).longValue() == userId).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("совещание сохраняется с кодом приглашения из 6 символов")
    void createMeeting() {
        var m = service.createMeeting(meetingBody(team()));
        assertTrue(m.inviteCode().matches("[A-HJ-NP-Z2-9]{6}"), m.inviteCode());
        assertEquals(m.id(), meetings.findByInviteCode(m.inviteCode()).orElseThrow().id());
    }

    @Test
    @DisplayName("неверные данные совещания отклоняются с кодом 400")
    void invalidMeeting() {
        var noOrganizer = assertThrows(RequestException.class,
                () -> service.createMeeting(meetingBody(List.of(person(3, "PARTICIPANT"), person(4, "PARTICIPANT")))));
        assertEquals(400, noOrganizer.status());
        List<Map<String, Object>> nine = new ArrayList<>(team());
        for (long id = 5; id <= 9; id++) {
            nine.add(person(id, "PARTICIPANT"));
        }
        assertThrows(RequestException.class, () -> service.createMeeting(meetingBody(nine)));
        Map<String, Object> badTime = meetingBody(team());
        badTime.put("end", "09:00");
        assertThrows(RequestException.class, () -> service.createMeeting(badTime));
        Map<String, Object> pipe = meetingBody(team());
        pipe.put("topic", "A|B");
        assertThrows(RequestException.class, () -> service.createMeeting(pipe));
        assertTrue(meetings.listMeetings().isEmpty());
    }

    @Test
    @DisplayName("вход по коду: неизвестный код — 404, не участник — 403")
    void joinByCode() {
        var m = service.createMeeting(meetingBody(team()));
        assertEquals(404, assertThrows(RequestException.class, () -> service.join("ZZZZZZ", 1)).status());
        assertEquals(403, assertThrows(RequestException.class, () -> service.join(m.inviteCode(), 5)).status());
        assertNotNull(service.join(m.inviteCode().toLowerCase(), 3));
    }

    @Test
    @DisplayName("подключение назначает места: организатор — 0, остальные — по порядку")
    void connectAssignsSeats() {
        var m = service.createMeeting(meetingBody(team()));
        service.connect(service.join(m.inviteCode(), 3), 2);
        service.connect(service.join(m.inviteCode(), 1), 0);
        assertEquals(0, participant(m.id(), 1).get("seat"));
        assertEquals(1, participant(m.id(), 3).get("seat"));
        assertEquals(Boolean.TRUE, participant(m.id(), 1).get("online"));
        assertEquals(Boolean.FALSE, participant(m.id(), 4).get("online"));
    }

    @Test
    @DisplayName("права ролей проверяет сервер: участник не предоставляет слово")
    void rolesCheckedOnServer() {
        var m = service.createMeeting(meetingBody(team()));
        String org = service.join(m.inviteCode(), 1);
        String pet = service.join(m.inviteCode(), 3);
        service.connect(org, 0);
        service.connect(pet, 2);
        service.action(pet, act("RAISE"));
        assertTrue(String.join(" ", service.action(pet, act("FLOOR"))).contains("только организатор"));
        assertTrue(String.join(" ", service.action(org, act("FLOOR"))).contains("слово предоставлено: Петрова"));
        Map<String, Object> stranger = act("DECISION");
        stranger.putAll(Map.of("itemId", 1L, "text", "Решение", "responsibleUserId", 5L, "deadline", "2026-12-09"));
        assertThrows(RequestException.class, () -> service.action(org, stranger));
        Map<String, Object> noDeadline = act("DECISION");
        noDeadline.putAll(Map.of("itemId", 1L, "text", "Решение", "responsibleUserId", 3L, "deadline", ""));
        assertThrows(RequestException.class, () -> service.action(org, noDeadline));
        Map<String, Object> past = act("DECISION");
        past.putAll(Map.of("itemId", 1L, "text", "Решение", "responsibleUserId", 3L, "deadline", "2026-11-30"));
        assertThrows(RequestException.class, () -> service.action(org, past));
        assertTrue(service.live(m.id()).orElseThrow().meeting().decisions().isEmpty());
        assertThrows(RequestException.class, () -> service.action("нет-такого-токена", act("RAISE")));
    }

    @Test
    @DisplayName("разрыв связи: по истечении паузы — LEAVE, при возвращении — прежнее место")
    void disconnectAndReturn() throws Exception {
        var m = service.createMeeting(meetingBody(team()));
        service.connect(service.join(m.inviteCode(), 1), 0);
        String token = service.join(m.inviteCode(), 3);
        ClientChannel channel = service.connect(token, 2);
        Map<String, Object> seat = act("SEAT");
        seat.put("seat", 5L);
        service.action(token, seat);
        service.disconnected(channel);
        long deadline = System.currentTimeMillis() + 3000;
        while (Boolean.TRUE.equals(participant(m.id(), 3).get("online")) && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(Boolean.FALSE, participant(m.id(), 3).get("online"));
        service.connect(service.join(m.inviteCode(), 3), 2);
        assertEquals(5, participant(m.id(), 3).get("seat"));
    }

    @Test
    @DisplayName("журнал сервера воспроизводится в тот же протокол, что хранится в базе")
    void journalReplaysToSameProtocol() throws Exception {
        var m = service.createMeeting(meetingBody(team()));
        String org = service.join(m.inviteCode(), 1);
        String sec = service.join(m.inviteCode(), 2);
        String iva = service.join(m.inviteCode(), 4);
        service.connect(org, 0);
        service.connect(sec, 1);
        service.connect(iva, 3);
        clock.advanceMinutes(3);
        service.action(iva, act("RAISE"));
        service.action(org, act("FLOOR"));
        clock.advanceMinutes(12);
        Map<String, Object> d1 = act("DECISION");
        d1.putAll(Map.of("itemId", 1L, "text", "Закрыть спринт", "responsibleUserId", 4L, "deadline", "2026-12-09"));
        service.action(sec, d1);
        Map<String, Object> d2 = act("DECISION");
        d2.putAll(Map.of("itemId", 2L, "text", "Выпустить версию", "responsibleUserId", 1L, "deadline", "2026-12-22"));
        service.action(sec, d2);
        clock.advanceMinutes(20);
        service.action(org, act("END"));
        assertTrue(String.join(" ", service.action(sec, act("APPROVE"))).contains("только организатор"));
        service.action(org, act("APPROVE"));

        String stored = service.protocolText(m.id());
        assertTrue(stored.contains("Статус: утверждён"), stored);
        assertEquals(409, assertThrows(RequestException.class, () -> service.join(m.inviteCode(), 3)).status());

        ParsedJournal journal = new JournalParser().parse(service.journalPath(m.id()));
        MeetingRoom room = MeetingRoom.standard(journal.meeting());
        for (MeetingEvent e : journal.events()) {
            room.dispatch(e);
        }
        assertEquals(stored, new ProtocolFormatter().format(room.meeting().protocol().orElseThrow(), room.meeting()));
        assertFalse(service.historyText(m.id(), 4).isBlank());
    }
}
