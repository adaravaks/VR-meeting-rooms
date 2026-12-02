-- Физическая модель данных сервиса виртуальных совещаний (SQLite 3).
-- Десять таблиц соответствуют десяти сущностям логической модели (подраздел 2.3).
-- Время хранится строками ISO-8601: дата ГГГГ-ММ-ДД, время ЧЧ:ММ.
-- Внешние ключи включаются для каждого соединения: PRAGMA foreign_keys = ON.

CREATE TABLE IF NOT EXISTS app_user (                         -- Пользователь
    id         INTEGER PRIMARY KEY,
    full_name  TEXT    NOT NULL CHECK (length(trim(full_name)) > 0),
    email      TEXT    UNIQUE
);

CREATE TABLE IF NOT EXISTS meeting (                          -- Совещание
    id            INTEGER PRIMARY KEY,
    topic         TEXT    NOT NULL CHECK (length(trim(topic)) > 0),
    meeting_date  TEXT    NOT NULL CHECK (date(meeting_date) = meeting_date),
    planned_start TEXT    NOT NULL CHECK (time(planned_start) IS NOT NULL),
    planned_end   TEXT    NOT NULL CHECK (time(planned_end) IS NOT NULL),
    actual_start  TEXT             CHECK (actual_start IS NULL OR time(actual_start) IS NOT NULL),
    actual_end    TEXT             CHECK (actual_end IS NULL OR time(actual_end) IS NOT NULL),
    invite_code   TEXT    UNIQUE,
    status        TEXT    NOT NULL DEFAULT 'PLANNED'
                          CHECK (status IN ('PLANNED', 'LIVE', 'ENDED')),
    CHECK (planned_start < planned_end),
    CHECK (actual_end IS NULL OR actual_start IS NOT NULL)
);

CREATE TABLE IF NOT EXISTS participation (                    -- Участие
    id          INTEGER PRIMARY KEY,
    meeting_id  INTEGER NOT NULL REFERENCES meeting (id) ON DELETE CASCADE,
    user_id     INTEGER NOT NULL REFERENCES app_user (id),
    role        TEXT    NOT NULL CHECK (role IN ('ORGANIZER', 'SECRETARY', 'PARTICIPANT')),
    UNIQUE (meeting_id, user_id)
);
-- в совещании один организатор и не больше одного секретаря
CREATE UNIQUE INDEX IF NOT EXISTS ux_participation_organizer
    ON participation (meeting_id) WHERE role = 'ORGANIZER';
CREATE UNIQUE INDEX IF NOT EXISTS ux_participation_secretary
    ON participation (meeting_id) WHERE role = 'SECRETARY';
-- поиск совещаний сотрудника (история участия)
CREATE INDEX IF NOT EXISTS ix_participation_user ON participation (user_id);

CREATE TABLE IF NOT EXISTS seat (                             -- Место (справочник)
    number          INTEGER PRIMARY KEY CHECK (number >= 0),
    side            TEXT    NOT NULL CHECK (side IN ('HEAD', 'LEFT', 'RIGHT')),
    row_from_screen INTEGER NOT NULL CHECK (row_from_screen >= 0),
    organizer_only  INTEGER NOT NULL CHECK (organizer_only IN (0, 1))
);

CREATE TABLE IF NOT EXISTS connection_session (               -- Сеанс подключения
    id                INTEGER PRIMARY KEY,
    participation_id  INTEGER NOT NULL REFERENCES participation (id) ON DELETE CASCADE,
    joined_at         TEXT    NOT NULL CHECK (time(joined_at) IS NOT NULL),
    left_at           TEXT             CHECK (left_at IS NULL OR left_at >= joined_at)
);
CREATE INDEX IF NOT EXISTS ix_session_participation ON connection_session (participation_id);

CREATE TABLE IF NOT EXISTS seat_occupation (                  -- Занятие места
    id           INTEGER PRIMARY KEY,
    session_id   INTEGER NOT NULL REFERENCES connection_session (id) ON DELETE CASCADE,
    seat_number  INTEGER NOT NULL REFERENCES seat (number),
    started_at   TEXT    NOT NULL CHECK (time(started_at) IS NOT NULL),
    ended_at     TEXT             CHECK (ended_at IS NULL OR ended_at >= started_at),
    reason       TEXT    NOT NULL CHECK (reason IN ('PREVIOUS_SEAT', 'ORGANIZER_SEAT',
                                                    'FIRST_FREE', 'CHOSEN_BY_PARTICIPANT'))
);
CREATE INDEX IF NOT EXISTS ix_occupation_session ON seat_occupation (session_id);

CREATE TABLE IF NOT EXISTS speak_request (                    -- Заявка на выступление
    id                INTEGER PRIMARY KEY,
    participation_id  INTEGER NOT NULL REFERENCES participation (id) ON DELETE CASCADE,
    raised_at         TEXT    NOT NULL CHECK (time(raised_at) IS NOT NULL),
    closed_at         TEXT             CHECK (closed_at IS NULL OR closed_at >= raised_at),
    outcome           TEXT    NOT NULL CHECK (outcome IN ('WAITING', 'FLOOR_GIVEN', 'LOWERED',
                                                          'CANCELLED_ON_LEAVE')),
    granted_by_id     INTEGER REFERENCES participation (id),
    -- слово предоставлено тогда и только тогда, когда известно, кто его предоставил
    CHECK ((outcome = 'FLOOR_GIVEN') = (granted_by_id IS NOT NULL)),
    -- открыта только ожидающая заявка
    CHECK ((outcome = 'WAITING') = (closed_at IS NULL))
);
CREATE INDEX IF NOT EXISTS ix_request_participation ON speak_request (participation_id);

CREATE TABLE IF NOT EXISTS agenda_item (                      -- Пункт повестки
    id          INTEGER PRIMARY KEY,
    meeting_id  INTEGER NOT NULL REFERENCES meeting (id) ON DELETE CASCADE,
    item_no     INTEGER NOT NULL CHECK (item_no > 0),
    position    INTEGER NOT NULL CHECK (position > 0),
    title       TEXT    NOT NULL CHECK (length(trim(title)) > 0),
    speaker_id  INTEGER REFERENCES participation (id),
    UNIQUE (meeting_id, item_no),
    UNIQUE (meeting_id, position)
);

CREATE TABLE IF NOT EXISTS decision (                         -- Решение
    id              INTEGER PRIMARY KEY,
    agenda_item_id  INTEGER NOT NULL REFERENCES agenda_item (id) ON DELETE CASCADE,
    text            TEXT    NOT NULL,
    responsible_id  INTEGER NOT NULL REFERENCES participation (id),
    deadline        TEXT             CHECK (deadline IS NULL OR date(deadline) = deadline),
    recorded_at     TEXT    NOT NULL CHECK (time(recorded_at) IS NOT NULL),
    recorded_by_id  INTEGER NOT NULL REFERENCES participation (id)
);
CREATE INDEX IF NOT EXISTS ix_decision_item ON decision (agenda_item_id);
CREATE INDEX IF NOT EXISTS ix_decision_responsible ON decision (responsible_id);

CREATE TABLE IF NOT EXISTS protocol (                         -- Протокол
    id              INTEGER PRIMARY KEY,
    meeting_id      INTEGER NOT NULL UNIQUE REFERENCES meeting (id) ON DELETE CASCADE,
    created_at      TEXT    NOT NULL CHECK (time(created_at) IS NOT NULL),
    status          TEXT    NOT NULL CHECK (status IN ('DRAFT', 'APPROVED')),
    approved_by_id  INTEGER REFERENCES participation (id),
    approved_at     TEXT             CHECK (approved_at IS NULL OR time(approved_at) IS NOT NULL),
    -- протокол утверждён тогда и только тогда, когда известно, кто и когда его утвердил
    CHECK ((status = 'APPROVED') = (approved_by_id IS NOT NULL)),
    CHECK ((status = 'APPROVED') = (approved_at IS NOT NULL))
);
