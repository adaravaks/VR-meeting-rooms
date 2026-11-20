// meeting_types.h — данные виртуального совещания (процедурная реализация).
// Структуры содержат только данные; вся обработка выполняется свободными функциями.
#pragma once

#include <string>
#include <vector>

// Роль участника в совещании.
enum Role { ROLE_ORGANIZER, ROLE_SECRETARY, ROLE_PARTICIPANT };

// Участник совещания (соответствует сущностям «Пользователь» и «Участие»).
struct Participant {
    int id = 0;
    std::string name;
    Role role = ROLE_PARTICIPANT;
    int lastSeat = -1;  // последнее занятое место (для повторного подключения)
};

// Сеанс подключения: участник может подключаться несколько раз.
struct Session {
    int participantId = 0;
    int joinMin = 0;  // время входа, минуты от начала суток
    int leaveMin = -1;  // время выхода; -1 — сеанс ещё открыт
};

// Пункт повестки.
struct AgendaItem {
    int id = 0;
    int order = 0;
    std::string title;
    int speakerId = 0;
};

// Решение по пункту повестки.
struct Decision {
    int agendaItemId = 0;
    std::string text;
    int responsibleId = 0;
    std::string deadline;  // ГГГГ-ММ-ДД
    int recordedBy = 0;  // кто зафиксировал (секретарь или организатор)
    int recordedMin = 0;  // время фиксации
};

// Все сведения о совещании, необходимые для формирования протокола.
struct MeetingData {
    std::string topic;
    std::string date;  // ГГГГ-ММ-ДД
    int plannedStartMin = 0;
    int plannedEndMin = 0;
    int actualStartMin = -1;
    int actualEndMin = -1;
    std::vector<Participant> participants;
    std::vector<AgendaItem> agenda;
    std::vector<Session> sessions;
    std::vector<Decision> decisions;
};

// Вспомогательные функции для времени «ЧЧ:ММ».
int parseTime(const std::string& hhmm);  // -1 при ошибке формата
std::string formatTime(int minutes);
const char* roleName(Role role);
int findParticipant(const MeetingData& m, int participantId);  // индекс или -1
bool isValidDate(const std::string& iso);  // ГГГГ-ММ-ДД с учётом числа дней в месяце
