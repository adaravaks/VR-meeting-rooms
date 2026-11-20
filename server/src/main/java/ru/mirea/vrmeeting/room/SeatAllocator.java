package ru.mirea.vrmeeting.room;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.domain.SeatOccupation;

/** Распределение мест (алгоритм 1): цепочка правил и учёт занятых мест. */
public class SeatAllocator {

    /** Выбранное место и правило, по которому оно выбрано. */
    public record Placement(Seat seat, SeatOccupation.Reason reason) { }

    private final RoomLayout layout;
    private final List<SeatRule> rules;
    private final Map<Integer, Participation> occupied = new HashMap<>();

    public SeatAllocator(RoomLayout layout, List<SeatRule> rules) {
        this.layout = layout;
        this.rules = List.copyOf(rules);
    }

    /** Правила в порядке из схемы алгоритма 1. */
    public static SeatAllocator standard(RoomLayout layout) {
        return new SeatAllocator(layout,
                List.of(new PreviousSeatRule(), new OrganizerSeatRule(),
                        new FirstFreeSeatRule()));
    }

    public Optional<Placement> allocate(Participation who) {
        for (SeatRule rule : rules) {
            Optional<Seat> seat = rule.choose(who, layout, this::isFree);
            if (seat.isPresent()) {
                occupied.put(seat.get().number(), who);
                return Optional.of(new Placement(seat.get(), rule.reason()));
            }
        }
        return Optional.empty();
    }

    public boolean isFree(Seat seat) {
        return !occupied.containsKey(seat.number());
    }

    public Optional<Participation> occupant(Seat seat) {
        return Optional.ofNullable(occupied.get(seat.number()));
    }

    public void take(Seat seat, Participation who) {
        occupied.put(seat.number(), who);
    }

    public void release(Seat seat) {
        occupied.remove(seat.number());
    }

    public RoomLayout layout() {
        return layout;
    }
}
