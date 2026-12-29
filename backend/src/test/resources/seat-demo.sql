-- Empty local database only. Do not put sample data in Flyway migrations.
START TRANSACTION;

INSERT INTO theater (id, name) VALUES (1, 'Demo Theater');
INSERT INTO auditorium (id, theater_id, name) VALUES (2, 1, 'Hall 1');
INSERT INTO movie (id, title, running_minutes) VALUES (7, 'Demo Movie', 100);
INSERT INTO seat (id, auditorium_id, row_label, seat_number)
VALUES (11, 2, 'A', 11), (12, 2, 'A', 12), (13, 2, 'A', 13);
INSERT INTO showtime (id, movie_id, auditorium_id, starts_at, price)
VALUES (101, 7, 2, '2030-06-10 01:00:00', 12000),
       (102, 7, 2, '2030-06-10 04:00:00', 12000);

INSERT INTO showtime_seat (showtime_id, seat_id)
SELECT st.id, s.id
FROM showtime st JOIN seat s ON s.auditorium_id = st.auditorium_id
WHERE st.id IN (101, 102);

COMMIT;
