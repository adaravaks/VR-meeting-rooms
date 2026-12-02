package ru.mirea.vrmeeting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ru.mirea.vrmeeting.Fixtures.t;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.mirea.vrmeeting.domain.ConnectionSession;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Protocol;
import ru.mirea.vrmeeting.domain.SeatOccupation;
import ru.mirea.vrmeeting.journal.JournalFormatException;
import ru.mirea.vrmeeting.journal.JournalParser;
import ru.mirea.vrmeeting.journal.MeetingEvent;
import ru.mirea.vrmeeting.journal.ParsedJournal;
import ru.mirea.vrmeeting.room.MeetingRoom;

@DisplayName("Переговорная: события журнала и выбор места (новое требование)")
class MeetingRoomTest {
    private static final List<String> HEADER = List.of(
            "MEETING|Тест|2026-11-19|15:00|15:30",
            "PARTICIPANT|1|Смирнова А.В.|organizer",
            "PARTICIPANT|3|Иванов П.Р.|participant",
            "PARTICIPANT|4|Петрова Е.Н.|participant",
            "AGENDA|1|1|Пункт|3",
            "15:00|JOIN|1",
            "15:00|JOIN|3",
            "15:01|JOIN|4");

    private MeetingRoom room;

    private MeetingRoom replay(String... events) throws JournalFormatException {
        List<String> lines = new java.util.ArrayList<>(HEADER);
        lines.addAll(List.of(events));
        ParsedJournal journal = new JournalParser().parse(lines);
        MeetingRoom r = MeetingRoom.standard(journal.meeting());
        journal.events().forEach(r::dispatch);
        return r;
    }

    private String last() {
        return room.narrative().get(room.narrative().size() - 1);
    }

    private Participation who(long id) {
        return room.meeting().participationOf(id).orElseThrow();
    }

    @BeforeEach
    void setUp() throws JournalFormatException {
        room = replay();
    }

    @Test
    @DisplayName("участник пересаживается на свободное место; прежнее занятие закрывается")
    void chooseFreeSeat() throws JournalFormatException {
        room = replay("15:03|SEAT|4|6");
        assertEquals("15:03  смена места: Петрова Е.Н. -> место 6, справа, 3-е от экрана (было место 2)", last());
        List<SeatOccupation> occ = who(4).sessions().get(0).occupations();
        assertEquals(2, occ.size());
        assertEquals(t("15:03"), occ.get(0).to());
        assertEquals(SeatOccupation.Reason.CHOSEN_BY_PARTICIPANT, occ.get(1).reason());
    }

    @Test
    @DisplayName("занятое место и место организатора выбрать нельзя")
    void refusedSeats() throws JournalFormatException {
        room = replay("15:03|SEAT|4|1", "15:04|SEAT|4|0", "15:05|SEAT|4|9");
        List<String> n = room.narrative();
        assertTrue(n.get(3).endsWith("Петрова Е.Н.: место 1, слева, 1-е от экрана занято (Иванов П.Р.)"));
        assertTrue(n.get(4).endsWith("место во главе стола закреплено за организатором"));
        assertTrue(n.get(5).endsWith("места 9 в переговорной нет"));
        assertEquals(1, who(4).sessions().get(0).occupations().size());
    }

    @Test
    @DisplayName("после переподключения участник возвращается на выбранное им место")
    void reconnectReturnsChosenSeat() throws JournalFormatException {
        room = replay("15:03|SEAT|4|6", "15:10|LEAVE|4", "15:12|JOIN|4");
        assertTrue(last().endsWith("место 6, справа, 3-е от экрана (прежнее место)"));
        List<ConnectionSession> sessions = who(4).sessions();
        assertEquals(2, sessions.size());
        assertEquals(t("15:10"), sessions.get(0).leftAt());
    }

    @Test
    @DisplayName("при завершении встречи ожидающие заявки закрываются, «ожидающих» после встречи нет")
    void endClosesWaitingRequests() throws JournalFormatException {
        room = replay("15:05|RAISE|4", "15:06|RAISE|3", "15:30|END|1");
        for (long id : new long[] {3, 4}) {
            var request = who(id).speakRequests().get(0);
            assertEquals("снята при отключении", request.outcome().title());
            assertEquals(t("15:30"), request.closedAt());
        }
        assertTrue(room.queueOrder().isEmpty());
    }

    @Test
    @DisplayName("при отключении заявка снимается и сохраняется с исходом «снята при отключении»")
    void leaveCancelsRequest() throws JournalFormatException {
        room = replay("15:05|RAISE|4", "15:06|LEAVE|4");
        assertTrue(last().endsWith("освобождено место 2; заявка снята, очередь пуста"));
        assertEquals("снята при отключении", who(4).speakRequests().get(0).outcome().title());
    }

    @Test
    @DisplayName("без секретаря решения фиксирует организатор, участник — нет")
    void decisionRights() throws JournalFormatException {
        room = replay("15:20|DECISION|3|1|Текст|3|2026-11-26", "15:21|DECISION|1|1|Текст|3|2026-11-26");
        assertTrue(room.narrative().get(3).endsWith("фиксировать решения может секретарь, а в его отсутствие "
                + "— организатор"));
        assertEquals(1, room.meeting().decisions().size());
    }

    @Test
    @DisplayName("событие неизвестного участника и неизвестного типа пропускаются с отметкой")
    void unknownEvents() throws JournalFormatException {
        room = replay("15:05|JOIN|42", "15:06|DANCE|3");
        assertEquals("15:05  строка 9: неизвестный участник, событие пропущено", room.narrative().get(3));
        assertEquals("15:06  строка 10: неизвестное событие DANCE", room.narrative().get(4));
    }

    @Test
    @DisplayName("после END принимается только утверждение; повторный END не сбрасывает протокол")
    void onlyApproveAfterEnd() throws JournalFormatException {
        room = replay("15:10|END|1", "15:11|APPROVE|1", "15:12|DECISION|1|1|Поздно|3|2026-11-26", "15:13|END|1");
        assertTrue(room.meeting().decisions().isEmpty());
        assertEquals(Protocol.Status.APPROVED, room.meeting().protocol().orElseThrow().status());
        assertEquals("15:13  Смирнова А.В.: встреча уже завершена, событие пропущено", last());
    }

    @Test
    @DisplayName("события неподключённого участника пропускаются, слово он не получает")
    void eventsOfDisconnectedParticipant() throws JournalFormatException {
        room = replay("15:05|LEAVE|4", "15:06|RAISE|4", "15:07|FLOOR|1");
        assertEquals("15:06  Петрова Е.Н. не подключён(а), событие пропущено", room.narrative().get(4));
        assertTrue(last().endsWith("организатор предоставляет слово: очередь пуста"));
    }

    @Test
    @DisplayName("если секретарь назначен, но не подключён, решение фиксирует организатор")
    void organizerRecordsWhenSecretaryOffline() throws JournalFormatException {
        ParsedJournal journal = new JournalParser().parse(List.of(
                "MEETING|Тест|2026-11-19|15:00|15:30",
                "PARTICIPANT|1|Смирнова А.В.|organizer",
                "PARTICIPANT|2|Козлов Д.С.|secretary",
                "AGENDA|1|1|Пункт|1",
                "15:00|JOIN|1",
                "15:05|DECISION|1|1|Решение|1|2026-11-26"));
        MeetingRoom r = MeetingRoom.standard(journal.meeting());
        journal.events().forEach(r::dispatch);
        assertEquals(1, r.meeting().decisions().size());
    }

    @Test
    @DisplayName("событие SEAT разбирается в неизменяемую запись ChooseSeat")
    void parserCreatesRecord() throws JournalFormatException {
        List<String> lines = new java.util.ArrayList<>(HEADER);
        lines.add("15:03|SEAT|4|6");
        MeetingEvent e = new JournalParser().parse(lines).events().get(3);
        assertEquals(new MeetingEvent.ChooseSeat(t("15:03"), 9, 4, 6), e);
    }
}
