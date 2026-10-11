// seating.h — алгоритм 1: распределение мест в виртуальной переговорной.
//
// Места расположены вокруг стола: место 0 — во главе стола у экрана (закреплено за
// организатором), места 1..7 — поочерёдно по левой и правой стороне стола, начиная
// от экрана. Благодаря постоянному месту участника пространственный звук передаёт
// направление на говорящего, а повторное подключение не меняет его положения.
#pragma once

#include "meeting_types.h"

const int MAX_SEATS = 8;
const int FREE_SEAT = 0;
const int ROOM_FULL = -1;

struct SeatMap {
    int occupant[MAX_SEATS];   // идентификатор участника или FREE_SEAT
};

void initSeats(SeatMap& seats);

// Возвращает номер места участника или -1, если он не сидит.
int findSeat(const SeatMap& seats, int participantId);

// Назначает место подключившемуся участнику. Возвращает номер места или ROOM_FULL.
int assignSeat(SeatMap& seats, int participantId, Role role, int lastSeat);

// Освобождает место участника. Возвращает освобождённое место или -1.
int releaseSeat(SeatMap& seats, int participantId);
