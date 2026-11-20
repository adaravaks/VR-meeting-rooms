package ru.mirea.vrmeeting.journal;

import java.util.List;

import ru.mirea.vrmeeting.domain.Meeting;

/** Результат чтения журнала: совещание с участниками и повесткой и список событий. */
public record ParsedJournal(Meeting meeting, List<MeetingEvent> events) {
}
