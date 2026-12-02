package ru.mirea.vrmeeting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static ru.mirea.vrmeeting.Fixtures.add;
import static ru.mirea.vrmeeting.Fixtures.t;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.mirea.vrmeeting.domain.AttendanceRecord;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Issue;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Protocol;
import ru.mirea.vrmeeting.domain.Protocol.ApprovalResult;
import ru.mirea.vrmeeting.domain.Role;
import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.domain.SeatOccupation;
import ru.mirea.vrmeeting.protocol.AttendanceCalculator;
import ru.mirea.vrmeeting.protocol.DeadlineCheck;
import ru.mirea.vrmeeting.protocol.DecisionCheck;
import ru.mirea.vrmeeting.protocol.ItemsWithoutDecisionCheck;
import ru.mirea.vrmeeting.protocol.ProtocolBuilder;
import ru.mirea.vrmeeting.protocol.ResponsibleIsParticipantCheck;

@DisplayName("Алгоритм 3. Формирование и утверждение протокола")
class ProtocolBuilderTest {
    private static final Seat SEAT = RoomLayout.standard(8).seat(1).orElseThrow();
    private Meeting meeting;
    private Participation organizer;
    private Participation secretary;

    private static void session(Participation p, String from, String to) {
        p.connect(t(from), SEAT, SeatOccupation.Reason.FIRST_FREE).close(t(to));
    }

    @BeforeEach
    void setUp() {
        meeting = Fixtures.meeting();
        meeting.markStarted(t("10:00"));
        organizer = add(meeting, 1, Role.ORGANIZER);
        secretary = add(meeting, 2, Role.SECRETARY);
        Participation a = add(meeting, 3, Role.PARTICIPANT);
        add(meeting, 4, Role.PARTICIPANT);
        meeting.addAgendaItem(10, 2, "Второй пункт", 3);
        meeting.addAgendaItem(11, 1, "Первый пункт", 1);
        session(organizer, "10:00", "11:00");
        session(secretary, "10:00", "11:00");
        session(a, "10:00", "10:20");
        session(a, "10:15", "10:40");   // пересекается с предыдущим (повторное подключение)
        session(a, "10:50", "10:55");
        meeting.addDecision(new Decision(11, "Утвердить план", 3, "2026-10-27", secretary, t("10:10")));
        meeting.markEnded(t("11:00"));
    }

    @Test
    @DisplayName("пересекающиеся сеансы не учитываются дважды: 40 + 5 = 45 мин, «присутствовал»")
    void attendance() {
        List<AttendanceRecord> att = new AttendanceCalculator(50).calculate(meeting);
        assertEquals(45, att.get(2).minutes());
        assertEquals(AttendanceRecord.Status.PRESENT, att.get(2).status());
        assertEquals(AttendanceRecord.Status.ABSENT, att.get(3).status());
    }

    @Test
    @DisplayName("пункты выводятся в порядке повестки; пункт без решения — предупреждение")
    void orderAndWarning() {
        Protocol p = ProtocolBuilder.standard().build(meeting);
        assertEquals("Первый пункт", p.decisionsByItem().keySet().iterator().next().title());
        assertEquals(0, p.errorCount());
        assertEquals(1, p.warningCount());
    }

    @Test
    @DisplayName("утвердить протокол может только организатор, и только один раз")
    void approval() {
        Protocol p = ProtocolBuilder.standard().build(meeting);
        assertEquals(ApprovalResult.NOT_ORGANIZER, p.approve(secretary, t("11:05")));
        assertEquals(ApprovalResult.OK, p.approve(organizer, t("11:05")));
        assertEquals(Protocol.Status.APPROVED, p.status());
        assertEquals(ApprovalResult.ALREADY_APPROVED, p.approve(organizer, t("11:05")));
    }

    @Test
    @DisplayName("две ошибки (ответственный вне совещания, срок в прошлом) блокируют утверждение")
    void errorsBlockApproval() {
        meeting.addDecision(new Decision(10, "Нанять тестировщика", 9, "2026-10-01", secretary, t("10:30")));
        Protocol p = ProtocolBuilder.standard().build(meeting);
        assertEquals(2, p.errorCount());
        assertEquals(ApprovalResult.HAS_ERRORS, p.approve(organizer, t("11:05")));
    }

    @Test
    @DisplayName("решение к несуществующему пункту и неверный срок выявляются")
    void unknownItemAndBadDeadline() {
        meeting.addDecision(new Decision(99, "Лишнее решение", 3, "2026-10-27", secretary, t("10:30")));
        meeting.addDecision(new Decision(10, "Без срока", 3, "завтра", secretary, t("10:31")));
        List<String> texts = ProtocolBuilder.standard().build(meeting).issues().stream().map(Issue::text).toList();
        assertEquals(List.of("Решение «Лишнее решение» относится к несуществующему пункту повестки",
                "Решение «Без срока»: срок не указан или указан неверно"), texts);
    }

    @Test
    @DisplayName("новое правило проверки добавляется без изменения ProtocolBuilder")
    void customCheck() {
        DecisionCheck within30days = (d, item, m) -> d.deadline() != null
                && d.deadline().isAfter(m.date().plusDays(30))
                ? Optional.of(Issue.error(DecisionCheck.label(d) + ": срок дальше 30 дней")) : Optional.empty();
        meeting.addDecision(new Decision(10, "Обновить сервер", 3, "2026-12-31", secretary, t("10:30")));
        ProtocolBuilder builder = new ProtocolBuilder(new AttendanceCalculator(50),
                List.of(new ResponsibleIsParticipantCheck(), new DeadlineCheck(), within30days),
                List.of(new ItemsWithoutDecisionCheck()));
        Protocol p = builder.build(meeting);
        assertEquals(1, p.errorCount());
        assertEquals("Решение «Обновить сервер»: срок дальше 30 дней", p.issues().get(0).text());
    }
}
