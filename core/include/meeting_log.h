// meeting_log.h — чтение журнала событий совещания и его пошаговое воспроизведение.
//
// Журнал моделирует то, что в прототипе будет приходить с сервера виртуальной
// переговорной: подключения и отключения участников, поднятые руки, предоставление
// слова, фиксацию решений, завершение встречи и утверждение протокола.
#pragma once

#include <string>
#include <vector>

#include "meeting_types.h"
#include "protocol.h"

struct LogEvent {
    int timeMin = 0;
    std::string type;                 // JOIN, LEAVE, RAISE, LOWER, FLOOR, DECISION, END, APPROVE
    std::vector<std::string> args;
    int lineNo = 0;
};

// Читает файл журнала (UTF-8, поля разделены символом «|»).
bool loadMeetingLog(const std::string& path, MeetingData& m, std::vector<LogEvent>& events,
                    std::string& error);

struct ReplayResult {
    std::vector<std::string> log;     // человекочитаемый ход совещания
    Protocol protocol;
    bool protocolBuilt = false;
};

// Воспроизводит события по порядку, применяя алгоритмы рассадки, очереди и протокола.
ReplayResult replayMeeting(MeetingData& m, const std::vector<LogEvent>& events);
