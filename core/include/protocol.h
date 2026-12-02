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

constexpr int PRESENCE_PERCENT = 50;  // порог «присутствовал»: не менее 50 % длительности

enum class AttendanceStatus { Present, Partial, Absent };

struct AttendanceRecord {
    int participantId = 0;
    int minutes = 0;  // суммарное время в совещании без двойного учёта
    AttendanceStatus status = AttendanceStatus::Absent;
};

struct ProtocolIssue {
    bool isError = false;  // ошибка блокирует утверждение, предупреждение — нет
    std::string text;
};

enum class ProtocolStatus { Draft, Approved };

struct Protocol {
    std::vector<AttendanceRecord> attendance;  // в порядке списка участников
    std::vector<int> itemOrder;  // индексы пунктов в порядке рассмотрения
    // индексы решений для каждого пункта повестки
    std::vector<std::vector<int>> decisionsOfItem;
    std::vector<ProtocolIssue> issues;
    int errorCount = 0;
    ProtocolStatus status = ProtocolStatus::Draft;
    int approvedBy = 0;
};

enum class ApproveResult { Ok, NotOrganizer, HasErrors, AlreadyApproved };

// Шаг 1 алгоритма: присутствие участников с объединением пересекающихся сеансов.
std::vector<AttendanceRecord> computeAttendance(const MeetingData& m);

// Шаги 1–4: формирование черновика протокола.
Protocol buildProtocol(const MeetingData& m);

// Шаг 5: утверждение протокола.
ApproveResult approveProtocol(Protocol& p, const MeetingData& m, int userId);

// Текст протокола для вывода и рассылки.
std::string formatProtocol(const Protocol& p, const MeetingData& m);
