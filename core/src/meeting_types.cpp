// meeting_types.cpp — вспомогательные функции.
#include "meeting_types.h"

#include <cctype>
#include <initializer_list>

int parseTime(const std::string& hhmm) {
    if (hhmm.size() != 5 || hhmm[2] != ':') {
        return -1;
    }
    for (int i : {0, 1, 3, 4}) {
        if (!std::isdigit(static_cast<unsigned char>(hhmm[i]))) {
            return -1;
        }
    }
    int h = (hhmm[0] - '0') * 10 + (hhmm[1] - '0');
    int m = (hhmm[3] - '0') * 10 + (hhmm[4] - '0');
    if (h > 23 || m > 59) {
        return -1;
    }
    return h * 60 + m;
}

std::string formatTime(int minutes) {
    if (minutes < 0) {
        return "--:--";
    }
    int h = minutes / 60;
    int m = minutes % 60;
    std::string s;
    s += static_cast<char>('0' + h / 10);
    s += static_cast<char>('0' + h % 10);
    s += ':';
    s += static_cast<char>('0' + m / 10);
    s += static_cast<char>('0' + m % 10);
    return s;
}

const char* roleName(Role role) {
    switch (role) {
        case ROLE_ORGANIZER:
            return "организатор";
        case ROLE_SECRETARY:
            return "секретарь";
        default:
            return "участник";
    }
}

int findParticipant(const MeetingData& m, int participantId) {
    for (int i = 0; i < static_cast<int>(m.participants.size()); ++i) {
        if (m.participants[i].id == participantId) {
            return i;
        }
    }
    return -1;
}
