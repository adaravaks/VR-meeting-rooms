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
        case Role::Organizer:
            return "организатор";
        case Role::Secretary:
            return "секретарь";
        default:
            return "участник";
    }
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
    int year = std::stoi(s.substr(0, 4));  // не более четырёх цифр — переполнения нет
    int month = std::stoi(s.substr(5, 2));
    int day = std::stoi(s.substr(8, 2));
    if (month < 1 || month > 12 || day < 1) {
        return false;
    }
    const int days[12] = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
    bool leap = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0;
    int limit = days[month - 1] + (month == 2 && leap ? 1 : 0);
    return day <= limit;
}

int findParticipant(const MeetingData& m, int participantId) {
    for (int i = 0; i < static_cast<int>(m.participants.size()); ++i) {
        if (m.participants[i].id == participantId) {
            return i;
        }
    }
    return -1;
}
