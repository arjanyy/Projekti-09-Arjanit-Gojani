-- Pas skemës, importoje këtë skedar një herë në bazën e zgjedhur për demonstrim.
-- Llogaritë shembull janë joaktive. Administratori fillestar dhe fjalëkalimet caktohen në aplikacion.
SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

START TRANSACTION;

INSERT INTO users (id, username, full_name, role, created_at) VALUES
    (1, 'demo_admin', 'Administratori shembull', 'ADMIN', '2026-09-01 08:00:00'),
    (2, 'demo_sekretari', 'Sekretari shembull', 'SECRETARY', '2026-09-01 08:00:00'),
    (3, 'demo_anetari01', 'Anëtari shembull 01', 'MEMBER', '2026-09-01 08:00:00'),
    (4, 'demo_anetari02', 'Anëtari shembull 02', 'MEMBER', '2026-09-01 08:00:00'),
    (5, 'demo_anetari03', 'Anëtari shembull 03', 'MEMBER', '2026-09-01 08:00:00'),
    (6, 'demo_anetari04', 'Anëtari shembull 04', 'MEMBER', '2026-09-01 08:00:00'),
    (7, 'demo_anetari05', 'Anëtari shembull 05', 'MEMBER', '2026-09-01 08:00:00'),
    (8, 'demo_anetari06', 'Anëtari shembull 06', 'MEMBER', '2026-09-01 08:00:00'),
    (9, 'demo_anetari07', 'Anëtari shembull 07', 'MEMBER', '2026-09-01 08:00:00'),
    (10, 'demo_anetari08', 'Anëtari shembull 08', 'MEMBER', '2026-09-01 08:00:00'),
    (11, 'demo_anetari09', 'Anëtari shembull 09', 'MEMBER', '2026-09-01 08:00:00'),
    (12, 'demo_anetari10', 'Anëtari shembull 10', 'MEMBER', '2026-09-01 08:00:00');

-- Mbledhja e parë përfundon dhe arkivohet pasi regjistrohen votat dhe procesverbali.
INSERT INTO meetings (id, title, location, scheduled_at, status, created_by, created_at) VALUES
    (1, 'Mbledhje për planin e semestrit dimëror', 'Salla e këshillit',
        '2026-10-15 09:00:00', 'IN_PROGRESS', 2, '2026-10-08 08:00:00'),
    (2, 'Mbledhje për organizimin e konsultimeve', 'Salla e mbledhjeve',
        UTC_TIMESTAMP(6) + INTERVAL 7 DAY, 'SCHEDULED', 2, UTC_TIMESTAMP(6));

INSERT INTO meeting_members (meeting_id, member_id, invited_at, attendance_confirmed_at)
SELECT 1, id, '2026-10-08 08:00:00', '2026-10-15 08:55:00'
FROM users
WHERE id BETWEEN 3 AND 12;

INSERT INTO meeting_members (meeting_id, member_id)
SELECT 2, id
FROM users
WHERE id BETWEEN 3 AND 12;

INSERT INTO agenda_items (id, meeting_id, `position`, title, description, voting_status, voting_opened_at) VALUES
    (1, 1, 1, 'Orari i konsultimeve', 'Caktimi i orarit të konsultimeve të semestrit.',
        'OPEN', '2026-10-15 09:05:00'),
    (2, 1, 2, 'Zgjatja e orarit të sallës së leximit', 'Propozimi për zgjatjen e orarit gjatë javës.',
        'OPEN', '2026-10-15 09:20:00'),
    (3, 2, 1, 'Publikimi i orarit të konsultimeve', 'Shqyrtimi i propozimit të bashkëngjitur.',
        'PENDING', NULL),
    (4, 2, 2, 'Rezervimi i sallave', 'Caktimi i sallave për konsultimet në grup.',
        'PENDING', NULL);

INSERT INTO materials (agenda_item_id, file_name, size_bytes, content, uploaded_at)
SELECT agenda_item_id, file_name, OCTET_LENGTH(content), content, uploaded_at
FROM (
    SELECT 1 AS agenda_item_id, 'orari-i-konsultimeve.txt' AS file_name,
        'Propozim për konsultime çdo të martë dhe të enjte nga ora 14.00 deri në orën 16.00.' AS content,
        CAST('2026-10-08 09:00:00' AS DATETIME(6)) AS uploaded_at
    UNION ALL
    SELECT 3, 'publikimi-i-orarit.txt',
        'Orari i secilës lëndë të publikohet në faqen e fakultetit para fillimit të konsultimeve.',
        UTC_TIMESTAMP(6)
) AS shembuj;

INSERT INTO votes (meeting_id, agenda_item_id, member_id, choice, cast_at)
SELECT 1, 1, id,
    CASE WHEN id <= 8 THEN 'FOR' WHEN id <= 11 THEN 'AGAINST' ELSE 'ABSTAIN' END,
    '2026-10-15 09:10:00'
FROM users
WHERE id BETWEEN 3 AND 12;

INSERT INTO votes (meeting_id, agenda_item_id, member_id, choice, cast_at)
SELECT 1, 2, id,
    CASE WHEN id <= 6 THEN 'FOR' WHEN id <= 10 THEN 'AGAINST' ELSE 'ABSTAIN' END,
    '2026-10-15 09:25:00'
FROM users
WHERE id BETWEEN 3 AND 12;

UPDATE agenda_items
SET voting_status = 'CLOSED', voting_closed_at = CASE id
    WHEN 1 THEN '2026-10-15 09:15:00'
    WHEN 2 THEN '2026-10-15 09:30:00'
END
WHERE meeting_id = 1 AND id IN (1, 2);

INSERT INTO minutes (id, meeting_id, generated_at, content) VALUES
    (1, 1, '2026-10-15 09:40:00', CONCAT_WS(CHAR(10),
        'Procesverbali i mbledhjes për planin e semestrit dimëror',
        '15.10.2026, ora 11.00 sipas orës lokale. Salla e këshillit.',
        'Pjesëmarrja u konfirmua nga 10 prej 10 anëtarëve të ftuar.',
        '1. Miratohet orari i konsultimeve. Për 6, kundër 3, abstenim 1.',
        '2. Nuk miratohet zgjatja e orarit të sallës së leximit. Për 4, kundër 4, abstenim 2.'
    ));

INSERT INTO decisions
    (meeting_id, minutes_id, agenda_item_id, description, approved, votes_for, votes_against, abstentions)
SELECT a.meeting_id, 1, a.id, a.description,
    SUM(v.choice = 'FOR') > SUM(v.choice = 'AGAINST'),
    SUM(v.choice = 'FOR'), SUM(v.choice = 'AGAINST'), SUM(v.choice = 'ABSTAIN')
FROM agenda_items AS a
JOIN votes AS v ON v.agenda_item_id = a.id
WHERE a.meeting_id = 1
GROUP BY a.meeting_id, a.id, a.description;

UPDATE meetings
SET status = 'ARCHIVED', archived_at = '2026-10-15 09:45:00'
WHERE id = 1;

INSERT INTO audit_log (actor_id, action, entity_type, entity_id, occurred_at) VALUES
    (2, 'MEETING_PUBLISHED', 'MEETING', 1, '2026-10-08 09:00:00'),
    (2, 'VOTING_OPENED', 'AGENDA_ITEM', 1, '2026-10-15 09:05:00'),
    (2, 'VOTING_CLOSED', 'AGENDA_ITEM', 1, '2026-10-15 09:15:00'),
    (2, 'VOTING_OPENED', 'AGENDA_ITEM', 2, '2026-10-15 09:20:00'),
    (2, 'VOTING_CLOSED', 'AGENDA_ITEM', 2, '2026-10-15 09:30:00'),
    (2, 'MINUTES_GENERATED', 'MEETING', 1, '2026-10-15 09:40:00'),
    (2, 'MEETING_ARCHIVED', 'MEETING', 1, '2026-10-15 09:45:00'),
    (2, 'MEETING_PUBLISHED', 'MEETING', 2, UTC_TIMESTAMP(6));

INSERT INTO audit_log (actor_id, action, entity_type, entity_id, occurred_at)
SELECT member_id, 'VOTE_REGISTERED', 'AGENDA_ITEM', agenda_item_id, cast_at
FROM votes
WHERE meeting_id = 1;

COMMIT;
