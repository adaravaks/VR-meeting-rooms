package ru.mirea.vrmeeting.live;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;

/**
 * Часы сервера совещаний. Коэффициент ускорения больше 1 нужен только для демонстрации и
 * сквозных проверок: при ускорении 60 одна секунда реального времени считается минутой,
 * и пробное совещание «длится» час за минуту.
 */
public final class MeetingClock {
    private final Clock base;
    private final double speed;
    private final Instant origin;
    private final Instant start;

    public MeetingClock(Clock base, double speed) {
        this(base, speed, null);
    }

    /**
     * @param startTime время, с которого часы начинают отсчёт сегодня (для демонстрации:
     *                  пробная встреча идёт «с 10:00», в какое бы время её ни показывали);
     *                  null — текущее время
     */
    public MeetingClock(Clock base, double speed, LocalTime startTime) {
        if (speed <= 0) {
            throw new IllegalArgumentException("коэффициент ускорения должен быть больше 0");
        }
        this.base = base;
        this.speed = speed;
        this.origin = base.instant();
        this.start = startTime == null ? origin
                : LocalDate.now(base).atTime(startTime).atZone(base.getZone()).toInstant();
    }

    public static MeetingClock system() {
        return new MeetingClock(Clock.systemDefaultZone(), 1);
    }

    public LocalDateTime now() {
        long elapsed = Duration.between(origin, base.instant()).toMillis();
        return LocalDateTime.ofInstant(start.plusMillis((long) (elapsed * speed)), base.getZone());
    }

    /** Время события журнала — с точностью до минуты. */
    public LocalTime time() {
        return now().toLocalTime().truncatedTo(ChronoUnit.MINUTES);
    }

    public LocalDate date() {
        return now().toLocalDate();
    }

    public double speed() {
        return speed;
    }
}
