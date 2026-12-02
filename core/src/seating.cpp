// seating.cpp — реализация алгоритма распределения мест.
#include "seating.h"

void initSeats(SeatMap& seats) {
    for (int i = 0; i < MAX_SEATS; ++i) {
        seats.occupant[i] = FREE_SEAT;
    }
}

int findSeat(const SeatMap& seats, int participantId) {
    for (int i = 0; i < MAX_SEATS; ++i) {
        if (seats.occupant[i] == participantId) {
            return i;
        }
    }
    return -1;
}

int assignSeat(SeatMap& seats, int participantId, Role role, int lastSeat) {
    // Шаг 1. Участник уже сидит (повторный запрос) — место не меняется.
    int current = findSeat(seats, participantId);
    if (current >= 0) {
        return current;
    }
    // Шаг 2. Повторное подключение: возвращаем прежнее место, если оно свободно.
    if (lastSeat >= 0 && lastSeat < MAX_SEATS &&
        seats.occupant[lastSeat] == FREE_SEAT) {
        seats.occupant[lastSeat] = participantId;
        return lastSeat;
    }
    // Шаг 3. Организатор занимает место во главе стола.
    if (role == Role::Organizer && seats.occupant[0] == FREE_SEAT) {
        seats.occupant[0] = participantId;
        return 0;
    }
    // Шаг 4. Остальные — первое свободное место, ближайшее к экрану.
    for (int i = 1; i < MAX_SEATS; ++i) {
        if (seats.occupant[i] == FREE_SEAT) {
            seats.occupant[i] = participantId;
            return i;
        }
    }
    // Шаг 5. Свободных мест нет.
    return ROOM_FULL;
}

ChooseResult chooseSeat(SeatMap& seats, int participantId, Role role, int seat) {
    if (seat < 0 || seat >= MAX_SEATS) return ChooseResult::NoSuchSeat;
    if (seats.occupant[seat] == participantId) return ChooseResult::SameSeat;
    if (seat == 0 && role != Role::Organizer) return ChooseResult::OrganizerOnly;
    if (seats.occupant[seat] != FREE_SEAT) return ChooseResult::Taken;
    releaseSeat(seats, participantId);
    seats.occupant[seat] = participantId;
    return ChooseResult::Ok;
}

int releaseSeat(SeatMap& seats, int participantId) {
    int seat = findSeat(seats, participantId);
    if (seat >= 0) {
        seats.occupant[seat] = FREE_SEAT;
    }
    return seat;
}
