package ru.mirea.vrmeeting.storage;

import java.time.LocalDate;

import ru.mirea.vrmeeting.domain.Meeting;

/** Строка списка совещаний. */
public record MeetingSummary(long id, String topic, LocalDate date, String inviteCode,
                             Meeting.Status status, int participants) {
}
