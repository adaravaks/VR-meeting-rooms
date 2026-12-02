-- Примеры запросов к базе сервера совещаний.
-- Запуск (после проведённой встречи): sqlite3 var/meetings.db < sql/queries.sql
.headers on
.mode column
PRAGMA foreign_keys = ON;

-- 1. Совещания и их состояние
.print
.print '1. Совещания и их состояние'
SELECT id, topic, meeting_date AS date, planned_start AS plan, actual_start AS start,
       actual_end AS end, invite_code AS code, status
FROM meeting;

-- 2. Где сидела Петрова Е.Н. на совещании 1 и почему (сеансы и занятия мест)
.print
.print '2. Сеансы и занятия мест Петровой Е.Н. (совещание 1)'
SELECT s.id AS session, s.joined_at, s.left_at, o.seat_number AS seat,
       o.started_at, o.ended_at, o.reason
FROM app_user u
JOIN participation p ON p.user_id = u.id AND p.meeting_id = 1
JOIN connection_session s ON s.participation_id = p.id
JOIN seat_occupation o ON o.session_id = s.id
WHERE u.full_name = 'Петрова Е.Н.'
ORDER BY o.started_at, o.id;

-- 3. Заявки на выступление и их исходы
.print
.print '3. Заявки на выступление и их исходы'
SELECT u.full_name AS who, r.raised_at, r.closed_at, r.outcome, g.full_name AS granted_by
FROM speak_request r
JOIN participation p ON p.id = r.participation_id AND p.meeting_id = 1
JOIN app_user u ON u.id = p.user_id
LEFT JOIN participation gp ON gp.id = r.granted_by_id
LEFT JOIN app_user g ON g.id = gp.user_id
ORDER BY r.raised_at, r.id;

-- 4. Присутствие по сеансам подключения (совпадает с разделом «Присутствовали» протокола)
.print
.print '4. Присутствие по сеансам подключения, мин'
SELECT u.full_name AS who, p.role,
       SUM((strftime('%s', '2000-01-01 ' || s.left_at)
          - strftime('%s', '2000-01-01 ' || s.joined_at)) / 60) AS minutes
FROM participation p
JOIN app_user u ON u.id = p.user_id
JOIN connection_session s ON s.participation_id = p.id
WHERE p.meeting_id = 1
GROUP BY p.id
ORDER BY u.full_name;

-- 5. Поручения сотрудника по всем совещаниям
.print
.print '5. Поручения Иванова П.Р. по всем совещаниям'
SELECT m.topic, a.item_no AS item, d.text, d.deadline
FROM decision d
JOIN participation p ON p.id = d.responsible_id
JOIN app_user u ON u.id = p.user_id
JOIN agenda_item a ON a.id = d.agenda_item_id
JOIN meeting m ON m.id = a.meeting_id
WHERE u.full_name = 'Иванов П.Р.'
ORDER BY d.deadline;

-- 6. Протоколы: статус и кто утвердил
.print
.print '6. Протоколы: статус и кто утвердил'
SELECT m.topic, pr.status, pr.created_at, u.full_name AS approved_by, pr.approved_at
FROM protocol pr
JOIN meeting m ON m.id = pr.meeting_id
LEFT JOIN participation p ON p.id = pr.approved_by_id
LEFT JOIN app_user u ON u.id = p.user_id;

-- 7. Поиск совещаний сотрудника выполняется по индексу, а не полным просмотром таблицы
.print
.print '7. План запроса «совещания сотрудника»'
EXPLAIN QUERY PLAN
SELECT meeting_id FROM participation WHERE user_id = 4;
