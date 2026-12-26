package edu.fakulteti.projekti09.protokolli;

import java.io.Serializable;

public final class Protocol {
    public static final int MAX_FILE = 4 * 1024 * 1024;
    public static final int PAGE_SIZE = 40;
    public static final int MAX_AGENDA = 100;

    private Protocol() {}

    public enum Role {
        ADMIN("Administrator"), SECRETARY("Sekretar"), MEMBER("Anëtar");
        private final String label;
        Role(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public enum MeetingStatus {
        DRAFT("Draft"), SCHEDULED("E publikuar"), IN_PROGRESS("Në zhvillim"),
        FINALIZED("E finalizuar"), ARCHIVED("E arkivuar");
        private final String label;
        MeetingStatus(String label) { this.label = label; }
        public boolean editable() { return this == DRAFT || this == SCHEDULED; }
        @Override public String toString() { return label; }
    }

    public enum VotingStatus {
        PENDING("Në pritje"), OPEN("I hapur"), CLOSED("I mbyllur");
        private final String label;
        VotingStatus(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public enum Choice {
        FOR("Për"), AGAINST("Kundër"), ABSTAIN("Abstenim");
        private final String label;
        Choice(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public enum Operation {
        LOGIN, PING, LIST_USERS, SAVE_USER, LIST_MEETINGS, GET_MEETING, SAVE_MEETING,
        PUBLISH_MEETING, LIST_INVITATIONS, SET_INVITATION, CONFIRM_ATTENDANCE,
        SAVE_AGENDA, REMOVE_AGENDA, LIST_MATERIALS, UPLOAD_MATERIAL, DOWNLOAD_MATERIAL,
        REMOVE_MATERIAL, OPEN_VOTE, CLOSE_VOTE, VOTE, GENERATE_MINUTES, ARCHIVE_MEETING,
        SEARCH_ARCHIVE
    }

    public enum Code {
        OK("Veprimi u krye."),
        INVALID("Kërkesa përmban të dhëna të pavlefshme."),
        AUTH_FAILED("Emri i përdoruesit ose fjalëkalimi është i pasaktë."),
        SESSION_EXPIRED("Identifikohu përsëri për të vazhduar."),
        FORBIDDEN("Nuk ke leje për këtë veprim."),
        NOT_FOUND("E dhëna e kërkuar nuk u gjet."),
        CONFLICT("Veprimi nuk lejohet në gjendjen aktuale."),
        DUPLICATE_VOTE("E ke regjistruar tashmë votën për këtë pikë."),
        VOTING_CLOSED("Votimi për këtë pikë nuk është i hapur."),
        SERVER_ERROR("Serveri nuk e përfundoi veprimin. Provo përsëri.");

        private final String label;
        Code(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public sealed interface Message extends Serializable permits Request, Response, VoteEvent {}
    public interface Payload extends Serializable {}

    public record Request(long requestId, Operation operation, Payload payload) implements Message {}
    public record Response(long requestId, Code code, String text, Payload payload) implements Message {
        public boolean successful() { return code == Code.OK; }
    }
    public record VoteEvent(VoteSnapshot snapshot) implements Message {}

    public record Empty() implements Payload {}
    public record Id(long id) implements Payload {}
    public record Page(int offset) implements Payload {}
    public record ItemPage(long id, int offset) implements Payload {}
    public record Credentials(String username, String password) implements Payload {}
    public record UserEdit(long id, String username, String fullName, Role role, boolean active,
                           String password) implements Payload {}
    public record MeetingEdit(long id, String title, String location, long scheduledAt) implements Payload {}
    public record InvitationEdit(long meetingId, long memberId, boolean invited) implements Payload {}
    public record AgendaEdit(long meetingId, long itemId, int position, String title,
                             String description) implements Payload {}
    public record Upload(long itemId, String fileName, byte[] content) implements Payload {}
    public record Cast(long itemId, Choice choice) implements Payload {}
    public record ArchiveQuery(String text, long from, long until, int offset) implements Payload {}

    public record User(long id, String username, String fullName, Role role, boolean active) implements Payload {}
    public record Users(User[] rows, boolean more) implements Payload {}
    public record Meeting(long id, String title, String location, long scheduledAt,
                          MeetingStatus status) implements Payload {}
    public record Meetings(Meeting[] rows, boolean more) implements Payload {}
    public record Invitation(long userId, String username, String fullName, boolean active,
                             boolean invited, boolean attended) implements Payload {}
    public record Invitations(Invitation[] rows, boolean more) implements Payload {}
    public record VoteSnapshot(long meetingId, long itemId, VotingStatus status, int votesFor,
                               int votesAgainst, int abstentions) implements Payload {
        public int total() { return votesFor + votesAgainst + abstentions; }

        public VoteSnapshot latest(VoteSnapshot other) {
            if (other == null) return this;
            int state = status.compareTo(other.status);
            return state > 0 || (state == 0 && total() >= other.total()) ? this : other;
        }
    }
    public record AgendaItem(long id, int position, String title, String description,
                             VoteSnapshot vote, Choice myChoice) implements Payload {}
    public record Material(long id, String fileName, int sizeBytes) implements Payload {}
    public record Materials(Material[] rows, boolean more) implements Payload {}
    public record FileData(String fileName, byte[] content) implements Payload {}
    public record Minutes(long generatedAt, String content) implements Payload {}
    public record Decision(long itemId, String description, boolean approved, int votesFor,
                           int votesAgainst, int abstentions) implements Payload {}
    public record MeetingDetails(Meeting meeting, AgendaItem[] agenda, boolean attended,
                                 Minutes minutes, Decision[] decisions) implements Payload {}
}
