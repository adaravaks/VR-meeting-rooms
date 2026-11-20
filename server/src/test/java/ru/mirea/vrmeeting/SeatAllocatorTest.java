package ru.mirea.vrmeeting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static ru.mirea.vrmeeting.Fixtures.add;
import static ru.mirea.vrmeeting.Fixtures.t;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Role;
import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.room.SeatAllocator;

@DisplayName("Алгоритм 1. Распределение мест")
class SeatAllocatorTest {
    private Meeting meeting;
    private SeatAllocator seats;

    @BeforeEach
    void setUp() {
        meeting = Fixtures.meeting();
        seats = SeatAllocator.standard(RoomLayout.standard(8));
    }

    /** Подключение: правило выбирает место, сеанс фиксирует занятие места. */
    private int join(Participation p) {
        return seats.allocate(p).map(pl -> {
            p.openSession(t("10:00")).occupy(pl.seat(), t("10:00"), pl.reason());
            return pl.seat().number();
        }).orElse(-1);
    }

    private void leave(Participation p) {
        p.currentSeat().ifPresent(seats::release);
        p.closeOpenSession(t("10:10"));
    }

    @Test
    @DisplayName("участник получает первое свободное место у экрана, организатор — во главе стола")
    void firstFreeAndOrganizer() {
        assertEquals(1, join(add(meeting, 2, Role.PARTICIPANT)));
        assertEquals(0, join(add(meeting, 1, Role.ORGANIZER)));
        assertEquals(2, join(add(meeting, 3, Role.PARTICIPANT)));
    }

    @Test
    @DisplayName("освободившееся место занимает новый участник")
    void releasedSeatIsReused() {
        Participation a = add(meeting, 2, Role.PARTICIPANT);
        join(a);
        leave(a);
        assertEquals(1, join(add(meeting, 4, Role.PARTICIPANT)));
    }

    @Test
    @DisplayName("при повторном подключении возвращается прежнее место")
    void previousSeatReturned() {
        Participation a = add(meeting, 2, Role.PARTICIPANT);
        Participation b = add(meeting, 3, Role.PARTICIPANT);
        join(a);
        join(b);
        leave(b);
        assertEquals(2, join(b));
    }

    @Test
    @DisplayName("прежнее место занято — выдаётся следующее свободное")
    void previousSeatTaken() {
        Participation a = add(meeting, 2, Role.PARTICIPANT);
        join(a);
        join(add(meeting, 3, Role.PARTICIPANT));
        leave(a);
        join(add(meeting, 4, Role.PARTICIPANT));
        assertEquals(3, join(a));
    }

    @Test
    @DisplayName("место организатора не отдаётся участникам, в полной переговорной места нет")
    void organizerSeatReservedAndRoomFull() {
        for (long id = 10; id < 17; id++) {
            join(add(meeting, id, Role.PARTICIPANT));
        }
        assertEquals(-1, join(add(meeting, 30, Role.PARTICIPANT)));
        assertEquals(0, join(add(meeting, 1, Role.ORGANIZER)));
    }

    @Test
    @DisplayName("способ назначения места сохраняется в «Занятии места»")
    void reasonIsStored() {
        Participation a = add(meeting, 2, Role.PARTICIPANT);
        join(a);
        leave(a);
        join(a);
        assertEquals("первое свободное место", a.sessions().get(0).occupations().get(0).reason().title());
        assertEquals("прежнее место", a.sessions().get(1).occupations().get(0).reason().title());
        Seat seat = a.currentSeat().orElseThrow();
        assertTrue(seat.number() == 1 && !seats.isFree(seat));
    }
}
