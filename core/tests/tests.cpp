// tests.cpp — автоматические проверки алгоритмов (без внешних библиотек).
// Запуск: ctest (или напрямую программа meeting_tests).
#include <cstdio>
#include <fstream>
#include <iostream>
#include <string>

#include "meeting_log.h"
#include "protocol.h"
#include "seating.h"
#include "speak_queue.h"

#ifdef _WIN32
#define NOMINMAX
#include <windows.h>
#endif

static int g_failed = 0;
static int g_passed = 0;

#define CHECK(cond, name)                                          \
    do {                                                           \
        if (cond) {                                                \
            ++g_passed;                                            \
            std::cout << "  [OK]   " << name << "\n";              \
        } else {                                                   \
            ++g_failed;                                            \
            std::cout << "  [FAIL] " << name << "  (" #cond ")\n"; \
        }                                                          \
    } while (0)

static void testSeating() {
    std::cout << "Алгоритм 1. Распределение мест\n";
    SeatMap s;
    initSeats(s);
    CHECK(assignSeat(s, 2, Role::Participant, -1) == 1,
          "участник получает первое свободное место у экрана (1)");
    CHECK(assignSeat(s, 1, Role::Organizer, -1) == 0,
          "организатор получает место во главе стола (0)");
    CHECK(assignSeat(s, 3, Role::Participant, -1) == 2,
          "следующий участник садится напротив (2)");
    CHECK(assignSeat(s, 3, Role::Participant, -1) == 2,
          "повторный запрос не меняет место");
    CHECK(releaseSeat(s, 2) == 1, "отключение освобождает место 1");
    CHECK(assignSeat(s, 4, Role::Participant, -1) == 1,
          "новый участник занимает освободившееся место 1");
    CHECK(assignSeat(s, 2, Role::Participant, 1) == 3,
          "прежнее место занято — выдаётся следующее свободное");
    releaseSeat(s, 3);
    CHECK(assignSeat(s, 3, Role::Participant, 2) == 2,
          "при повторном подключении возвращается прежнее место");
    for (int id = 10; id < 14; ++id) assignSeat(s, id, Role::Participant, -1);
    CHECK(assignSeat(s, 20, Role::Participant, -1) == ROOM_FULL,
          "в заполненной переговорной места нет");
    SeatMap e;
    initSeats(e);
    for (int id = 10; id < 17; ++id) assignSeat(e, id, Role::Participant, -1);
    CHECK(assignSeat(e, 30, Role::Participant, -1) == ROOM_FULL,
          "место организатора не отдаётся участникам");
    CHECK(assignSeat(e, 1, Role::Organizer, -1) == 0,
          "организатор садится на зарезервированное место");

    SeatMap c;
    initSeats(c);
    assignSeat(c, 1, Role::Organizer, -1);
    assignSeat(c, 2, Role::Participant, -1);
    assignSeat(c, 3, Role::Participant, -1);
    CHECK(chooseSeat(c, 2, Role::Participant, 5) == ChooseResult::Ok && findSeat(c, 2) == 5 &&
              c.occupant[1] == FREE_SEAT,
          "участник пересаживается на свободное место, прежнее освобождается");
    CHECK(chooseSeat(c, 3, Role::Participant, 5) == ChooseResult::Taken, "занятое место выбрать нельзя");
    CHECK(chooseSeat(c, 3, Role::Participant, 0) == ChooseResult::OrganizerOnly,
          "место во главе стола участнику не выдаётся");
    CHECK(chooseSeat(c, 3, Role::Participant, 8) == ChooseResult::NoSuchSeat &&
              chooseSeat(c, 3, Role::Participant, -1) == ChooseResult::NoSuchSeat,
          "номер места вне 0..7 отклоняется");
}

static void testQueue() {
    std::cout << "Алгоритм 2. Очередь на выступление\n";
    SpeakQueue q;
    initQueue(q);
    CHECK(giveFloor(q) == NO_SPEAKER,
          "при пустой очереди слово никому не предоставляется");
    CHECK(raiseHand(q, 3) == RaiseResult::Ok, "первый участник поднимает руку");
    CHECK(raiseHand(q, 4) == RaiseResult::Ok, "второй участник поднимает руку");
    CHECK(raiseHand(q, 5) == RaiseResult::Ok, "третий участник поднимает руку");
    CHECK(raiseHand(q, 4) == RaiseResult::AlreadyInQueue, "повторная заявка не дублируется");
    CHECK(queuePosition(q, 5) == 3, "позиция участника в очереди определяется верно");
    CHECK(giveFloor(q) == 3, "слово получает первый поднявший руку");
    CHECK(raiseHand(q, 3) == RaiseResult::IsSpeaker, "выступающий не может встать в очередь");
    CHECK(lowerHand(q, 4), "опущенная рука удаляется из очереди");
    CHECK(queuePosition(q, 5) == 1, "после удаления порядок очереди сохраняется");
    CHECK(!lowerHand(q, 4), "повторное опускание руки ничего не меняет");
    for (int id = 10; id < 17; ++id) raiseHand(q, id);
    CHECK(raiseHand(q, 99) == RaiseResult::QueueFull, "переполнение очереди обрабатывается");
    CHECK(giveFloor(q) == 5, "слово получает следующий по порядку (FIFO)");
    CHECK(giveFloor(q) == 10, "кольцевой буфер сохраняет порядок FIFO после переноса");
}

static MeetingData sampleMeeting() {
    MeetingData m;
    m.topic = "Тестовое совещание";
    m.date = "2026-10-20";
    m.plannedStartMin = 600;
    m.plannedEndMin = 660;
    m.actualStartMin = 600;
    m.actualEndMin = 660;
    m.participants = {{1, "Организатор", Role::Organizer, -1},
                      {2, "Секретарь", Role::Secretary, -1},
                      {3, "Участник А", Role::Participant, -1},
                      {4, "Участник Б", Role::Participant, -1}};
    m.agenda = {{10, 2, "Второй пункт", 3}, {11, 1, "Первый пункт", 1}};
    m.sessions = {{1, 600, 660},
                  {2, 600, 660},
                  {3, 600, 620},
                  {3, 615, 640},  // пересекающиеся сеансы (повторное подключение)
                  {3, 650, 655}};
    m.decisions = {{11, "Утвердить план", 3, "2026-10-27", 2, 610}};
    return m;
}

static void testProtocol() {
    std::cout << "Алгоритм 3. Формирование и утверждение протокола\n";
    MeetingData m = sampleMeeting();
    std::vector<AttendanceRecord> att = computeAttendance(m);
    CHECK(att[2].minutes == 45,
          "пересекающиеся сеансы не учитываются дважды (40 + 5 = 45 мин)");
    CHECK(att[2].status == AttendanceStatus::Present, "45 из 60 минут — «присутствовал»");
    CHECK(att[3].status == AttendanceStatus::Absent, "участник без сеансов — «отсутствовал»");

    Protocol p = buildProtocol(m);
    CHECK(m.agenda[p.itemOrder[0]].title == "Первый пункт",
          "пункты выводятся в порядке повестки");
    CHECK(p.issues.size() == 1, "пункт без решения даёт замечание");
    CHECK(p.errorCount == 0, "это замечание – предупреждение, а не ошибка");
    CHECK(approveProtocol(p, m, 2) == ApproveResult::NotOrganizer,
          "секретарь не может утвердить протокол");
    CHECK(approveProtocol(p, m, 1) == ApproveResult::Ok, "организатор утверждает протокол");
    CHECK(p.status == ProtocolStatus::Approved, "статус протокола – «утверждён»");

    MeetingData bad = sampleMeeting();
    bad.decisions.push_back({10, "Нанять тестировщика", 9, "2026-10-01", 2, 630});
    Protocol pb = buildProtocol(bad);
    CHECK(pb.errorCount == 2,
          "найдены две ошибки: ответственный вне совещания и срок в прошлом");
    CHECK(approveProtocol(pb, bad, 1) == ApproveResult::HasErrors,
          "протокол с ошибками не утверждается");
}

// ---- Чтение и воспроизведение журнала (по замечаниям рецензии) ----

static bool loadText(const std::string& text, MeetingData& m,
                     std::vector<LogEvent>& ev) {
    const char* path = "test_journal.tmp";
    {
        std::ofstream out(path, std::ios::binary);
        out << text;
    }
    std::string error;
    bool ok = loadMeetingLog(path, m, ev, error);
    std::remove(path);
    return ok;
}

static const std::string kHeader =
    "MEETING|Тест|2026-10-20|10:00|11:00\n"
    "PARTICIPANT|1|Организатор|organizer\n"
    "PARTICIPANT|2|Секретарь|secretary\n"
    "PARTICIPANT|3|Участник|participant\n"
    "AGENDA|1|1|Пункт|1\n";

static bool loadFails(const std::string& text) {
    MeetingData m;
    std::vector<LogEvent> ev;
    return !loadText(text, m, ev);
}

static ReplayResult replayText(const std::string& events, MeetingData& m) {
    std::vector<LogEvent> ev;
    loadText(kHeader + events, m, ev);
    return replayMeeting(m, ev);
}

static bool logHas(const ReplayResult& r, const std::string& text) {
    for (const std::string& line : r.log) {
        if (line.find(text) != std::string::npos) return true;
    }
    return false;
}

static void testLog() {
    std::cout << "Чтение журнала\n";
    CHECK(loadFails(kHeader + "PARTICIPANT|99999999999|Х|participant\n"),
          "идентификатор вне диапазона int отклоняется без аварийного завершения");
    CHECK(loadFails(kHeader + "PARTICIPANT|0|Ноль|participant\n"),
          "идентификатор 0 отклоняется");
    CHECK(loadFails(kHeader + "PARTICIPANT|3|Дубль|participant\n"),
          "повторный идентификатор участника отклоняется");
    CHECK(loadFails("MEETING|Тест|2026-13-99|10:00|11:00\n"),
          "неверная дата совещания отклоняется");
    CHECK(loadFails("MEETING|Тест|2026-10-20|25:00|11:00\n"),
          "неверное время совещания отклоняется");
    CHECK(loadFails(kHeader + "10:05|JOIN|1\n10:00|JOIN|3\n"),
          "события не в хронологическом порядке отклоняются");
    CHECK(!isValidDate("2026-02-31"), "дата 31 февраля неверна");
    CHECK(isValidDate("2028-02-29"), "29 февраля високосного года – верная дата");
}

static void testReplay() {
    std::cout << "Воспроизведение журнала\n";
    MeetingData m1;
    ReplayResult r1 = replayText(
        "10:00|JOIN|1\n10:00|JOIN|3\n10:05|JOIN|3\n10:10|LEAVE|3\n11:00|END|1\n", m1);
    CHECK(m1.sessions.size() == 2,
          "повторный JOIN без LEAVE не открывает второй сеанс");
    CHECK(r1.protocol.attendance[2].minutes == 10,
          "присутствие считается по фактическому сеансу (10 мин, а не 60)");

    MeetingData m2;
    ReplayResult r2 = replayText(
        "10:00|JOIN|1\n10:00|JOIN|2\n10:30|END|1\n10:31|APPROVE|1\n"
        "10:32|DECISION|2|1|Поздно|1|2026-10-30\n10:33|END|1\n",
        m2);
    CHECK(m2.decisions.empty(), "после END решения не принимаются");
    CHECK(r2.protocol.status == ProtocolStatus::Approved,
          "повторный END не сбрасывает утверждённый протокол");

    MeetingData m3;
    ReplayResult r3 =
        replayText("10:00|JOIN|1\n10:01|LEAVE|3\n10:02|RAISE|3\n10:03|FLOOR|1\n", m3);
    CHECK(!logHas(r3, "место -1"),
          "LEAVE без JOIN не освобождает несуществующее место");
    CHECK(logHas(r3, "очередь пуста"), "неподключённый участник не встаёт в очередь");

    MeetingData m4;
    replayText("10:00|JOIN|1\n10:05|DECISION|1|1|Решение|1|2026-10-30\n", m4);
    CHECK(m4.decisions.size() == 1,
          "если секретарь не подключён, решение фиксирует организатор");

    MeetingData m5;
    ReplayResult r5 = replayText(
        "10:00|JOIN|1\n10:00|JOIN|3\n10:02|SEAT|3|6\n10:03|SEAT|3|0\n"
        "10:10|LEAVE|3\n10:12|JOIN|3\n",
        m5);
    CHECK(logHas(r5, "смена места: Участник -> место 6"), "SEAT пересаживает участника");
    CHECK(logHas(r5, "закреплено за организатором"), "SEAT на место организатора отклоняется");
    CHECK(logHas(r5, "место 6, справа, 3-е от экрана (прежнее место)"),
          "после разрыва связи участник возвращается на выбранное место");
}

int main() {
#ifdef _WIN32
    SetConsoleOutputCP(CP_UTF8);
#endif
    testSeating();
    testQueue();
    testProtocol();
    testLog();
    testReplay();
    std::cout << "\nИтого: пройдено " << g_passed << ", не пройдено " << g_failed
              << "\n";
    return g_failed == 0 ? 0 : 1;
}
