package ru.mirea.vrmeeting.room;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import ru.mirea.vrmeeting.domain.ConnectionSession;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Protocol;
import ru.mirea.vrmeeting.domain.Role;
import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.domain.SeatOccupation;
import ru.mirea.vrmeeting.domain.SpeakRequest;
import ru.mirea.vrmeeting.journal.MeetingEvent;
import ru.mirea.vrmeeting.protocol.ProtocolBuilder;

/**
 * Виртуальная переговорная во время встречи. Принимает события журнала, проверяет
 * права участника и поручает работу местам, очереди и построителю протокола.
 * Каждое действие записывается в ход совещания.
 */
public class MeetingRoom {
    public static final int CAPACITY = 8;

    private final Meeting meeting;
    private final SeatAllocator seats;
    private final SpeakQueue queue;
    private final ProtocolBuilder protocolBuilder;
    private final List<String> narrative = new ArrayList<>();
    private LocalTime now;

    public MeetingRoom(Meeting meeting, SeatAllocator seats, SpeakQueue queue,
                       ProtocolBuilder protocolBuilder) {
        this.meeting = meeting;
        this.seats = seats;
        this.queue = queue;
        this.protocolBuilder = protocolBuilder;
    }

    public static MeetingRoom standard(Meeting meeting) {
        return new MeetingRoom(meeting,
                SeatAllocator.standard(RoomLayout.standard(CAPACITY)),
                new SpeakQueue(CAPACITY), ProtocolBuilder.standard());
    }

    /**
     * Обработать событие журнала: найти участника, проверить, что событие допустимо в
     * текущем состоянии встречи, и передать событие на исполнение.
     */
    public void dispatch(MeetingEvent event) {
        now = event.time();
        Optional<Participation> actor = meeting.participationOf(event.userId());
        if (actor.isEmpty()) {
            say("строка " + event.line() + ": неизвестный участник, событие пропущено");
            return;
        }
        Participation who = actor.get();
        boolean ended = meeting.protocol().isPresent();
        if (ended && !event.allowedAfterEnd()) {
            say(who.name() + ": встреча уже завершена, событие пропущено");
            return;
        }
        if (!ended && event.requiresConnection() && who.openSession().isEmpty()) {
            say(who.name() + " не подключён(а), событие пропущено");
            return;
        }
        event.applyTo(this, who);
    }

    public void join(Participation who) {
        meeting.markStarted(now);
        if (who.openSession().isPresent()) {
            say(who.name() + " уже подключён(а), "
                    + who.currentSeat().map(Seat::describe).orElse("без места"));
            return;
        }
        Optional<SeatAllocator.Placement> placement = seats.allocate(who);
        if (placement.isEmpty()) {
            say(who.name() + ": свободных мест нет");
            return;
        }
        Seat seat = placement.get().seat();
        SeatOccupation.Reason reason = placement.get().reason();
        who.connect(now, seat, reason);
        say("подключение: " + who.name() + " -> " + seat.describe()
                + (reason == SeatOccupation.Reason.PREVIOUS_SEAT ? " (прежнее место)" : ""));
    }

    public void leave(Participation who) {
        Optional<ConnectionSession> session = who.openSession();
        if (session.isEmpty()) {
            say(who.name() + " не был(а) подключён(а)");
            return;
        }
        Optional<Seat> seat = who.currentSeat();
        seat.ifPresent(seats::release);
        session.get().close(now);
        boolean wasInQueue = queue.withdraw(who, now, SpeakRequest.Outcome.CANCELLED_ON_LEAVE);
        queue.stopSpeaking(who);
        say("отключение: " + who.name() + ", освобождено место "
                + seat.map(Seat::number).orElse(-1)
                + (wasInQueue ? "; заявка снята, " + queueText() : ""));
    }

    /** Новое требование: участник сам выбирает свободное место щелчком по креслу. */
    public void chooseSeat(Participation who, int seatNumber) {
        Optional<ConnectionSession> session = who.openSession();
        if (session.isEmpty()) {
            say(who.name() + " не подключён(а), выбрать место нельзя");
            return;
        }
        Optional<Seat> target = seats.layout().seat(seatNumber);
        if (target.isEmpty()) {
            say(who.name() + ": места " + seatNumber + " в переговорной нет");
            return;
        }
        Seat seat = target.get();
        Optional<Seat> current = who.currentSeat();
        if (current.isPresent() && current.get().equals(seat)) {
            say(who.name() + " уже сидит на месте " + seatNumber);
            return;
        }
        if (seat.organizerOnly() && who.role() != Role.ORGANIZER) {
            say(who.name() + ": место во главе стола закреплено за организатором");
            return;
        }
        Optional<Participation> occupant = seats.occupant(seat);
        if (occupant.isPresent()) {
            say(who.name() + ": " + seat.describe() + " занято (" + occupant.get().name() + ")");
            return;
        }
        current.ifPresent(seats::release);
        seats.take(seat, who);
        session.get().occupy(seat, now, SeatOccupation.Reason.CHOSEN_BY_PARTICIPANT);
        say("смена места: " + who.name() + " -> " + seat.describe()
                + current.map(c -> " (было место " + c.number() + ")").orElse(""));
    }

    public void raiseHand(Participation who) {
        switch (queue.raise(who, now)) {
            case OK -> say(who.name() + " поднимает руку: позиция " + queue.position(who)
                    + "; " + queueText());
            case ALREADY_IN_QUEUE -> say(who.name() + " уже в очереди (позиция "
                    + queue.position(who) + "), повторная заявка не создана");
            case IS_SPEAKER -> say(who.name() + " уже выступает, заявка не нужна");
            case QUEUE_FULL -> say("очередь заполнена, заявка " + who.name() + " отклонена");
        }
    }

    public void lowerHand(Participation who) {
        boolean ok = queue.withdraw(who, now, SpeakRequest.Outcome.LOWERED);
        say(who.name() + (ok ? " опускает руку; " + queueText() : " не был(а) в очереди"));
    }

    public void giveFloor(Participation who) {
        if (!who.role().canGiveFloor()) {
            say(who.name() + ": предоставлять слово может только организатор");
            return;
        }
        queue.giveFloor(who, now).ifPresentOrElse(
                next -> say("слово предоставлено: " + next.name() + "; " + queueText()),
                () -> say("организатор предоставляет слово: очередь пуста"));
    }

    public void recordDecision(Participation who, Integer itemId, String text,
                               long responsibleId, String deadline, int line) {
        if (!who.role().canRecordDecisions(meeting.secretaryOnline())) {
            say(who.name()
                    + ": фиксировать решения может секретарь, а в его отсутствие — организатор");
            return;
        }
        if (itemId == null) {
            say("строка " + line + ": DECISION|кто|пункт|текст|ответственный|срок");
            return;
        }
        meeting.addDecision(new Decision(itemId, text, responsibleId, deadline, who, now));
        say(who.name() + " фиксирует решение по пункту " + itemId + ": " + text);
    }

    public void end(Participation who) {
        if (!who.role().canEndMeeting()) {
            say(who.name() + ": завершить встречу может только организатор");
            return;
        }
        // все сеансы закрываются вместе со встречей, поэтому ожидающие заявки снимаются так же,
        // как при отключении участника: после встречи «ожидающих» заявок в базе не остаётся
        for (Participation waiting : queue.inOrder()) {
            queue.withdraw(waiting, now, SpeakRequest.Outcome.CANCELLED_ON_LEAVE);
        }
        meeting.markEnded(now);
        Protocol protocol = protocolBuilder.build(meeting);
        meeting.attachProtocol(protocol);
        say("встреча завершена; черновик протокола: ошибок " + protocol.errorCount()
                + ", предупреждений " + protocol.warningCount());
    }

    public void approve(Participation who) {
        Optional<Protocol> protocol = meeting.protocol();
        if (protocol.isEmpty()) {
            say("протокол ещё не сформирован");
            return;
        }
        switch (protocol.get().approve(who, now)) {
            case OK -> say("протокол утверждён: " + who.name());
            case NOT_ORGANIZER ->
                    say(who.name() + ": утвердить протокол может только организатор");
            case HAS_ERRORS -> say("утверждение отклонено: в протоколе есть ошибки");
            case ALREADY_APPROVED -> say("протокол уже утверждён");
        }
    }

    public void unknownEvent(String type, int line) {
        say("строка " + line + ": неизвестное событие " + type);
    }

    private String queueText() {
        List<Participation> order = queue.inOrder();
        if (order.isEmpty()) {
            return "очередь пуста";
        }
        return "очередь: "
                + order.stream().map(Participation::name).collect(Collectors.joining(", "));
    }

    private void say(String text) {
        narrative.add(String.format("%02d:%02d  %s", now.getHour(), now.getMinute(), text));
    }

    /** Ожидающие слова в порядке подачи заявок. */
    public List<Participation> queueOrder() { return queue.inOrder(); }
    public Optional<Participation> currentSpeaker() { return queue.currentSpeaker(); }
    public Meeting meeting() { return meeting; }
    public List<String> narrative() { return Collections.unmodifiableList(narrative); }
}
