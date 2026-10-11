// protocol.cpp — формирование и утверждение протокола совещания.
#include "protocol.h"

#include <algorithm>
#include <cctype>
#include <unordered_map>

namespace {

// Дата ГГГГ-ММ-ДД -> ДД.ММ.ГГГГ (для текста протокола).
std::string formatDate(const std::string& iso) {
    if (iso.size() != 10) {
        return iso;
    }
    return iso.substr(8, 2) + "." + iso.substr(5, 2) + "." + iso.substr(0, 4);
}

bool isValidDate(const std::string& s) {
    if (s.size() != 10 || s[4] != '-' || s[7] != '-') {
        return false;
    }
    for (int i = 0; i < 10; ++i) {
        if (i != 4 && i != 7 && !std::isdigit(static_cast<unsigned char>(s[i]))) {
            return false;
        }
    }
    int month = std::stoi(s.substr(5, 2));
    int day = std::stoi(s.substr(8, 2));
    return month >= 1 && month <= 12 && day >= 1 && day <= 31;
}

std::string participantName(const MeetingData& m, int id) {
    int idx = findParticipant(m, id);
    return idx >= 0 ? m.participants[idx].name : "участник №" + std::to_string(id);
}

void addIssue(Protocol& p, bool isError, const std::string& text) {
    p.issues.push_back({isError, text});
    if (isError) {
        p.errorCount++;
    }
}

}  // namespace

std::vector<AttendanceRecord> computeAttendance(const MeetingData& m) {
    int start = m.actualStartMin >= 0 ? m.actualStartMin : m.plannedStartMin;
    int end = m.actualEndMin >= 0 ? m.actualEndMin : m.plannedEndMin;
    int duration = std::max(end - start, 1);

    // Копируем сеансы, закрываем незавершённые и обрезаем по границам совещания.
    std::vector<Session> s;
    for (const Session& x : m.sessions) {
        Session c = x;
        if (c.leaveMin < 0 || c.leaveMin > end) c.leaveMin = end;
        if (c.joinMin < start) c.joinMin = start;
        if (c.leaveMin > c.joinMin) s.push_back(c);
    }
    // Сортировка по участнику и времени входа — O(m log m).
    std::sort(s.begin(), s.end(), [](const Session& a, const Session& b) {
        if (a.participantId != b.participantId)
            return a.participantId < b.participantId;
        return a.joinMin < b.joinMin;
    });

    // Один проход: объединяем пересекающиеся сеансы каждого участника и суммируем
    // время.
    std::unordered_map<int, int> total;
    size_t i = 0;
    while (i < s.size()) {
        int pid = s[i].participantId;
        int curStart = s[i].joinMin;
        int curEnd = s[i].leaveMin;
        int sum = 0;
        ++i;
        while (i < s.size() && s[i].participantId == pid) {
            if (s[i].joinMin <= curEnd) {  // сеансы пересекаются — объединяем
                curEnd = std::max(curEnd, s[i].leaveMin);
            } else {  // разрыв — закрываем интервал
                sum += curEnd - curStart;
                curStart = s[i].joinMin;
                curEnd = s[i].leaveMin;
            }
            ++i;
        }
        sum += curEnd - curStart;
        total[pid] = sum;
    }

    std::vector<AttendanceRecord> result;
    for (const Participant& p : m.participants) {
        AttendanceRecord r;
        r.participantId = p.id;
        auto it = total.find(p.id);
        r.minutes = it != total.end() ? it->second : 0;
        if (r.minutes * 100 >= PRESENCE_PERCENT * duration)
            r.status = ATT_PRESENT;
        else if (r.minutes > 0)
            r.status = ATT_PARTIAL;
        else
            r.status = ATT_ABSENT;
        result.push_back(r);
    }
    return result;
}

Protocol buildProtocol(const MeetingData& m) {
    Protocol p;
    // Шаг 1. Присутствие.
    p.attendance = computeAttendance(m);

    // Шаг 2. Порядок пунктов повестки и словари для поиска за O(1).
    int a = static_cast<int>(m.agenda.size());
    for (int i = 0; i < a; ++i) p.itemOrder.push_back(i);
    std::sort(p.itemOrder.begin(), p.itemOrder.end(),
              [&m](int x, int y) { return m.agenda[x].order < m.agenda[y].order; });
    std::unordered_map<int, int> itemIndex;
    for (int i = 0; i < a; ++i) itemIndex[m.agenda[i].id] = i;
    std::unordered_map<int, int> participantIndex;
    for (int i = 0; i < static_cast<int>(m.participants.size()); ++i) {
        participantIndex[m.participants[i].id] = i;
    }

    // Шаг 3. Проверка каждого решения и распределение по пунктам повестки.
    p.decisionsOfItem.assign(a, std::vector<int>());
    for (int d = 0; d < static_cast<int>(m.decisions.size()); ++d) {
        const Decision& dec = m.decisions[d];
        std::string label = "Решение «" + dec.text + "»";
        auto it = itemIndex.find(dec.agendaItemId);
        if (it == itemIndex.end()) {
            addIssue(p, true, label + " относится к несуществующему пункту повестки");
            continue;
        }
        if (dec.text.empty()) {
            addIssue(p, true,
                     "В пункте «" + m.agenda[it->second].title +
                         "» есть решение без формулировки");
        }
        if (participantIndex.find(dec.responsibleId) == participantIndex.end()) {
            addIssue(p, true,
                     label + ": ответственный не является участником совещания");
        }
        if (!isValidDate(dec.deadline)) {
            addIssue(p, true, label + ": срок не указан или указан неверно");
        } else if (dec.deadline < m.date) {
            addIssue(p, true, label + ": срок раньше даты совещания");
        }
        p.decisionsOfItem[it->second].push_back(d);
    }

    // Шаг 4. Пункты без решений — предупреждение (решение может быть «принять к
    // сведению»).
    for (int i : p.itemOrder) {
        if (p.decisionsOfItem[i].empty()) {
            addIssue(p, false,
                     "По пункту «" + m.agenda[i].title + "» решение не зафиксировано");
        }
    }
    p.status = PROTOCOL_DRAFT;
    return p;
}

ApproveResult approveProtocol(Protocol& p, const MeetingData& m, int userId) {
    int idx = findParticipant(m, userId);
    if (idx < 0 || m.participants[idx].role != ROLE_ORGANIZER) {
        return APPROVE_NOT_ORGANIZER;
    }
    if (p.status == PROTOCOL_APPROVED) {
        return APPROVE_ALREADY_APPROVED;
    }
    if (p.errorCount > 0) {
        return APPROVE_HAS_ERRORS;
    }
    p.status = PROTOCOL_APPROVED;
    p.approvedBy = userId;
    return APPROVE_OK;
}

std::string formatProtocol(const Protocol& p, const MeetingData& m) {
    std::string out;
    out += "ПРОТОКОЛ СОВЕЩАНИЯ\n";
    out += "Тема: " + m.topic + "\n";
    out += "Дата: " + formatDate(m.date) + ", время: " + formatTime(m.actualStartMin) +
           "–" + formatTime(m.actualEndMin) + "\n";
    out += std::string("Статус: ") +
           (p.status == PROTOCOL_APPROVED ? "утверждён" : "черновик") + "\n\n";

    const char* titles[3] = {
        "Присутствовали:", "Присутствовали частично:", "Отсутствовали:"};
    const AttendanceStatus kinds[3] = {ATT_PRESENT, ATT_PARTIAL, ATT_ABSENT};
    for (int k = 0; k < 3; ++k) {
        std::string block;
        int n = 0;
        for (size_t i = 0; i < p.attendance.size(); ++i) {
            const AttendanceRecord& r = p.attendance[i];
            if (r.status != kinds[k]) continue;
            const Participant& who = m.participants[i];
            block += "  " + std::to_string(++n) + ". " + who.name + " (" +
                     roleName(who.role) + ")";
            if (kinds[k] != ATT_ABSENT)
                block += " — " + std::to_string(r.minutes) + " мин";
            block += "\n";
        }
        if (n > 0) out += std::string(titles[k]) + "\n" + block;
    }

    out += "\nПовестка и решения:\n";
    int num = 0;
    for (int i : p.itemOrder) {
        const AgendaItem& item = m.agenda[i];
        ++num;
        out += "  " + std::to_string(num) + ". " + item.title;
        if (item.speakerId != 0)
            out += " (докладчик: " + participantName(m, item.speakerId) + ")";
        out += "\n";
        if (p.decisionsOfItem[i].empty()) {
            out += "     Решение не зафиксировано.\n";
        }
        int dn = 0;
        for (int d : p.decisionsOfItem[i]) {
            const Decision& dec = m.decisions[d];
            out += "     " + std::to_string(num) + "." + std::to_string(++dn) + ". " +
                   dec.text + "\n";
            out += "          Ответственный: " + participantName(m, dec.responsibleId) +
                   "; срок: " + formatDate(dec.deadline) + "\n";
        }
    }

    if (!p.issues.empty()) {
        out += "\nЗамечания к протоколу:\n";
        for (const ProtocolIssue& is : p.issues) {
            out += std::string("  [") + (is.isError ? "ошибка" : "предупреждение") +
                   "] " + is.text + "\n";
        }
    }

    std::string secretary = "не назначен (функции выполнял организатор)";
    for (const Participant& x : m.participants) {
        if (x.role == ROLE_SECRETARY) secretary = x.name;
    }
    out += "\nСекретарь: " + secretary + "\n";
    out += "Утвердил: " +
           (p.status == PROTOCOL_APPROVED ? participantName(m, p.approvedBy)
                                          : std::string("— (протокол не утверждён)")) +
           "\n";
    return out;
}
