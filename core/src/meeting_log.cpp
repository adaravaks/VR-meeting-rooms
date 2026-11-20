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
    if (s == "organizer") return ROLE_ORGANIZER;
    if (s == "secretary") return ROLE_SECRETARY;
    return ROLE_PARTICIPANT;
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
        if (p.role == ROLE_SECRETARY && findSeat(seats, p.id) >= 0) return true;
    }
    return false;
}

bool isKnownEvent(const std::string& type) {
    static const char* const kTypes[] = {"JOIN",  "LEAVE",    "RAISE", "LOWER",
                                         "FLOOR", "DECISION", "END",   "APPROVE"};
    for (const char* t : kTypes) {
        if (type == t) return true;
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

ReplayResult replayMeeting(MeetingData& m, const std::vector<LogEvent>& events) {
    ReplayResult r;
    SeatMap seats;
    initSeats(seats);
    SpeakQueue q;
    initQueue(q);
    bool ended = false;  // после END принимается только APPROVE

    for (const LogEvent& e : events) {
        std::string t = formatTime(e.timeMin) + "  ";
        int pid = 0;
        if (e.args.empty() || !toInt(e.args[0], pid) || findParticipant(m, pid) < 0) {
            r.log.push_back(t + "строка " + std::to_string(e.lineNo) +
                            ": неизвестный участник, событие пропущено");
            continue;
        }
        Participant& who = m.participants[findParticipant(m, pid)];
        if (!isKnownEvent(e.type)) {
            r.log.push_back(t + "строка " + std::to_string(e.lineNo) +
                            ": неизвестное событие " + e.type);
            continue;
        }
        if (ended && e.type != "APPROVE") {
            r.log.push_back(t + who.name +
                            ": встреча уже завершена, событие пропущено");
            continue;
        }
        if (!ended && e.type != "JOIN" && findSeat(seats, pid) < 0) {
            r.log.push_back(t + who.name + " не подключён(а), событие пропущено");
            continue;
        }

        if (e.type == "JOIN") {
            if (m.actualStartMin < 0) m.actualStartMin = e.timeMin;
            int current = findSeat(seats, pid);
            if (current >= 0) {  // повторный JOIN без LEAVE не открывает второй сеанс
                r.log.push_back(t + who.name + " уже подключён(а), " +
                                seatName(current));
                continue;
            }
            int seat = assignSeat(seats, pid, who.role, who.lastSeat);
            if (seat == ROOM_FULL) {
                r.log.push_back(t + who.name + ": свободных мест нет");
                continue;
            }
            bool returned = (seat == who.lastSeat);
            who.lastSeat = seat;
            m.sessions.push_back({pid, e.timeMin, -1});
            r.log.push_back(t + "подключение: " + who.name + " -> " + seatName(seat) +
                            (returned ? " (прежнее место)" : ""));
        } else if (e.type == "LEAVE") {
            closeSession(m, pid, e.timeMin);
            int seat = releaseSeat(seats, pid);
            bool wasInQueue = lowerHand(q, pid);
            if (q.currentSpeaker == pid) q.currentSpeaker = NO_SPEAKER;
            r.log.push_back(t + "отключение: " + who.name + ", освобождено место " +
                            std::to_string(seat) +
                            (wasInQueue ? "; заявка снята, " + queueText(m, q) : ""));
        } else if (e.type == "RAISE") {
            RaiseResult res = raiseHand(q, pid);
            if (res == RAISE_OK) {
                r.log.push_back(t + who.name + " поднимает руку: позиция " +
                                std::to_string(queuePosition(q, pid)) + "; " +
                                queueText(m, q));
            } else if (res == RAISE_ALREADY_IN_QUEUE) {
                r.log.push_back(t + who.name + " уже в очереди (позиция " +
                                std::to_string(queuePosition(q, pid)) +
                                "), повторная заявка не создана");
            } else if (res == RAISE_IS_SPEAKER) {
                r.log.push_back(t + who.name + " уже выступает, заявка не нужна");
            } else {
                r.log.push_back(t + "очередь заполнена, заявка " + who.name +
                                " отклонена");
            }
        } else if (e.type == "LOWER") {
            bool ok = lowerHand(q, pid);
            r.log.push_back(
                t + who.name +
                (ok ? " опускает руку; " + queueText(m, q) : " не был(а) в очереди"));
        } else if (e.type == "FLOOR") {
            if (who.role != ROLE_ORGANIZER) {
                r.log.push_back(t + who.name +
                                ": предоставлять слово может только организатор");
                continue;
            }
            int next = giveFloor(q);
            if (next == NO_SPEAKER) {
                r.log.push_back(t + "организатор предоставляет слово: очередь пуста");
            } else {
                r.log.push_back(t + "слово предоставлено: " + nameOf(m, next) + "; " +
                                queueText(m, q));
            }
        } else if (e.type == "DECISION") {
            bool allowed = who.role == ROLE_SECRETARY ||
                           (who.role == ROLE_ORGANIZER && !secretaryOnline(m, seats));
            Decision d;
            if (!allowed) {
                r.log.push_back(
                    t + who.name +
                    ": фиксировать решения может секретарь, а в его отсутствие — "
                    "организатор");
                continue;
            }
            if (e.args.size() < 5 || !toInt(e.args[1], d.agendaItemId)) {
                r.log.push_back(t + "строка " + std::to_string(e.lineNo) +
                                ": DECISION|кто|пункт|текст|ответственный|срок");
                continue;
            }
            d.text = e.args[2];
            if (!toInt(e.args[3], d.responsibleId)) d.responsibleId = 0;
            d.deadline = e.args[4];
            d.recordedBy = pid;
            d.recordedMin = e.timeMin;
            m.decisions.push_back(d);
            r.log.push_back(t + who.name + " фиксирует решение по пункту " + e.args[1] +
                            ": " + d.text);
        } else if (e.type == "END") {
            if (who.role != ROLE_ORGANIZER) {
                r.log.push_back(t + who.name +
                                ": завершить встречу может только организатор");
                continue;
            }
            ended = true;
            m.actualEndMin = e.timeMin;
            for (Session& s : m.sessions) {
                if (s.leaveMin < 0) s.leaveMin = e.timeMin;
            }
            r.protocol = buildProtocol(m);
            r.protocolBuilt = true;
            int warnings =
                static_cast<int>(r.protocol.issues.size()) - r.protocol.errorCount;
            r.log.push_back(t + "встреча завершена; черновик протокола: ошибок " +
                            std::to_string(r.protocol.errorCount) +
                            ", предупреждений " + std::to_string(warnings));
        } else if (e.type == "APPROVE") {
            if (!r.protocolBuilt) {
                r.log.push_back(t + "протокол ещё не сформирован");
                continue;
            }
            ApproveResult res = approveProtocol(r.protocol, m, pid);
            if (res == APPROVE_OK)
                r.log.push_back(t + "протокол утверждён: " + who.name);
            else if (res == APPROVE_NOT_ORGANIZER)
                r.log.push_back(t + who.name +
                                ": утвердить протокол может только организатор");
            else if (res == APPROVE_HAS_ERRORS)
                r.log.push_back(t + "утверждение отклонено: в протоколе есть ошибки");
            else
                r.log.push_back(t + "протокол уже утверждён");
        }
    }
    return r;
}
