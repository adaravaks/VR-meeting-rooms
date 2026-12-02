-- Проверка ограничений целостности физической модели: каждая команда должна быть
-- отклонена СУБД. Всё выполняется в транзакции, которая откатывается, база не меняется.
-- Запуск: sqlite3 var/meetings.db < sql/constraint_checks.sql
PRAGMA foreign_keys = ON;
.bail off
BEGIN;
-- 1. второй организатор в совещании (частичный уникальный индекс ux_participation_organizer)
INSERT INTO participation (meeting_id, user_id, role) VALUES (1, 5, 'ORGANIZER');
-- 2. сотрудник, которого нет в справочнике (внешний ключ participation.user_id)
INSERT INTO participation (meeting_id, user_id, role) VALUES (1, 999, 'PARTICIPANT');
-- 3. тот же сотрудник дважды в одном совещании (UNIQUE (meeting_id, user_id))
INSERT INTO participation (meeting_id, user_id, role) VALUES (1, 1, 'PARTICIPANT');
-- 4. неизвестная роль (CHECK)
INSERT INTO participation (meeting_id, user_id, role) VALUES (1, 6, 'GUEST');
-- 5. плановое окончание раньше начала (CHECK в таблице meeting)
INSERT INTO meeting (topic, meeting_date, planned_start, planned_end) VALUES ('Тест', '2026-12-10', '11:00', '10:00');
-- 6. несуществующая дата срока исполнения (CHECK date(deadline) = deadline)
UPDATE decision SET deadline = '2026-02-31' WHERE id = 1;
-- 7. «слово предоставлено», но не указано кем (CHECK в таблице speak_request)
UPDATE speak_request SET outcome = 'FLOOR_GIVEN', granted_by_id = NULL WHERE id = 1;
-- 8. протокол утверждён без отметки, кто утвердил (CHECK в таблице protocol)
UPDATE protocol SET approved_by_id = NULL WHERE meeting_id = 1;
-- 9. занятие несуществующего места (внешний ключ seat_occupation.seat_number)
UPDATE seat_occupation SET seat_number = 9 WHERE id = 1;
-- 10. удаление сотрудника, у которого есть участия (внешний ключ без каскада)
DELETE FROM app_user WHERE id = 1;
ROLLBACK;
