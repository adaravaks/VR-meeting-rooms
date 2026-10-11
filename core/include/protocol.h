// protocol.h — алгоритм 3: формирование и утверждение протокола совещания.
//
// По данным совещания (участники, сеансы подключения, повестка, решения) программа
// рассчитывает присутствие, группирует решения по пунктам повестки, проверяет их
// полноту и формирует текст протокола. Утвердить протокол может только организатор
// и только при отсутствии ошибок.
#pragma once

#include <string>
#include <vector>

#include "meeting_types.h"

const int PRESENCE_PERCENT = 50;   // порог «присутствовал»: не менее 50 % длительности

enum AttendanceStatus { ATT_PRESENT, ATT_PARTIAL, ATT_ABSENT };

struct AttendanceRecord {
    int participantId = 0;
    int minutes = 0;               // суммарное время в совещании без двойного учёта
    AttendanceStatus status = ATT_ABSENT;
};

struct ProtocolIssue {
    bool isError = false;          // ошибка блокирует утверждение, предупреждение — нет
    std::string text;
};

enum ProtocolStatus { PROTOCOL_DRAFT, PROTOCOL_APPROVED };

struct Protocol {
    std::vector<AttendanceRecord> attendance;       // в порядке списка участников
    std::vector<int> itemOrder;                     // индексы пунктов в порядке рассмотрения
    std::vector<std::vector<int>> decisionsOfItem;  // индексы решений для каждого пункта
    std::vector<ProtocolIssue> issues;
    int errorCount = 0;
    ProtocolStatus status = PROTOCOL_DRAFT;
    int approvedBy = 0;
};

enum ApproveResult { APPROVE_OK, APPROVE_NOT_ORGANIZER, APPROVE_HAS_ERRORS, APPROVE_ALREADY_APPROVED };

// Шаг 1 алгоритма: присутствие участников с объединением пересекающихся сеансов.
std::vector<AttendanceRecord> computeAttendance(const MeetingData& m);

// Шаги 1–4: формирование черновика протокола.
Protocol buildProtocol(const MeetingData& m);

// Шаг 5: утверждение протокола.
ApproveResult approveProtocol(Protocol& p, const MeetingData& m, int userId);

// Текст протокола для вывода и рассылки.
std::string formatProtocol(const Protocol& p, const MeetingData& m);
