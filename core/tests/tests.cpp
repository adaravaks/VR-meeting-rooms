// tests.cpp — автоматические проверки алгоритмов (без внешних библиотек).
// Запуск: ctest (или напрямую программа meeting_tests).
#include <iostream>
#include <string>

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
    CHECK(assignSeat(s, 2, ROLE_PARTICIPANT, -1) == 1,
          "участник получает первое свободное место у экрана (1)");
    CHECK(assignSeat(s, 1, ROLE_ORGANIZER, -1) == 0,
          "организатор получает место во главе стола (0)");
    CHECK(assignSeat(s, 3, ROLE_PARTICIPANT, -1) == 2,
          "следующий участник садится напротив (2)");
    CHECK(assignSeat(s, 3, ROLE_PARTICIPANT, -1) == 2,
          "повторный запрос не меняет место");
    CHECK(releaseSeat(s, 2) == 1, "отключение освобождает место 1");
    CHECK(assignSeat(s, 4, ROLE_PARTICIPANT, -1) == 1,
          "новый участник занимает освободившееся место 1");
    CHECK(assignSeat(s, 2, ROLE_PARTICIPANT, 1) == 3,
          "прежнее место занято — выдаётся следующее свободное");
    releaseSeat(s, 3);
    CHECK(assignSeat(s, 3, ROLE_PARTICIPANT, 2) == 2,
          "при повторном подключении возвращается прежнее место");
    for (int id = 10; id < 14; ++id) assignSeat(s, id, ROLE_PARTICIPANT, -1);
    CHECK(assignSeat(s, 20, ROLE_PARTICIPANT, -1) == ROOM_FULL,
          "в заполненной переговорной места нет");
    SeatMap e;
    initSeats(e);
    for (int id = 10; id < 17; ++id) assignSeat(e, id, ROLE_PARTICIPANT, -1);
    CHECK(assignSeat(e, 30, ROLE_PARTICIPANT, -1) == ROOM_FULL,
          "место организатора не отдаётся участникам");
    CHECK(assignSeat(e, 1, ROLE_ORGANIZER, -1) == 0,
          "организатор садится на зарезервированное место");
}

static void testQueue() {
    std::cout << "Алгоритм 2. Очередь на выступление\n";
    SpeakQueue q;
    initQueue(q);
    CHECK(giveFloor(q) == NO_SPEAKER,
          "при пустой очереди слово никому не предоставляется");
    CHECK(raiseHand(q, 3) == RAISE_OK && raiseHand(q, 4) == RAISE_OK &&
              raiseHand(q, 5) == RAISE_OK,
          "три участника поднимают руку");
    CHECK(raiseHand(q, 4) == RAISE_ALREADY_IN_QUEUE, "повторная заявка не дублируется");
    CHECK(queuePosition(q, 5) == 3, "позиция участника в очереди определяется верно");
    CHECK(giveFloor(q) == 3, "слово получает первый поднявший руку");
    CHECK(raiseHand(q, 3) == RAISE_IS_SPEAKER, "выступающий не может встать в очередь");
    CHECK(lowerHand(q, 4) && queuePosition(q, 5) == 1,
          "опущенная рука удаляется, порядок сохраняется");
    CHECK(!lowerHand(q, 4), "повторное опускание руки ничего не меняет");
    for (int id = 10; id < 17; ++id) raiseHand(q, id);
    CHECK(raiseHand(q, 99) == RAISE_QUEUE_FULL, "переполнение очереди обрабатывается");
    CHECK(giveFloor(q) == 5 && giveFloor(q) == 10,
          "кольцевой буфер сохраняет порядок FIFO");
}

static MeetingData sampleMeeting() {
    MeetingData m;
    m.topic = "Тестовое совещание";
    m.date = "2026-10-20";
    m.plannedStartMin = 600;
    m.plannedEndMin = 660;
    m.actualStartMin = 600;
    m.actualEndMin = 660;
    m.participants = {{1, "Организатор", ROLE_ORGANIZER, -1},
                      {2, "Секретарь", ROLE_SECRETARY, -1},
                      {3, "Участник А", ROLE_PARTICIPANT, -1},
                      {4, "Участник Б", ROLE_PARTICIPANT, -1}};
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
    CHECK(att[2].status == ATT_PRESENT, "45 из 60 минут — «присутствовал»");
    CHECK(att[3].status == ATT_ABSENT, "участник без сеансов — «отсутствовал»");

    Protocol p = buildProtocol(m);
    CHECK(m.agenda[p.itemOrder[0]].title == "Первый пункт",
          "пункты выводятся в порядке повестки");
    CHECK(p.errorCount == 0 && p.issues.size() == 1,
          "пункт без решения даёт предупреждение, а не ошибку");
    CHECK(approveProtocol(p, m, 2) == APPROVE_NOT_ORGANIZER,
          "секретарь не может утвердить протокол");
    CHECK(approveProtocol(p, m, 1) == APPROVE_OK && p.status == PROTOCOL_APPROVED,
          "организатор утверждает протокол");

    MeetingData bad = sampleMeeting();
    bad.decisions.push_back({10, "Нанять тестировщика", 9, "2026-10-01", 2, 630});
    Protocol pb = buildProtocol(bad);
    CHECK(pb.errorCount == 2,
          "найдены две ошибки: ответственный вне совещания и срок в прошлом");
    CHECK(approveProtocol(pb, bad, 1) == APPROVE_HAS_ERRORS,
          "протокол с ошибками не утверждается");
}

int main() {
#ifdef _WIN32
    SetConsoleOutputCP(CP_UTF8);
#endif
    testSeating();
    testQueue();
    testProtocol();
    std::cout << "\nИтого: пройдено " << g_passed << ", не пройдено " << g_failed
              << "\n";
    return g_failed == 0 ? 0 : 1;
}
