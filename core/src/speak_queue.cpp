// speak_queue.cpp — реализация очереди на выступление на кольцевом буфере.
#include "speak_queue.h"

void initQueue(SpeakQueue& q) {
    q.head = 0;
    q.size = 0;
    q.currentSpeaker = NO_SPEAKER;
    for (int i = 0; i < MAX_QUEUE; ++i) {
        q.items[i] = 0;
    }
}

int queueAt(const SpeakQueue& q, int pos) {
    return q.items[(q.head + pos) % MAX_QUEUE];
}

int queuePosition(const SpeakQueue& q, int participantId) {
    for (int i = 0; i < q.size; ++i) {           // линейный просмотр очереди
        if (queueAt(q, i) == participantId) {
            return i + 1;
        }
    }
    return 0;
}

RaiseResult raiseHand(SpeakQueue& q, int participantId) {
    if (q.currentSpeaker == participantId) {
        return RAISE_IS_SPEAKER;                  // уже выступает
    }
    if (queuePosition(q, participantId) > 0) {
        return RAISE_ALREADY_IN_QUEUE;            // повторное нажатие не дублирует заявку
    }
    if (q.size == MAX_QUEUE) {
        return RAISE_QUEUE_FULL;
    }
    q.items[(q.head + q.size) % MAX_QUEUE] = participantId;   // в конец очереди
    q.size++;
    return RAISE_OK;
}

bool lowerHand(SpeakQueue& q, int participantId) {
    int pos = queuePosition(q, participantId);
    if (pos == 0) {
        return false;
    }
    // Сдвигаем элементы, стоящие после удаляемого, на одну позицию вперёд.
    for (int i = pos - 1; i < q.size - 1; ++i) {
        q.items[(q.head + i) % MAX_QUEUE] = q.items[(q.head + i + 1) % MAX_QUEUE];
    }
    q.size--;
    return true;
}

int giveFloor(SpeakQueue& q) {
    if (q.size == 0) {
        q.currentSpeaker = NO_SPEAKER;
        return NO_SPEAKER;
    }
    int next = q.items[q.head];                   // первый в очереди
    q.head = (q.head + 1) % MAX_QUEUE;
    q.size--;
    q.currentSpeaker = next;
    return next;
}
