package edu.fakulteti.projekti09.serveri;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;
import static edu.fakulteti.projekti09.serveri.JdbcStore.*;
import static edu.fakulteti.projekti09.serveri.MeetingService.*;

final class VotingService {
    Id open(Connection c, User actor, long id) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        long meetingId = itemMeeting(c, id);
        Meeting meeting = lockMeeting(c, meetingId, true);
        if (meeting.status() != MeetingStatus.SCHEDULED && meeting.status() != MeetingStatus.IN_PROGRESS) {
            throw new AppException(Code.CONFLICT, "Publiko mbledhjen para se të hapësh votimin.");
        }
        if (lockStatus(c, id, meetingId, true) != VotingStatus.PENDING) {
            throw new AppException(Code.CONFLICT, "Pika mund të hapet vetëm një herë.");
        }
        if (meeting.status() == MeetingStatus.SCHEDULED) {
            update(c, "UPDATE meetings SET status = 'IN_PROGRESS' WHERE id = ?", meetingId);
        }
        update(c, "UPDATE agenda_items SET voting_status = 'OPEN', voting_opened_at = UTC_TIMESTAMP(6) WHERE id = ?", id);
        audit(c, actor.id(), "VOTING_OPENED", "AGENDA_ITEM", id);
        return new Id(id);
    }

    Id close(Connection c, User actor, long id) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        long meeting = itemMeeting(c, id);
        lockMeeting(c, meeting, false);
        if (lockStatus(c, id, meeting, true) != VotingStatus.OPEN) throw new AppException(Code.VOTING_CLOSED);
        update(c, "UPDATE agenda_items SET voting_status = 'CLOSED', voting_closed_at = UTC_TIMESTAMP(6) WHERE id = ?", id);
        audit(c, actor.id(), "VOTING_CLOSED", "AGENDA_ITEM", id);
        return new Id(id);
    }

    Id register(Connection c, User actor, Cast cast) throws SQLException {
        AuthService.requireRole(actor, Role.MEMBER);
        Choice choice = Validation.required(cast.choice());
        long item = cast.itemId();
        long meetingId = itemMeeting(c, item);
        Meeting meeting = lockMeeting(c, meetingId, false);
        VotingStatus status = lockStatus(c, item, meetingId, false);
        if (meeting.status() == MeetingStatus.DRAFT || one(c, """
            SELECT member_id FROM meeting_members WHERE meeting_id = ? AND member_id = ? FOR SHARE
            """, row -> row.getLong(1), meetingId, actor.id()) == null) {
            throw new AppException(Code.FORBIDDEN);
        }
        if (meeting.status() != MeetingStatus.IN_PROGRESS || status != VotingStatus.OPEN) {
            throw new AppException(Code.VOTING_CLOSED);
        }

        try {
            update(c, "INSERT INTO votes (meeting_id, agenda_item_id, member_id, choice) VALUES (?, ?, ?, ?)",
                meetingId, item, actor.id(), choice);
        } catch (SQLException ex) {
            if (ex.getErrorCode() == 1062) throw new AppException(Code.DUPLICATE_VOTE);
            if ("45000".equals(ex.getSQLState())) throw new AppException(Code.VOTING_CLOSED);
            throw ex;
        }
        audit(c, actor.id(), "VOTE_REGISTERED", "AGENDA_ITEM", item);
        return new Id(item);
    }

    static VoteSnapshot readSnapshot(Connection c, long id) throws SQLException {
        return one(c, """
            SELECT a.id, a.meeting_id, a.voting_status,
                COALESCE(SUM(v.choice = 'FOR'), 0) AS votes_for,
                COALESCE(SUM(v.choice = 'AGAINST'), 0) AS votes_against,
                COALESCE(SUM(v.choice = 'ABSTAIN'), 0) AS abstentions
            FROM agenda_items a LEFT JOIN votes v ON v.agenda_item_id = a.id
            WHERE a.id = ? GROUP BY a.id
            """, VotingService::snapshot, id);
    }

    static VoteSnapshot snapshot(ResultSet row) throws SQLException {
        return new VoteSnapshot(row.getLong("meeting_id"), row.getLong("id"),
            VotingStatus.valueOf(row.getString("voting_status")), row.getInt("votes_for"),
            row.getInt("votes_against"), row.getInt("abstentions"));
    }

    private static VotingStatus lockStatus(Connection c, long item, long meeting, boolean exclusive) throws SQLException {
        VotingStatus status = one(c, "SELECT voting_status FROM agenda_items WHERE id = ? AND meeting_id = ?"
            + (exclusive ? " FOR UPDATE" : " FOR SHARE"), row -> VotingStatus.valueOf(row.getString(1)), item, meeting);
        if (status == null) throw new AppException(Code.NOT_FOUND);
        return status;
    }
}
