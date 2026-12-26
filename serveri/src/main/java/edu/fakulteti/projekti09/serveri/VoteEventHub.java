package edu.fakulteti.projekti09.serveri;

import edu.fakulteti.projekti09.protokolli.MessageCodec;
import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;

final class VoteEventHub implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(VoteEventHub.class.getName());
    private final Set<Long> changed = ConcurrentHashMap.newKeySet();
    private final Set<ClientSession> sessions;
    private final JdbcStore store;
    private final ScheduledExecutorService publisher = Executors.newSingleThreadScheduledExecutor(
        work -> new Thread(work, "serveri-publikues"));

    VoteEventHub(JdbcStore store, Set<ClientSession> sessions) {
        this.store = store;
        this.sessions = sessions;
    }

    void start() { publisher.scheduleWithFixedDelay(this::publishChanges, 75, 75, TimeUnit.MILLISECONDS); }

    void markChanged(long itemId) { changed.add(itemId); }

    private void publishChanges() {
        for (long id : changed) {
            if (Thread.currentThread().isInterrupted()) return;
            // Një commit gjatë leximit mund ta vendosë sërish pikën në grup.
            if (!changed.remove(id)) continue;
            try {
                publish(id);
            } catch (SQLException | IOException | RuntimeException ex) {
                changed.add(id);
                LOG.log(System.Logger.Level.WARNING, "Gjendja e votimit do të provohet sërish për pikën {0}.", id);
                return;
            }
        }
    }

    private void publish(long id) throws SQLException, IOException {
        VoteSnapshot snapshot;
        var recipients = new HashMap<Long, AuthService.Identity>();
        try (var c = store.openConnection()) {
            snapshot = VotingService.readSnapshot(c, id);
            if (snapshot == null) return;
            for (AuthService.Identity account : JdbcStore.list(c, """
                SELECT u.id, u.role, u.password_hash
                FROM users u WHERE u.active AND (
                    u.role = 'SECRETARY' OR (u.role = 'MEMBER' AND EXISTS (
                        SELECT 1 FROM meeting_members mm WHERE mm.meeting_id = ? AND mm.member_id = u.id
                    ))
                )
                """, row -> new AuthService.Identity(row.getLong("id"), Role.valueOf(row.getString("role")),
                    row.getBytes("password_hash")), snapshot.meetingId())) {
                recipients.put(account.id(), account);
            }
        }

        byte[] frame = MessageCodec.encode(new VoteEvent(snapshot));
        for (ClientSession session : sessions) {
            AuthService.Identity identity = session.identity();
            AuthService.Identity recipient = identity == null ? null : recipients.get(identity.id());
            if (recipient != null && identity.matches(recipient.role(), recipient.passwordHash())) {
                session.enqueue(frame);
            }
        }
    }

    @Override public void close() { publisher.shutdownNow(); }
}
