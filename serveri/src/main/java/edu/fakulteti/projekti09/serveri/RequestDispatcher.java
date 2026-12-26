package edu.fakulteti.projekti09.serveri;

import java.sql.Connection;
import java.sql.SQLException;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;
import static edu.fakulteti.projekti09.serveri.Validation.payload;

final class RequestDispatcher {
    private static final System.Logger LOG = System.getLogger(RequestDispatcher.class.getName());
    private final JdbcStore store;
    private final AuthService auth;
    private final UserService users;
    private final MeetingService meetings = new MeetingService();
    private final MaterialService materials = new MaterialService();
    private final VotingService voting = new VotingService();
    private final VoteEventHub events;

    RequestDispatcher(JdbcStore store, VoteEventHub events) {
        this.store = store;
        this.events = events;
        var passwords = new PasswordHasher();
        auth = new AuthService(store, passwords);
        users = new UserService(passwords);
    }

    Response dispatch(ClientSession session, Request request) {
        try {
            if (request.requestId() < 1 || request.operation() == null) throw new AppException(Code.INVALID);
            if (request.operation() == Operation.LOGIN) {
                if (session.identity() != null) throw new AppException(Code.CONFLICT, "Seanca është autentikuar.");
                var login = auth.login(payload(request, Credentials.class));
                session.authenticate(login.identity());
                return ok(request, login.user());
            }
            AuthService.Identity identity = session.identity();
            if (identity == null) throw new AppException(Code.SESSION_EXPIRED);
            Payload result = store.transaction(c -> route(c, auth.requireUser(c, identity), request));
            switch (request.operation()) {
                case OPEN_VOTE, CLOSE_VOTE, VOTE -> events.markChanged(((Id) result).id());
                default -> {}
            }
            return ok(request, result);
        } catch (AppException ex) {
            return new Response(request.requestId(), ex.code(), ex.getMessage(), new Empty());
        } catch (SQLException ex) {
            LOG.log(System.Logger.Level.ERROR, "Kërkesa JDBC dështoi me SQLState {0} dhe kodin {1}.",
                ex.getSQLState(), ex.getErrorCode());
            return new Response(request.requestId(), Code.SERVER_ERROR, Code.SERVER_ERROR.toString(), new Empty());
        } catch (RuntimeException ex) {
            LOG.log(System.Logger.Level.ERROR, "Dështim i papritur gjatë përpunimit të kërkesës.", ex);
            return new Response(request.requestId(), Code.SERVER_ERROR, Code.SERVER_ERROR.toString(), new Empty());
        }
    }

    private Payload route(Connection c, User actor, Request request) throws SQLException {
        return switch (request.operation()) {
            case LOGIN -> throw new AppException(Code.INVALID);
            case PING -> payload(request, Empty.class);
            case LIST_USERS -> users.listUsers(c, actor, payload(request, Page.class));
            case SAVE_USER -> users.saveUser(c, actor, payload(request, UserEdit.class));
            case LIST_MEETINGS -> meetings.listMeetings(c, actor, payload(request, Page.class));
            case GET_MEETING -> meetings.details(c, actor, id(request));
            case SAVE_MEETING -> meetings.saveMeeting(c, actor, payload(request, MeetingEdit.class));
            case PUBLISH_MEETING -> meetings.publish(c, actor, id(request));
            case LIST_INVITATIONS -> meetings.invitations(c, actor, payload(request, ItemPage.class));
            case SET_INVITATION -> meetings.setInvitation(c, actor, payload(request, InvitationEdit.class));
            case CONFIRM_ATTENDANCE -> meetings.confirmAttendance(c, actor, id(request));
            case SAVE_AGENDA -> meetings.saveAgenda(c, actor, payload(request, AgendaEdit.class));
            case REMOVE_AGENDA -> meetings.removeAgenda(c, actor, id(request));
            case LIST_MATERIALS -> materials.listMaterials(c, actor, payload(request, ItemPage.class));
            case UPLOAD_MATERIAL -> materials.upload(c, actor, payload(request, Upload.class));
            case DOWNLOAD_MATERIAL -> materials.download(c, actor, id(request));
            case REMOVE_MATERIAL -> materials.remove(c, actor, id(request));
            case OPEN_VOTE -> voting.open(c, actor, id(request));
            case CLOSE_VOTE -> voting.close(c, actor, id(request));
            case VOTE -> voting.register(c, actor, payload(request, Cast.class));
            case GENERATE_MINUTES -> meetings.generateMinutes(c, actor, id(request));
            case ARCHIVE_MEETING -> meetings.archive(c, actor, id(request));
            case SEARCH_ARCHIVE -> meetings.searchArchive(c, actor, payload(request, ArchiveQuery.class));
        };
    }

    private static long id(Request request) { return Validation.id(payload(request, Id.class).id()); }

    private static Response ok(Request request, Payload result) {
        return new Response(request.requestId(), Code.OK, Code.OK.toString(), result);
    }
}
