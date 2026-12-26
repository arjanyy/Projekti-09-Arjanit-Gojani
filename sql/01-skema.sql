-- Projekti 09. Skema për MySQL 8 me InnoDB.
-- Ekzekutoje si administrator i MySQL në një bazë të zbrazët të zgjedhur.
-- Të dhënat shembull importohen veçmas nga 02-te-dhenat-shembull.sql.
SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE users (
    id BIGINT NOT NULL AUTO_INCREMENT,
    username VARCHAR(64) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL,
    full_name VARCHAR(160) NOT NULL,
    role ENUM('ADMIN', 'SECRETARY', 'MEMBER') NOT NULL,
    active BOOLEAN NOT NULL DEFAULT FALSE,
    password_salt VARBINARY(16) NULL,
    password_hash VARBINARY(32) NULL,
    password_iterations INT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (id),
    UNIQUE KEY uq_users_username (username),
    CONSTRAINT ck_users_username
        CHECK (REGEXP_LIKE(username, '^[A-Za-z0-9][A-Za-z0-9_.-]{2,63}$', 'c')),
    CONSTRAINT ck_users_full_name CHECK (CHAR_LENGTH(TRIM(full_name)) > 0),
    CONSTRAINT ck_users_role CHECK (role IN ('ADMIN', 'SECRETARY', 'MEMBER')),
    CONSTRAINT ck_users_active CHECK (active IN (FALSE, TRUE)),
    -- Një llogari e paaktivizuar mund të presë caktimin e fjalëkalimit.
    CONSTRAINT ck_users_password CHECK (
        (password_salt IS NULL AND password_hash IS NULL AND password_iterations IS NULL)
        OR
        (password_salt IS NOT NULL AND OCTET_LENGTH(password_salt) = 16
            AND password_hash IS NOT NULL AND OCTET_LENGTH(password_hash) = 32
            AND password_iterations IS NOT NULL AND password_iterations > 0)
    ),
    CONSTRAINT ck_users_active_password CHECK (active = FALSE OR password_hash IS NOT NULL)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE meetings (
    id BIGINT NOT NULL AUTO_INCREMENT,
    title VARCHAR(200) NOT NULL,
    location VARCHAR(160) NOT NULL,
    scheduled_at DATETIME(6) NOT NULL,
    status ENUM('DRAFT', 'SCHEDULED', 'IN_PROGRESS', 'FINALIZED', 'ARCHIVED')
        NOT NULL DEFAULT 'DRAFT',
    created_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    archived_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    KEY ix_meetings_status_date (status, scheduled_at, id),
    KEY ix_meetings_creator (created_by),
    CONSTRAINT fk_meetings_creator FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_meetings_title CHECK (CHAR_LENGTH(TRIM(title)) > 0),
    CONSTRAINT ck_meetings_location CHECK (CHAR_LENGTH(TRIM(location)) > 0),
    CONSTRAINT ck_meetings_status CHECK (
        status IN ('DRAFT', 'SCHEDULED', 'IN_PROGRESS', 'FINALIZED', 'ARCHIVED')
    ),
    CONSTRAINT ck_meetings_archive CHECK (
        (status = 'ARCHIVED' AND archived_at IS NOT NULL)
        OR (status <> 'ARCHIVED' AND archived_at IS NULL)
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE meeting_members (
    meeting_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    invited_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    attendance_confirmed_at DATETIME(6) NULL,
    PRIMARY KEY (meeting_id, member_id),
    KEY ix_meeting_members_member (member_id, meeting_id),
    CONSTRAINT fk_meeting_members_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id),
    CONSTRAINT fk_meeting_members_user FOREIGN KEY (member_id) REFERENCES users (id),
    CONSTRAINT ck_meeting_members_attendance CHECK (
        attendance_confirmed_at IS NULL OR attendance_confirmed_at >= invited_at
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE agenda_items (
    id BIGINT NOT NULL AUTO_INCREMENT,
    meeting_id BIGINT NOT NULL,
    `position` INT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT NOT NULL,
    voting_status ENUM('PENDING', 'OPEN', 'CLOSED') NOT NULL DEFAULT 'PENDING',
    voting_opened_at DATETIME(6) NULL,
    voting_closed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_agenda_items_meeting_position (meeting_id, `position`),
    UNIQUE KEY uq_agenda_items_id_meeting (id, meeting_id),
    CONSTRAINT fk_agenda_items_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id),
    CONSTRAINT ck_agenda_items_position CHECK (`position` > 0),
    CONSTRAINT ck_agenda_items_title CHECK (CHAR_LENGTH(TRIM(title)) > 0),
    CONSTRAINT ck_agenda_items_voting_times CHECK (
        (voting_status = 'PENDING' AND voting_opened_at IS NULL AND voting_closed_at IS NULL)
        OR (voting_status = 'OPEN' AND voting_opened_at IS NOT NULL AND voting_closed_at IS NULL)
        OR (voting_status = 'CLOSED' AND voting_opened_at IS NOT NULL
            AND voting_closed_at IS NOT NULL AND voting_closed_at >= voting_opened_at)
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE materials (
    id BIGINT NOT NULL AUTO_INCREMENT,
    agenda_item_id BIGINT NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    size_bytes INT NOT NULL,
    content MEDIUMBLOB NOT NULL,
    uploaded_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (id),
    KEY ix_materials_agenda_item (agenda_item_id),
    CONSTRAINT fk_materials_agenda_item FOREIGN KEY (agenda_item_id) REFERENCES agenda_items (id),
    CONSTRAINT ck_materials_name CHECK (CHAR_LENGTH(TRIM(file_name)) > 0),
    CONSTRAINT ck_materials_size CHECK (
        size_bytes BETWEEN 1 AND 4194304 AND size_bytes = OCTET_LENGTH(content)
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE votes (
    id BIGINT NOT NULL AUTO_INCREMENT,
    meeting_id BIGINT NOT NULL,
    agenda_item_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    choice ENUM('FOR', 'AGAINST', 'ABSTAIN') NOT NULL,
    cast_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (id),
    -- Rregulli zbatohet edhe kur disa lidhje tentojnë të regjistrojnë të njëjtën votë.
    UNIQUE KEY uq_votes_agenda_member (agenda_item_id, member_id),
    KEY ix_votes_agenda_meeting (agenda_item_id, meeting_id),
    KEY ix_votes_meeting_member (meeting_id, member_id),
    CONSTRAINT fk_votes_agenda_meeting FOREIGN KEY (agenda_item_id, meeting_id)
        REFERENCES agenda_items (id, meeting_id),
    CONSTRAINT fk_votes_invitation FOREIGN KEY (meeting_id, member_id)
        REFERENCES meeting_members (meeting_id, member_id),
    CONSTRAINT ck_votes_choice CHECK (choice IN ('FOR', 'AGAINST', 'ABSTAIN'))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE minutes (
    id BIGINT NOT NULL AUTO_INCREMENT,
    meeting_id BIGINT NOT NULL,
    generated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    content MEDIUMTEXT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_minutes_meeting (meeting_id),
    UNIQUE KEY uq_minutes_id_meeting (id, meeting_id),
    CONSTRAINT fk_minutes_meeting FOREIGN KEY (meeting_id) REFERENCES meetings (id),
    CONSTRAINT ck_minutes_content CHECK (CHAR_LENGTH(TRIM(content)) > 0)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE decisions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    meeting_id BIGINT NOT NULL,
    minutes_id BIGINT NOT NULL,
    agenda_item_id BIGINT NOT NULL,
    description TEXT NOT NULL,
    approved BOOLEAN NOT NULL,
    votes_for INT NOT NULL,
    votes_against INT NOT NULL,
    abstentions INT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_decisions_agenda_item (agenda_item_id),
    KEY ix_decisions_agenda_meeting (agenda_item_id, meeting_id),
    KEY ix_decisions_minutes_meeting (minutes_id, meeting_id),
    CONSTRAINT fk_decisions_agenda_meeting FOREIGN KEY (agenda_item_id, meeting_id)
        REFERENCES agenda_items (id, meeting_id),
    CONSTRAINT fk_decisions_minutes_meeting FOREIGN KEY (minutes_id, meeting_id)
        REFERENCES minutes (id, meeting_id),
    CONSTRAINT ck_decisions_description CHECK (CHAR_LENGTH(TRIM(description)) > 0),
    CONSTRAINT ck_decisions_counts CHECK (votes_for >= 0 AND votes_against >= 0 AND abstentions >= 0),
    CONSTRAINT ck_decisions_approval CHECK (approved = (votes_for > votes_against))
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    actor_id BIGINT NULL,
    action VARCHAR(64) CHARACTER SET ascii NOT NULL,
    entity_type VARCHAR(40) CHARACTER SET ascii NOT NULL,
    entity_id BIGINT NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (id),
    KEY ix_audit_actor_time (actor_id, occurred_at),
    KEY ix_audit_entity_time (entity_type, entity_id, occurred_at),
    KEY ix_audit_time (occurred_at, id),
    CONSTRAINT fk_audit_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    CONSTRAINT ck_audit_action CHECK (CHAR_LENGTH(TRIM(action)) > 0),
    CONSTRAINT ck_audit_entity_type CHECK (CHAR_LENGTH(TRIM(entity_type)) > 0)
) ENGINE = InnoDB DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Leximi i pikës nën lock të përbashkët bashkërendohet me mbylljen që e ndryshon rreshtin.
-- Nëse pika mungon ose i përket një mbledhjeje tjetër, refuzimin e jep çelësi i huaj.
DELIMITER $$
CREATE TRIGGER trg_votes_require_open
BEFORE INSERT ON votes
FOR EACH ROW
BEGIN
    DECLARE item_status VARCHAR(16) DEFAULT NULL;

    SELECT voting_status INTO item_status
    FROM agenda_items
    WHERE id = NEW.agenda_item_id AND meeting_id = NEW.meeting_id
    FOR SHARE;

    IF item_status IS NOT NULL AND item_status <> 'OPEN' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Votimi për këtë pikë nuk është i hapur.';
    END IF;
END$$
DELIMITER ;
