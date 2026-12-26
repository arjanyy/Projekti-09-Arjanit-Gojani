package edu.fakulteti.projekti09.serveri;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;
import static edu.fakulteti.projekti09.serveri.JdbcStore.*;

final class MeetingService {
    private static final int MAX_INVITATIONS = 500;
    private static final DateTimeFormatter MINUTES_DATE = DateTimeFormatter
        .ofPattern("dd.MM.uuuu HH:mm 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final String MEETING_COLUMNS = "m.id, m.title, m.location, m.scheduled_at, m.status";
    private static final String IN_VIEW = """
        (? = 'SECRETARY' OR (m.status <> 'DRAFT'
            AND EXISTS (SELECT 1 FROM meeting_members mm WHERE mm.meeting_id = m.id AND mm.member_id = ?)))
        """;

    Meetings listMeetings(Connection c, User actor, Page page) throws SQLException {
        requireMeetingRole(actor);
        var rows = list(c, "SELECT " + MEETING_COLUMNS + " FROM meetings m WHERE m.status <> 'ARCHIVED' AND "
            + IN_VIEW + " ORDER BY m.scheduled_at DESC, m.id DESC LIMIT ? OFFSET ?",
            MeetingService::meeting, actor.role(), actor.id(), PAGE_SIZE + 1, Validation.offset(page.offset()));
        return meetingPage(rows);
    }

    Meetings searchArchive(Connection c, User actor, ArchiveQuery query) throws SQLException {
        requireMeetingRole(actor);
        var from = query.from() == 0 ? null : Validation.date(query.from());
        var until = query.until() == 0 ? null : Validation.date(query.until());
        if (from != null && until != null && !from.isBefore(until)) {
            throw Validation.invalid("Data e fillimit duhet të jetë para fundit të intervalit.");
        }
        String text = Validation.text(query.text(), 200, false);
        String pattern = "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var rows = list(c, "SELECT " + MEETING_COLUMNS + " FROM meetings m WHERE m.status = 'ARCHIVED' AND "
            + IN_VIEW + """
              AND (? IS NULL OR m.scheduled_at >= ?)
              AND (? IS NULL OR m.scheduled_at < ?)
              AND (m.title LIKE ? ESCAPE '!' OR EXISTS (
                  SELECT 1 FROM decisions d WHERE d.meeting_id = m.id AND d.description LIKE ? ESCAPE '!'
              ))
              ORDER BY m.scheduled_at DESC, m.id DESC LIMIT ? OFFSET ?
            """, MeetingService::meeting, actor.role(), actor.id(), from, from, until, until,
            pattern, pattern, PAGE_SIZE + 1, Validation.offset(query.offset()));
        return meetingPage(rows);
    }

    MeetingDetails details(Connection c, User actor, long meetingId) throws SQLException {
        Meeting meeting = viewMeeting(c, actor, meetingId);
        Long attendance = actor.role() == Role.MEMBER ? attendance(c, meetingId, actor.id(), false) : null;
        Minutes minutes = one(c, "SELECT generated_at, content FROM minutes WHERE meeting_id = ?",
            row -> new Minutes(epoch(row, "generated_at"), row.getString("content")), meetingId);
        var decisions = list(c, """
            SELECT d.agenda_item_id, d.description, d.approved, d.votes_for, d.votes_against, d.abstentions
            FROM decisions d JOIN agenda_items a ON a.id = d.agenda_item_id
            WHERE d.meeting_id = ? ORDER BY a.position
            """, row -> new Decision(row.getLong("agenda_item_id"), row.getString("description"),
                row.getBoolean("approved"), row.getInt("votes_for"), row.getInt("votes_against"),
                row.getInt("abstentions")), meetingId);
        return new MeetingDetails(meeting, agenda(c, meetingId, actor.id()).toArray(AgendaItem[]::new),
            attendance != null && attendance != 0, minutes, decisions.toArray(Decision[]::new));
    }

    Id saveMeeting(Connection c, User actor, MeetingEdit edit) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        String title = Validation.text(edit.title(), 200, true);
        String location = Validation.text(edit.location(), 160, true);
        var scheduled = Validation.date(edit.scheduledAt());
        long id = edit.id();
        if (id == 0) {
            id = insert(c, "INSERT INTO meetings (title, location, scheduled_at, created_by) VALUES (?, ?, ?, ?)",
                title, location, scheduled, actor.id());
        } else {
            editableMeeting(c, actor, id);
            update(c, "UPDATE meetings SET title = ?, location = ?, scheduled_at = ? WHERE id = ?",
                title, location, scheduled, id);
        }
        audit(c, actor.id(), edit.id() == 0 ? "MEETING_CREATED" : "MEETING_UPDATED", "MEETING", id);
        return new Id(id);
    }

    Id publish(Connection c, User actor, long id) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        if (lockMeeting(c, id, true).status() != MeetingStatus.DRAFT) {
            throw new AppException(Code.CONFLICT, "Publikimi lejohet për një mbledhje në draft.");
        }
        update(c, "UPDATE meetings SET status = 'SCHEDULED' WHERE id = ?", id);
        audit(c, actor.id(), "MEETING_PUBLISHED", "MEETING", id);
        return new Id(id);
    }

    Invitations invitations(Connection c, User actor, ItemPage page) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        lockMeeting(c, page.id(), false);
        var rows = list(c, """
            SELECT u.id, u.username, u.full_name, u.active, mm.member_id IS NOT NULL AS invited,
                   mm.attendance_confirmed_at IS NOT NULL AS attended
            FROM users u LEFT JOIN meeting_members mm ON mm.member_id = u.id AND mm.meeting_id = ?
            WHERE (u.role = 'MEMBER' AND u.active) OR mm.member_id IS NOT NULL
            ORDER BY invited DESC, u.full_name, u.id LIMIT ? OFFSET ?
            """, MeetingService::invitation, page.id(), PAGE_SIZE + 1, Validation.offset(page.offset()));
        return new Invitations(rows.stream().limit(PAGE_SIZE).toArray(Invitation[]::new), rows.size() > PAGE_SIZE);
    }

    Id setInvitation(Connection c, User actor, InvitationEdit edit) throws SQLException {
        long id = edit.meetingId();
        long member = Validation.id(edit.memberId());
        editableMeeting(c, actor, id);
        boolean exists = attendance(c, id, member, false) != null;
        if (edit.invited() == exists) return new Id(id);
        if (edit.invited()) {
            Boolean eligible = one(c, "SELECT role = 'MEMBER' AND active FROM users WHERE id = ?",
                row -> row.getBoolean(1), member);
            if (!Boolean.TRUE.equals(eligible)) throw Validation.invalid("Zgjidh një anëtar aktiv.");
            Integer count = one(c, "SELECT COUNT(*) FROM meeting_members WHERE meeting_id = ?",
                row -> row.getInt(1), id);
            if (count >= MAX_INVITATIONS) throw new AppException(Code.CONFLICT, "Lejohen deri në 500 ftesa për mbledhje.");
            update(c, "INSERT INTO meeting_members (meeting_id, member_id) VALUES (?, ?)", id, member);
        } else {
            update(c, "DELETE FROM meeting_members WHERE meeting_id = ? AND member_id = ?", id, member);
        }
        audit(c, actor.id(), edit.invited() ? "INVITATION_ADDED" : "INVITATION_REMOVED", "MEETING", id);
        return new Id(id);
    }

    Id confirmAttendance(Connection c, User actor, long id) throws SQLException {
        AuthService.requireRole(actor, Role.MEMBER);
        Meeting meeting = lockMeeting(c, id, false);
        if (meeting.status() != MeetingStatus.SCHEDULED && meeting.status() != MeetingStatus.IN_PROGRESS) {
            throw new AppException(Code.CONFLICT, "Pjesëmarrja konfirmohet gjatë mbledhjes së publikuar ose në zhvillim.");
        }
        Long attendance = attendance(c, id, actor.id(), true);
        if (attendance == null) throw new AppException(Code.FORBIDDEN);
        if (attendance == 0) {
            update(c, """
                UPDATE meeting_members SET attendance_confirmed_at = UTC_TIMESTAMP(6)
                WHERE meeting_id = ? AND member_id = ?
                """, id, actor.id());
            audit(c, actor.id(), "ATTENDANCE_CONFIRMED", "MEETING", id);
        }
        return new Id(id);
    }

    Id saveAgenda(Connection c, User actor, AgendaEdit edit) throws SQLException {
        String title = Validation.text(edit.title(), 200, true);
        String description = Validation.text(edit.description(), 2_000, false);
        int position = edit.position();
        if (position < 1 || position > MAX_AGENDA) throw Validation.invalid("Pozicioni duhet të jetë nga 1 deri në 100.");
        long meeting = edit.meetingId();
        editableMeeting(c, actor, meeting);
        Long occupant = one(c, "SELECT id FROM agenda_items WHERE meeting_id = ? AND position = ?",
            row -> row.getLong(1), meeting, position);
        long id = edit.itemId();
        if (id == 0) {
            if (occupant != null) throw new AppException(Code.CONFLICT, "Pozicioni përdoret nga një pikë tjetër.");
            id = insert(c, "INSERT INTO agenda_items (meeting_id, position, title, description) VALUES (?, ?, ?, ?)",
                meeting, position, title, description);
        } else {
            Integer current = one(c, "SELECT position FROM agenda_items WHERE id = ? AND meeting_id = ?",
                row -> row.getInt(1), Validation.id(id), meeting);
            if (current == null) throw new AppException(Code.NOT_FOUND);
            if (occupant != null && occupant != id) {
                // Pozicioni i përkohshëm liron vendin për shkëmbim brenda transaksionit.
                update(c, "UPDATE agenda_items SET position = ? WHERE id = ?", MAX_AGENDA + 1, occupant);
                update(c, "UPDATE agenda_items SET position = ? WHERE id = ?", position, id);
                update(c, "UPDATE agenda_items SET position = ? WHERE id = ?", current, occupant);
            }
            update(c, "UPDATE agenda_items SET position = ?, title = ?, description = ? WHERE id = ?",
                position, title, description, id);
        }
        audit(c, actor.id(), edit.itemId() == 0 ? "AGENDA_ADDED" : "AGENDA_UPDATED", "AGENDA_ITEM", id);
        return new Id(id);
    }

    Id removeAgenda(Connection c, User actor, long itemId) throws SQLException {
        long meetingId = itemMeeting(c, itemId);
        editableMeeting(c, actor, meetingId);
        update(c, "DELETE FROM materials WHERE agenda_item_id = ?", itemId);
        if (update(c, "DELETE FROM agenda_items WHERE id = ? AND meeting_id = ?", itemId, meetingId) == 0) {
            throw new AppException(Code.NOT_FOUND);
        }
        audit(c, actor.id(), "AGENDA_REMOVED", "AGENDA_ITEM", itemId);
        return new Id(meetingId);
    }

    Id generateMinutes(Connection c, User actor, long id) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        Meeting meeting = lockMeeting(c, id, true);
        if (meeting.status() != MeetingStatus.IN_PROGRESS) {
            throw new AppException(Code.CONFLICT, "Procesverbali gjenerohet për mbledhjen në zhvillim.");
        }
        List<AgendaItem> agenda = agenda(c, id, actor.id());
        if (agenda.isEmpty() || agenda.stream().anyMatch(item -> item.vote().status() != VotingStatus.CLOSED)) {
            throw new AppException(Code.CONFLICT, "Mbyll votimet e të gjitha pikave para gjenerimit të procesverbalit.");
        }

        var invited = list(c, """
            SELECT u.id, u.username, u.full_name, u.active, TRUE AS invited,
                mm.attendance_confirmed_at IS NOT NULL AS attended
            FROM meeting_members mm JOIN users u ON u.id = mm.member_id
            WHERE mm.meeting_id = ? ORDER BY u.full_name, u.id
            """, MeetingService::invitation, id);
        StringBuilder content = new StringBuilder("Procesverbali\n")
            .append(meeting.title()).append('\n')
            .append(MINUTES_DATE.format(Instant.ofEpochMilli(meeting.scheduledAt())))
            .append(" · ").append(meeting.location()).append("\n\n")
            .append("Pjesëmarrja e konfirmuar  ")
            .append(invited.stream().filter(Invitation::attended).count()).append(" / ").append(invited.size())
            .append('\n');
        for (Invitation person : invited) {
            content.append(person.fullName()).append(" (").append(person.username()).append(") — ")
                .append(person.attended() ? "e konfirmuar" : "pa konfirmim").append('\n');
        }
        content.append("\nRendi i ditës dhe vendimet\n");
        for (AgendaItem item : agenda) {
            VoteSnapshot votes = item.vote();
            content.append('\n').append(item.position()).append(". ").append(item.title()).append('\n');
            if (!item.description().isBlank()) content.append(item.description()).append('\n');
            content.append("Për ").append(votes.votesFor()).append(", kundër ").append(votes.votesAgainst())
                .append(", abstenim ").append(votes.abstentions()).append(". ")
                .append(votes.votesFor() > votes.votesAgainst() ? "Miratuar." : "Pa miratim.").append('\n');
        }
        long minutesId = insert(c, "INSERT INTO minutes (meeting_id, content) VALUES (?, ?)", id, content.toString());
        for (AgendaItem item : agenda) {
            VoteSnapshot votes = item.vote();
            update(c, """
                INSERT INTO decisions (meeting_id, minutes_id, agenda_item_id, description, approved,
                    votes_for, votes_against, abstentions) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, minutesId, item.id(), item.title() + "\n" + item.description(),
                votes.votesFor() > votes.votesAgainst(), votes.votesFor(), votes.votesAgainst(), votes.abstentions());
        }
        update(c, "UPDATE meetings SET status = 'FINALIZED' WHERE id = ?", id);
        audit(c, actor.id(), "MINUTES_GENERATED", "MEETING", id);
        return new Id(id);
    }

    Id archive(Connection c, User actor, long id) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        if (lockMeeting(c, id, true).status() != MeetingStatus.FINALIZED) {
            throw new AppException(Code.CONFLICT, "Arkivimi lejohet pas gjenerimit të procesverbalit.");
        }
        update(c, "UPDATE meetings SET status = 'ARCHIVED', archived_at = UTC_TIMESTAMP(6) WHERE id = ?", id);
        audit(c, actor.id(), "MEETING_ARCHIVED", "MEETING", id);
        return new Id(id);
    }

    static Meeting viewMeeting(Connection c, User actor, long id) throws SQLException {
        requireMeetingRole(actor);
        Meeting meeting = lockMeeting(c, id, false);
        if (actor.role() == Role.MEMBER
                && (meeting.status() == MeetingStatus.DRAFT || attendance(c, id, actor.id(), false) == null)) {
            throw new AppException(Code.FORBIDDEN);
        }
        return meeting;
    }

    static Meeting lockMeeting(Connection c, long id, boolean exclusive) throws SQLException {
        Meeting meeting = one(c, "SELECT " + MEETING_COLUMNS + " FROM meetings m WHERE id = ?"
            + (exclusive ? " FOR UPDATE" : " FOR SHARE"), MeetingService::meeting, Validation.id(id));
        if (meeting == null) throw new AppException(Code.NOT_FOUND);
        return meeting;
    }

    static void editableMeeting(Connection c, User actor, long id) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        if (!lockMeeting(c, id, true).status().editable()) {
            throw new AppException(Code.CONFLICT, "Ndryshimet lejohen para fillimit të mbledhjes.");
        }
    }

    static long itemMeeting(Connection c, long itemId) throws SQLException {
        Long meeting = one(c, "SELECT meeting_id FROM agenda_items WHERE id = ?",
            row -> row.getLong(1), Validation.id(itemId));
        if (meeting == null) throw new AppException(Code.NOT_FOUND);
        return meeting;
    }

    static Long attendance(Connection c, long id, long member, boolean exclusive) throws SQLException {
        return one(c, "SELECT attendance_confirmed_at FROM meeting_members WHERE meeting_id = ? AND member_id = ?"
            + (exclusive ? " FOR UPDATE" : ""), row -> epoch(row, "attendance_confirmed_at"), id, member);
    }

    private static List<AgendaItem> agenda(Connection c, long meeting, long actor) throws SQLException {
        return list(c, """
            SELECT a.id, a.meeting_id, a.position, a.title, a.description, a.voting_status,
                COALESCE(SUM(v.choice = 'FOR'), 0) AS votes_for,
                COALESCE(SUM(v.choice = 'AGAINST'), 0) AS votes_against,
                COALESCE(SUM(v.choice = 'ABSTAIN'), 0) AS abstentions,
                MAX(CASE WHEN v.member_id = ? THEN v.choice END) AS my_choice
            FROM agenda_items a LEFT JOIN votes v ON v.agenda_item_id = a.id
            WHERE a.meeting_id = ? GROUP BY a.id ORDER BY a.position
            """, row -> {
                String choice = row.getString("my_choice");
                return new AgendaItem(row.getLong("id"), row.getInt("position"), row.getString("title"),
                    row.getString("description"), VotingService.snapshot(row),
                    choice == null ? null : Choice.valueOf(choice));
            }, actor, meeting);
    }

    private static void requireMeetingRole(User actor) {
        if (actor.role() == Role.ADMIN) throw new AppException(Code.FORBIDDEN);
    }

    private static Meeting meeting(ResultSet row) throws SQLException {
        return new Meeting(row.getLong("id"), row.getString("title"), row.getString("location"),
            epoch(row, "scheduled_at"), MeetingStatus.valueOf(row.getString("status")));
    }

    private static Invitation invitation(ResultSet row) throws SQLException {
        return new Invitation(row.getLong("id"), row.getString("username"), row.getString("full_name"),
            row.getBoolean("active"), row.getBoolean("invited"), row.getBoolean("attended"));
    }

    private static Meetings meetingPage(List<Meeting> rows) {
        return new Meetings(rows.stream().limit(PAGE_SIZE).toArray(Meeting[]::new), rows.size() > PAGE_SIZE);
    }
}
