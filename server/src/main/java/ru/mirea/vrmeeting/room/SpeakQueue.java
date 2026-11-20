package ru.mirea.vrmeeting.room;

import java.time.LocalTime;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.SpeakRequest;

/**
 * Очередь на выступление (алгоритм 2). LinkedHashMap хранит заявки в порядке подачи
 * и находит заявку участника по ключу за O(1) вместо просмотра очереди.
 */
public class SpeakQueue {

    public enum RaiseResult { OK, ALREADY_IN_QUEUE, IS_SPEAKER, QUEUE_FULL }

    private final int capacity;
    private final Map<Long, SpeakRequest> waiting = new LinkedHashMap<>();
    private Participation currentSpeaker;

    public SpeakQueue(int capacity) {
        this.capacity = capacity;
    }

    public RaiseResult raise(Participation who, LocalTime time) {
        if (who == currentSpeaker) {
            return RaiseResult.IS_SPEAKER;
        }
        if (waiting.containsKey(who.user().id())) {
            return RaiseResult.ALREADY_IN_QUEUE;
        }
        if (waiting.size() == capacity) {
            return RaiseResult.QUEUE_FULL;
        }
        waiting.put(who.user().id(), who.newSpeakRequest(time));
        return RaiseResult.OK;
    }

    /** Снять заявку; outcome — опущена рука или участник отключился. */
    public boolean withdraw(Participation who, LocalTime time, SpeakRequest.Outcome outcome) {
        SpeakRequest request = waiting.remove(who.user().id());
        if (request == null) {
            return false;
        }
        request.close(outcome, time);
        return true;
    }

    /** Предоставить слово первому в очереди. */
    public Optional<Participation> giveFloor(Participation organizer, LocalTime time) {
        Iterator<SpeakRequest> it = waiting.values().iterator();
        if (!it.hasNext()) {
            currentSpeaker = null;
            return Optional.empty();
        }
        SpeakRequest first = it.next();
        it.remove();
        first.grantFloor(organizer, time);
        currentSpeaker = first.participation();
        return Optional.of(currentSpeaker);
    }

    public void stopSpeaking(Participation who) {
        if (who == currentSpeaker) {
            currentSpeaker = null;
        }
    }

    /** Позиция в очереди начиная с 1; 0 — участника в очереди нет. */
    public int position(Participation who) {
        int pos = 1;
        for (Long id : waiting.keySet()) {
            if (id == who.user().id()) {
                return pos;
            }
            pos++;
        }
        return 0;
    }

    public List<Participation> inOrder() {
        return waiting.values().stream().map(SpeakRequest::participation).toList();
    }

    public Optional<Participation> currentSpeaker() {
        return Optional.ofNullable(currentSpeaker);
    }
}
