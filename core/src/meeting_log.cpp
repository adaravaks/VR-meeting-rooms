// meeting_log.cpp — чтение журнала событий и воспроизведение совещания.
#include "meeting_log.h"

#include <charconv>
#include <fstream>
#include <sstream>

#include "seating.h"
#include "speak_queue.h"

namespace {

std::vector<std::string> split(const std::string& line, char sep) {
    std::vector<std::string> parts;
    std::string cur;
    std::istringstream in(line);
    while (std::getline(in, cur, sep)) parts.push_back(cur);
    if (!line.empty() && line.back() == sep) parts.push_back("");
    return parts;
}

// Целое неотрицательное число без знака; число вне диапазона int считается ошибкой
// (std::stoi в этом случае бросал исключение и программа завершалась аварийно).
bool toInt(const std::string& s, int& out) {
    if (s.empty()) return false;
    for (char c : s) {
        if (c < '0' || c > '9') return false;
    }
    int value = 0;
    auto [end, ec] = std::from_chars(s.data(), s.data() + s.size(), value);
    if (ec != std::errc() || end != s.data() + s.size()) return false;
    out = value;
    return true;
}

Role parseRole(const std::string& s) {
    if (s == "organizer") return Role::Organizer;
    if (s == "secretary") return Role::Secretary;
    return Role::Participant;
}

std::string seatName(int seat) {
    if (seat == 0) return "место 0, во главе стола";
    int row = (seat + 1) / 2;
    return "место " + std::to_string(seat) + ", " +
           (seat % 2 == 1 ? "слева" : "справа") + ", " + std::to_string(row) +
           "-е от экрана";
}

std::string nameOf(const MeetingData& m, int pid) {
    int idx = findParticipant(m, pid);
    return idx >= 0 ? m.participants[idx].name : "№" + std::to_string(pid);
}

std::string queueText(const MeetingData& m, const SpeakQueue& q) {
    if (q.size == 0) return "очередь пуста";
    std::string s = "очередь: ";
    for (int i = 0; i < q.size; ++i) {
        if (i > 0) s += ", ";
        s += nameOf(m, queueAt(q, i));
    }
    return s;
}

// Секретарь назначен и сейчас подключён (сидит за столом).
bool secretaryOnline(const MeetingData& m, const SeatMap& seats) {
    for (const Participant& p : m.participants) {
        if (p.role == Role::Secretary && findSeat(seats, p.id) >= 0) return true;
    }
    return false;
}

void closeSession(MeetingData& m, int pid, int timeMin) {
    for (int i = static_cast<int>(m.sessions.size()) - 1; i >= 0; --i) {
        if (m.sessions[i].participantId == pid && m.sessions[i].leaveMin < 0) {
            m.sessions[i].leaveMin = timeMin;
            return;
        }
    }
}

}  // namespace

bool loadMeetingLog(const std::string& path, MeetingData& m,
                    std::vector<LogEvent>& events, std::string& error) {
    std::ifstream in(path);
    if (!in) {
        error = "не удалось открыть файл " + path;
        return false;
    }
    std::string line;
    int lineNo = 0;
    while (std::getline(in, line)) {
        ++lineNo;
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (lineNo == 1 && line.size() >= 3 &&
            static_cast<unsigned char>(line[0]) == 0xEF) {
            line = line.substr(3);  // пропуск метки порядка байтов UTF-8
        }
        if (line.empty() || line[0] == '#') continue;
        std::vector<std::string> f = split(line, '|');
        const std::string where = "строка " + std::to_string(lineNo) + ": ";
        if (f[0] == "MEETING") {
            if (f.size() < 5) {
                error = where + "MEETING|тема|дата|начало|окончание";
                return false;
            }
            m.topic = f[1];
            m.date = f[2];
            m.plannedStartMin = parseTime(f[3]);
            m.plannedEndMin = parseTime(f[4]);
            if (!isValidDate(m.date) || m.plannedStartMin < 0 ||
                m.plannedEndMin <= m.plannedStartMin) {
                error = where + "неверная дата или время совещания";
                return false;
            }
        } else if (f[0] == "PARTICIPANT") {
            Participant p;
            if (f.size() < 4 || !toInt(f[1], p.id)) {
                error = where + "PARTICIPANT|id|ФИО|роль";
                return false;
            }
            if (p.id <= 0) {  // 0 занят маркерами FREE_SEAT и NO_SPEAKER
                error = where + "идентификатор участника должен быть больше 0";
                return false;
            }
            if (findParticipant(m, p.id) >= 0) {
                error = where + "участник с идентификатором " + f[1] + " уже указан";
                return false;
            }
            p.name = f[2];
            p.role = parseRole(f[3]);
            m.participants.push_back(p);
        } else if (f[0] == "AGENDA") {
            AgendaItem a;
            if (f.size() < 5 || !toInt(f[1], a.id) || !toInt(f[2], a.order) ||
                !toInt(f[4], a.speakerId)) {
                error = where + "AGENDA|id|порядок|формулировка|докладчик";
                return false;
            }
            a.title = f[3];
            m.agenda.push_back(a);
        } else {
            LogEvent e;
            e.timeMin = parseTime(f[0]);
            if (e.timeMin < 0 || f.size() < 2) {
                error = where + "ожидается ЧЧ:ММ|СОБЫТИЕ|...";
                return false;
            }
            if (!events.empty() && e.timeMin < events.back().timeMin) {
                error = where + "события должны идти в хронологическом порядке";
                return false;
            }
            e.type = f[1];
            e.args.assign(f.begin() + 2, f.end());
            e.lineNo = lineNo;
            events.push_back(e);
        }
    }
    return true;
}

namespace {

// Состояние воспроизведения: то, что меняется от события к событию.
struct Replay {
    explicit Replay(MeetingData& meeting) : m(meeting) {
        initSeats(seats);
        initQueue(q);
    }

    MeetingData& m;
    ReplayResult r;
    SeatMap seats{};
    SpeakQueue q{};
    bool ended = false;  // после END принимается только APPROVE

    void say(const LogEvent& e, const std::string& text) {
        r.log.push_back(formatTime(e.timeMin) + "  " + text);
    }
};

// Обработчик события. Вызывается, когда участник найден и общие проверки пройдены.
using Handler = void (*)(Replay&, const LogEvent&, Participant&);

void onJoin(Replay& s, const LogEvent& e, Participant& who) {
    if (s.m.actualStartMin < 0) s.m.actualStartMin = e.timeMin;
    int current = findSeat(s.seats, who.id);
    if (current >= 0) {  // повторный JOIN без LEAVE не открывает второй сеанс
        s.say(e, who.name + " уже подключён(а), " + seatName(current));
        return;
    }
    int seat = assignSeat(s.seats, who.id, who.role, who.lastSeat);
    if (seat == ROOM_FULL) {
        s.say(e, who.name + ": свободных мест нет");
        return;
    }
    bool returned = (seat == who.lastSeat);
    who.lastSeat = seat;
    s.m.sessions.push_back({who.id, e.timeMin, -1});
    s.say(e, "подключение: " + who.name + " -> " + seatName(seat) +
                 (returned ? " (прежнее место)" : ""));
}

void onLeave(Replay& s, const LogEvent& e, Participant& who) {
    closeSession(s.m, who.id, e.timeMin);
    int seat = releaseSeat(s.seats, who.id);
    bool wasInQueue = lowerHand(s.q, who.id);
    if (s.q.currentSpeaker == who.id) s.q.currentSpeaker = NO_SPEAKER;
    s.say(e, "отключение: " + who.name + ", освобождено место " + std::to_string(seat) +
                 (wasInQueue ? "; заявка снята, " + queueText(s.m, s.q) : ""));
}

void onSeat(Replay& s, const LogEvent& e, Participant& who) {
    int seat = -1;
    if (e.args.size() < 2 || !toInt(e.args[1], seat)) seat = -1;
    int before = findSeat(s.seats, who.id);
    switch (chooseSeat(s.seats, who.id, who.role, seat)) {
        case ChooseResult::Ok:
            who.lastSeat = seat;
            s.say(e, "смена места: " + who.name + " -> " + seatName(seat) + " (было место " +
                         std::to_string(before) + ")");
            break;
        case ChooseResult::NoSuchSeat:
            s.say(e, who.name + ": места " + (e.args.size() < 2 ? std::string("?") : e.args[1]) +
                         " в переговорной нет");
            break;
        case ChooseResult::SameSeat:
            s.say(e, who.name + " уже сидит на месте " + std::to_string(seat));
            break;
        case ChooseResult::OrganizerOnly:
            s.say(e, who.name + ": место во главе стола закреплено за организатором");
            break;
        case ChooseResult::Taken:
            s.say(e, who.name + ": " + seatName(seat) + " занято (" +
                         nameOf(s.m, s.seats.occupant[seat]) + ")");
            break;
    }
}

void onRaise(Replay& s, const LogEvent& e, Participant& who) {
    switch (raiseHand(s.q, who.id)) {
        case RaiseResult::Ok:
            s.say(e, who.name + " поднимает руку: позиция " +
                         std::to_string(queuePosition(s.q, who.id)) + "; " + queueText(s.m, s.q));
            break;
        case RaiseResult::AlreadyInQueue:
            s.say(e, who.name + " уже в очереди (позиция " +
                         std::to_string(queuePosition(s.q, who.id)) +
                         "), повторная заявка не создана");
            break;
        case RaiseResult::IsSpeaker:
            s.say(e, who.name + " уже выступает, заявка не нужна");
            break;
        case RaiseResult::QueueFull:
            s.say(e, "очередь заполнена, заявка " + who.name + " отклонена");
            break;
    }
}

void onLower(Replay& s, const LogEvent& e, Participant& who) {
    bool ok = lowerHand(s.q, who.id);
    s.say(e, who.name + (ok ? " опускает руку; " + queueText(s.m, s.q) : " не был(а) в очереди"));
}

void onFloor(Replay& s, const LogEvent& e, Participant& who) {
    if (who.role != Role::Organizer) {
        s.say(e, who.name + ": предоставлять слово может только организатор");
        return;
    }
    int next = giveFloor(s.q);
    if (next == NO_SPEAKER) {
        s.say(e, "организатор предоставляет слово: очередь пуста");
    } else {
        s.say(e, "слово предоставлено: " + nameOf(s.m, next) + "; " + queueText(s.m, s.q));
    }
}

void onDecision(Replay& s, const LogEvent& e, Participant& who) {
    bool allowed = who.role == Role::Secretary ||
                   (who.role == Role::Organizer && !secretaryOnline(s.m, s.seats));
    if (!allowed) {
        s.say(e, who.name + ": фиксировать решения может секретарь, а в его отсутствие — организатор");
        return;
    }
    Decision d;
    if (e.args.size() < 5 || !toInt(e.args[1], d.agendaItemId)) {
        s.say(e, "строка " + std::to_string(e.lineNo) + ": DECISION|кто|пункт|текст|ответственный|срок");
        return;
    }
    d.text = e.args[2];
    if (!toInt(e.args[3], d.responsibleId)) d.responsibleId = 0;
    d.deadline = e.args[4];
    d.recordedBy = who.id;
    d.recordedMin = e.timeMin;
    s.m.decisions.push_back(d);
    s.say(e, who.name + " фиксирует решение по пункту " + e.args[1] + ": " + d.text);
}

void onEnd(Replay& s, const LogEvent& e, Participant& who) {
    if (who.role != Role::Organizer) {
        s.say(e, who.name + ": завершить встречу может только организатор");
        return;
    }
    s.ended = true;
    s.m.actualEndMin = e.timeMin;
    for (Session& session : s.m.sessions) {
        if (session.leaveMin < 0) session.leaveMin = e.timeMin;
    }
    s.r.protocol = buildProtocol(s.m);
    s.r.protocolBuilt = true;
    int warnings = static_cast<int>(s.r.protocol.issues.size()) - s.r.protocol.errorCount;
    s.say(e, "встреча завершена; черновик протокола: ошибок " +
                 std::to_string(s.r.protocol.errorCount) + ", предупреждений " +
                 std::to_string(warnings));
}

void onApprove(Replay& s, const LogEvent& e, Participant& who) {
    if (!s.r.protocolBuilt) {
        s.say(e, "протокол ещё не сформирован");
        return;
    }
    switch (approveProtocol(s.r.protocol, s.m, who.id)) {
        case ApproveResult::Ok:
            s.say(e, "протокол утверждён: " + who.name);
            break;
        case ApproveResult::NotOrganizer:
            s.say(e, who.name + ": утвердить протокол может только организатор");
            break;
        case ApproveResult::HasErrors:
            s.say(e, "утверждение отклонено: в протоколе есть ошибки");
            break;
        case ApproveResult::AlreadyApproved:
            s.say(e, "протокол уже утверждён");
            break;
    }
}

// Таблица событий журнала: новое событие — новая строка и новый обработчик,
// существующие обработчики при этом не меняются.
struct EventKind {
    const char* type;
    Handler handle;
};
constexpr EventKind kEvents[] = {
    {"JOIN", onJoin},   {"LEAVE", onLeave},       {"SEAT", onSeat},
    {"RAISE", onRaise}, {"LOWER", onLower},       {"FLOOR", onFloor},
    {"DECISION", onDecision}, {"END", onEnd},     {"APPROVE", onApprove},
};

Handler findHandler(const std::string& type) {
    for (const EventKind& k : kEvents) {
        if (type == k.type) return k.handle;
    }
    return nullptr;
}

}  // namespace

ReplayResult replayMeeting(MeetingData& m, const std::vector<LogEvent>& events) {
    Replay s(m);
    for (const LogEvent& e : events) {
        int pid = 0;
        if (e.args.empty() || !toInt(e.args[0], pid) || findParticipant(m, pid) < 0) {
            s.say(e, "строка " + std::to_string(e.lineNo) + ": неизвестный участник, событие пропущено");
            continue;
        }
        Participant& who = m.participants[findParticipant(m, pid)];
        Handler handle = findHandler(e.type);
        if (handle == nullptr) {
            s.say(e, "строка " + std::to_string(e.lineNo) + ": неизвестное событие " + e.type);
            continue;
        }
        if (s.ended && e.type != "APPROVE") {
            s.say(e, who.name + ": встреча уже завершена, событие пропущено");
            continue;
        }
        if (!s.ended && e.type != "JOIN" && findSeat(s.seats, pid) < 0) {
            s.say(e, who.name + " не подключён(а), событие пропущено");
            continue;
        }
        handle(s, e, who);
    }
    return s.r;
}
