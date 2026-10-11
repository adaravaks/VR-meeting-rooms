// main.cpp — демонстрационная программа: воспроизводит журнал совещания и печатает
// протокол.
//
// Запуск: meeting_demo <файл журнала>
// Пример:  meeting_demo data/meeting_ok.txt
#include <iostream>
#include <string>

#include "meeting_log.h"

#ifdef _WIN32
#define NOMINMAX
#include <windows.h>
#endif

int main(int argc, char* argv[]) {
#ifdef _WIN32
    SetConsoleOutputCP(CP_UTF8);  // корректный вывод кириллицы в консоли Windows
#endif
    std::string path = argc > 1 ? argv[1] : "data/meeting_ok.txt";

    MeetingData meeting;
    std::vector<LogEvent> events;
    std::string error;
    if (!loadMeetingLog(path, meeting, events, error)) {
        std::cerr << "Ошибка чтения журнала: " << error << "\n";
        return 1;
    }

    std::cout << "Журнал: " << path << "\n";
    std::cout << "Участников: " << meeting.participants.size()
              << ", пунктов повестки: " << meeting.agenda.size()
              << ", событий: " << events.size() << "\n\n";

    ReplayResult result = replayMeeting(meeting, events);
    std::cout << "ХОД СОВЕЩАНИЯ\n";
    for (const std::string& line : result.log) {
        std::cout << "  " << line << "\n";
    }
    std::cout << "\n";
    if (result.protocolBuilt) {
        std::cout << formatProtocol(result.protocol, meeting);
    } else {
        std::cout << "Протокол не сформирован: в журнале нет события END.\n";
    }
    return 0;
}
