// speak_queue.h — алгоритм 2: очередь на выступление («поднятая рука»).
//
// Участник поднимает руку — попадает в конец очереди; организатор предоставляет
// слово — первый в очереди становится выступающим. Очередь хранится в кольцевом
// буфере, её порядок виден всем участникам.
#pragma once

const int MAX_QUEUE = 8;
const int NO_SPEAKER = 0;

struct SpeakQueue {
    int items[MAX_QUEUE];  // идентификаторы участников
    int head;              // индекс первого элемента
    int size;              // число элементов
    int currentSpeaker;  // кому предоставлено слово (NO_SPEAKER — никому)
};

enum RaiseResult {
    RAISE_OK,
    RAISE_ALREADY_IN_QUEUE,
    RAISE_IS_SPEAKER,
    RAISE_QUEUE_FULL
};

void initQueue(SpeakQueue& q);

// Позиция участника в очереди (1 — первый) или 0, если его нет в очереди.
int queuePosition(const SpeakQueue& q, int participantId);

RaiseResult raiseHand(SpeakQueue& q, int participantId);

// Участник опускает руку (или отключается). Возвращает true, если он был в очереди.
bool lowerHand(SpeakQueue& q, int participantId);

// Предоставить слово первому в очереди. Возвращает его идентификатор или NO_SPEAKER.
int giveFloor(SpeakQueue& q);

// Элемент очереди с номером pos (0 — первый) — для вывода порядка очереди.
int queueAt(const SpeakQueue& q, int pos);
