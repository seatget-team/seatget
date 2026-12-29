CREATE TABLE movie (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    title           VARCHAR(200) NOT NULL,
    running_minutes INT          NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB;

CREATE TABLE theater (
    id   BIGINT       NOT NULL AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB;

CREATE TABLE auditorium (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    theater_id BIGINT       NOT NULL,
    name       VARCHAR(100) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_auditorium_theater FOREIGN KEY (theater_id) REFERENCES theater (id)
) ENGINE=InnoDB;

CREATE TABLE seat (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    auditorium_id BIGINT      NOT NULL,
    row_label     VARCHAR(10) NOT NULL,
    seat_number   INT         NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_seat_position (auditorium_id, row_label, seat_number),
    CONSTRAINT fk_seat_auditorium FOREIGN KEY (auditorium_id) REFERENCES auditorium (id)
) ENGINE=InnoDB;

CREATE TABLE showtime (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    movie_id      BIGINT      NOT NULL,
    auditorium_id BIGINT      NOT NULL,
    starts_at     DATETIME(3) NOT NULL,
    price         INT         NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_showtime_slot (auditorium_id, starts_at),
    KEY idx_showtime_starts_at (starts_at),
    CONSTRAINT fk_showtime_movie FOREIGN KEY (movie_id) REFERENCES movie (id),
    CONSTRAINT fk_showtime_auditorium FOREIGN KEY (auditorium_id) REFERENCES auditorium (id)
) ENGINE=InnoDB;

CREATE TABLE showtime_seat (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    showtime_id     BIGINT      NOT NULL,
    seat_id         BIGINT      NOT NULL,
    status          VARCHAR(30) NOT NULL DEFAULT 'AVAILABLE',
    current_hold_id BIGINT      NULL,
    hold_expires_at DATETIME(3) NULL,
    version         BIGINT      NOT NULL DEFAULT 0,
    updated_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_showtime_seat (showtime_id, seat_id),
    KEY idx_showtime_seat_status (showtime_id, status, seat_id),
    KEY idx_showtime_seat_current_hold (current_hold_id),
    KEY idx_showtime_seat_expiry (status, hold_expires_at),
    CONSTRAINT fk_showtime_seat_showtime FOREIGN KEY (showtime_id) REFERENCES showtime (id),
    CONSTRAINT fk_showtime_seat_seat FOREIGN KEY (seat_id) REFERENCES seat (id)
) ENGINE=InnoDB;
