package ru.mirea.vrmeeting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ru.mirea.vrmeeting.Fixtures.add;
import static ru.mirea.vrmeeting.Fixtures.t;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Role;
import ru.mirea.vrmeeting.domain.SpeakRequest;
import ru.mirea.vrmeeting.room.SpeakQueue;
import ru.mirea.vrmeeting.room.SpeakQueue.RaiseResult;

@DisplayName("Алгоритм 2. Очередь на выступление")
class SpeakQueueTest {
    private SpeakQueue queue;
    private Participation org;
    private Participation p3;
    private Participation p4;
    private Participation p5;
    private Meeting meeting;

    @BeforeEach
    void setUp() {
        meeting = Fixtures.meeting();
        org = add(meeting, 1, Role.ORGANIZER);
        p3 = add(meeting, 3, Role.PARTICIPANT);
        p4 = add(meeting, 4, Role.PARTICIPANT);
        p5 = add(meeting, 5, Role.PARTICIPANT);
        queue = new SpeakQueue(8);
    }

    private void raiseAll() {
        assertEquals(RaiseResult.OK, queue.raise(p3, t("10:01")));
        assertEquals(RaiseResult.OK, queue.raise(p4, t("10:02")));
        assertEquals(RaiseResult.OK, queue.raise(p5, t("10:03")));
    }

    @Test
    @DisplayName("при пустой очереди слово никому не предоставляется")
    void emptyQueue() {
        assertTrue(queue.giveFloor(org, t("10:00")).isEmpty());
    }

    @Test
    @DisplayName("повторная заявка не дублируется, позиция определяется верно")
    void duplicateAndPosition() {
        raiseAll();
        assertEquals(RaiseResult.ALREADY_IN_QUEUE, queue.raise(p4, t("10:04")));
        assertEquals(3, queue.position(p5));
        assertEquals(1, p4.speakRequests().size());
    }

    @Test
    @DisplayName("слово получает первый поднявший руку; выступающий не встаёт в очередь")
    void fifoAndSpeaker() {
        raiseAll();
        assertSame(p3, queue.giveFloor(org, t("10:05")).orElseThrow());
        assertEquals(RaiseResult.IS_SPEAKER, queue.raise(p3, t("10:06")));
    }

    @Test
    @DisplayName("опущенная рука удаляется, порядок сохраняется, повторное опускание не действует")
    void lowerHand() {
        raiseAll();
        queue.giveFloor(org, t("10:05"));
        assertTrue(queue.withdraw(p4, t("10:06"), SpeakRequest.Outcome.LOWERED));
        assertEquals(1, queue.position(p5));
        assertFalse(queue.withdraw(p4, t("10:07"), SpeakRequest.Outcome.LOWERED));
    }

    @Test
    @DisplayName("переполнение очереди обрабатывается, порядок FIFO сохраняется")
    void overflow() {
        raiseAll();
        queue.giveFloor(org, t("10:05"));
        queue.withdraw(p4, t("10:06"), SpeakRequest.Outcome.LOWERED);
        for (long id = 10; id < 17; id++) {
            queue.raise(add(meeting, id, Role.PARTICIPANT), t("10:07"));
        }
        assertEquals(RaiseResult.QUEUE_FULL, queue.raise(add(meeting, 99, Role.PARTICIPANT), t("10:08")));
        assertSame(p5, queue.giveFloor(org, t("10:09")).orElseThrow());
        assertEquals(10, queue.giveFloor(org, t("10:10")).orElseThrow().user().id());
    }

    @Test
    @DisplayName("исход каждой заявки сохраняется в истории участия")
    void outcomesAreStored() {
        raiseAll();
        queue.giveFloor(org, t("10:05"));
        queue.withdraw(p4, t("10:06"), SpeakRequest.Outcome.LOWERED);
        queue.withdraw(p5, t("10:07"), SpeakRequest.Outcome.CANCELLED_ON_LEAVE);
        SpeakRequest r3 = p3.speakRequests().get(0);
        assertEquals(SpeakRequest.Outcome.FLOOR_GIVEN, r3.outcome());
        assertSame(org, r3.grantedBy());
        assertEquals(t("10:05"), r3.closedAt());
        assertEquals(List.of(SpeakRequest.Outcome.LOWERED, SpeakRequest.Outcome.CANCELLED_ON_LEAVE),
                List.of(p4.speakRequests().get(0).outcome(), p5.speakRequests().get(0).outcome()));
    }
}
