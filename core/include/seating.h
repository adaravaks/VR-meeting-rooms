// seating.h — алгоритм 1: распределение мест в виртуальной переговорной.
//
// Места расположены вокруг стола: место 0 — во главе стола у экрана (закреплено за
// организатором), места 1..7 — поочерёдно по левой и правой стороне стола, начиная
// от экрана. Благодаря постоянному месту участника пространственный звук передаёт
// направление на говорящего, а повторное подключение не меняет его положения.
#pragma once

#include "meeting_types.h"

constexpr int MAX_SEATS = 8;
constexpr int FREE_SEAT = 0;
constexpr int ROOM_FULL = -1;

struct SeatMap {
    int occupant[MAX_SEATS];  // идентификатор участника или FREE_SEAT
};

void initSeats(SeatMap& seats);

// Возвращает номер места участника или -1, если он не сидит.
int findSeat(const SeatMap& seats, int participantId);

// Назначает место подключившемуся участнику. Возвращает номер места или ROOM_FULL.
int assignSeat(SeatMap& seats, int participantId, Role role, int lastSeat);

// Освобождает место участника. Возвращает освобождённое место или -1.
int releaseSeat(SeatMap& seats, int participantId);

// Результат выбора места самим участником (событие SEAT).
enum class ChooseResult { Ok, NoSuchSeat, SameSeat, OrganizerOnly, Taken };

// Пересаживает сидящего участника на выбранное свободное место.
ChooseResult chooseSeat(SeatMap& seats, int participantId, Role role, int seat);
