package edu.fakulteti.projekti09.serveri;

import edu.fakulteti.projekti09.protokolli.SocketClient;
import edu.fakulteti.projekti09.protokolli.Tls;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.SSLContext;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(180)
class WorkflowIT {
    @TempDir static Path directory;
    private static final String SECRET = UUID.randomUUID().toString();
    private static final String PREFIX = "it_" + UUID.randomUUID().toString().substring(0, 8) + "_";
    private static JdbcStore store;
    private static TcpServer server;
    private static SSLContext trust;
    private static String adminName;

    @BeforeAll
    static void startServer() throws Exception {
        store = new JdbcStore(env("PROJECT09_TEST_DB_URL"), env("PROJECT09_TEST_DB_USER"),
            env("PROJECT09_TEST_DB_PASSWORD"));
        var keystore = directory.resolve("serveri.p12");
        newKeyStore(keystore);
        var tls = Tls.server(keystore, SECRET.toCharArray());
        var certificate = directory.resolve("serveri.crt");
        var keys = java.security.KeyStore.getInstance(keystore.toFile(), SECRET.toCharArray());
        java.nio.file.Files.write(certificate, keys.getCertificate("prova").getEncoded());
        trust = Tls.client(certificate);
        adminName = PREFIX + "admin";
        new AuthService(store, new PasswordHasher()).bootstrap(adminName, "Administratori i provës", SECRET);
        server = new TcpServer(tls, new InetSocketAddress("127.0.0.1", 0), 40, store);
    }

    @AfterAll
    static void stopServer() {
        if (server != null) server.close();
    }

    @Test
    void numeronDhjeteAnetareDheRefuzonNenteTentativaTeDyfishta() throws Exception {
        var events = new LinkedBlockingQueue<VoteEvent>();
        var outsiderEvents = new LinkedBlockingQueue<VoteEvent>();
        try (SocketClient admin = login(adminName);
             SocketClient secretary = createAndLogin(admin, "sekretari", Role.SECRETARY);
             SocketClient observer = createAndLogin(admin, "vezhguesi", Role.MEMBER, events);
             SocketClient outsider = createAndLogin(admin, "paftese", Role.MEMBER, outsiderEvents)) {
            long meeting = ok(secretary, Operation.SAVE_MEETING,
                new MeetingEdit(0, PREFIX + "Mbledhje e provës", "Salla 1", Instant.now().toEpochMilli()), Id.class).id();
            ok(secretary, Operation.SAVE_MEETING,
                new MeetingEdit(meeting, PREFIX + "Mbledhje e provës", "Salla 2", Instant.now().toEpochMilli()), Id.class);
            long item = ok(secretary, Operation.SAVE_AGENDA,
                new AgendaEdit(meeting, 0, 1, "Orari i konsultimeve", "Propozimi për konsultime"), Id.class).id();
            long emptyVoting = ok(secretary, Operation.SAVE_AGENDA,
                new AgendaEdit(meeting, 0, 2, "Salla e bibliotekës", "Pika pa vota"), Id.class).id();
            ok(secretary, Operation.SAVE_AGENDA,
                new AgendaEdit(meeting, emptyVoting, 1, "Salla e bibliotekës", "Pika pa vota"), Id.class);
            var ordered = ok(secretary, Operation.GET_MEETING, new Id(meeting), MeetingDetails.class).agenda();
            assertEquals(emptyVoting, ordered[0].id());
            assertEquals(item, ordered[1].id());

            byte[] material = "Propozimi për orarin e konsultimeve".getBytes(StandardCharsets.UTF_8);
            long attachment = ok(secretary, Operation.UPLOAD_MATERIAL, new Upload(item, "orari.txt", material),
                Id.class).id();
            ok(observer, Operation.LOGIN, new Credentials("i_panjohur", SECRET), Code.CONFLICT);
            invite(secretary, meeting, userId(PREFIX + "vezhguesi"));
            ok(observer, Operation.GET_MEETING, new Id(meeting), Code.FORBIDDEN);
            ok(admin, Operation.GET_MEETING, new Id(meeting), Code.FORBIDDEN);
            ok(secretary, Operation.PUBLISH_MEETING, new Id(meeting), Id.class);
            ok(observer, Operation.CONFIRM_ATTENDANCE, new Id(meeting), Id.class);
            assertTrue(ok(observer, Operation.GET_MEETING, new Id(meeting), MeetingDetails.class).attended());
            assertArrayEquals(material, ok(observer, Operation.DOWNLOAD_MATERIAL, new Id(attachment),
                FileData.class).content());
            ok(outsider, Operation.DOWNLOAD_MATERIAL, new Id(attachment), Code.FORBIDDEN);

            var participants = new ArrayList<SocketClient>();
            try {
                for (int i = 0; i < 10; i++) {
                    participants.add(createAndLogin(admin, "anetari" + i, Role.MEMBER));
                    invite(secretary, meeting, userId(PREFIX + "anetari" + i));
                }
                for (int i = 0; i < 9; i++) participants.add(login(PREFIX + "anetari0"));

                ok(secretary, Operation.OPEN_VOTE, new Id(item), Id.class);
                ok(outsider, Operation.VOTE, new Cast(item, Choice.FOR), Code.FORBIDDEN);
                ok(observer, Operation.OPEN_VOTE, new Id(emptyVoting), Code.FORBIDDEN);

                List<Code> results = voteTogether(participants, item);
                assertEquals(10, Collections.frequency(results, Code.OK), results::toString);
                assertEquals(9, Collections.frequency(results, Code.DUPLICATE_VOTE), results::toString);
                VoteSnapshot open = awaitSnapshot(events, item, VotingStatus.OPEN, 10);
                assertEquals(4, open.votesFor());
                assertEquals(3, open.votesAgainst());
                assertEquals(3, open.abstentions());

                try (var c = store.openConnection()) {
                    assertEquals(open, VotingService.readSnapshot(c, item));
                    int logged = JdbcStore.one(c, """
                        SELECT COUNT(*) FROM audit_log WHERE action = 'VOTE_REGISTERED' AND entity_id = ?
                        """, row -> row.getInt(1), item);
                    assertEquals(10, logged);
                    SQLException duplicate = assertThrows(SQLException.class, () -> JdbcStore.update(c,
                        "INSERT INTO votes (meeting_id, agenda_item_id, member_id, choice) VALUES (?, ?, ?, 'FOR')",
                        meeting, item, userId(PREFIX + "anetari0")));
                    assertEquals(1062, duplicate.getErrorCode());
                }

                participants.get(0).close();
                try (var retry = login(PREFIX + "anetari0")) {
                    var reopened = ok(retry, Operation.GET_MEETING, new Id(meeting), MeetingDetails.class);
                    assertEquals(Choice.FOR, List.of(reopened.agenda()).stream()
                        .filter(row -> row.id() == item).findFirst().orElseThrow().myChoice());
                }

                ok(secretary, Operation.CLOSE_VOTE, new Id(item), Id.class);
                assertEquals(10, awaitSnapshot(events, item, VotingStatus.CLOSED, 10).total());
                ok(observer, Operation.VOTE, new Cast(item, Choice.FOR), Code.VOTING_CLOSED);
                try (var c = store.openConnection()) {
                    SQLException late = assertThrows(SQLException.class, () -> JdbcStore.update(c,
                        "INSERT INTO votes (meeting_id, agenda_item_id, member_id, choice) VALUES (?, ?, ?, 'FOR')",
                        meeting, item, userId(PREFIX + "vezhguesi")));
                    assertEquals("45000", late.getSQLState());
                }
                ok(secretary, Operation.GENERATE_MINUTES, new Id(meeting), Code.CONFLICT);
                ok(secretary, Operation.OPEN_VOTE, new Id(emptyVoting), Id.class);
                ok(secretary, Operation.CLOSE_VOTE, new Id(emptyVoting), Id.class);
                ok(secretary, Operation.GENERATE_MINUTES, new Id(meeting), Id.class);
                MeetingDetails finalized = ok(observer, Operation.GET_MEETING, new Id(meeting), MeetingDetails.class);
                assertEquals(MeetingStatus.FINALIZED, finalized.meeting().status());
                assertTrue(finalized.minutes().content().contains("Për 4, kundër 3, abstenim 3"));
                assertEquals(2, finalized.decisions().length);
                assertFalse(finalized.decisions()[0].approved());
                assertTrue(finalized.decisions()[1].approved());

                ok(secretary, Operation.ARCHIVE_MEETING, new Id(meeting), Id.class);
                var literal = ok(observer, Operation.SEARCH_ARCHIVE,
                    new ArchiveQuery("Propozimi për konsultime", 0, 0, 0), Meetings.class);
                assertTrue(List.of(literal.rows()).stream().anyMatch(row -> row.id() == meeting));
                var ranged = ok(observer, Operation.SEARCH_ARCHIVE,
                    new ArchiveQuery(PREFIX, Instant.now().minusSeconds(86_400).toEpochMilli(),
                        Instant.now().plusSeconds(86_400).toEpochMilli(), 0), Meetings.class);
                assertEquals(meeting, ranged.rows()[0].id());
                assertEquals(0, ok(outsider, Operation.SEARCH_ARCHIVE, new ArchiveQuery(PREFIX, 0, 0, 0),
                    Meetings.class).rows().length);
                assertNull(outsiderEvents.poll(200, TimeUnit.MILLISECONDS));
            } finally {
                participants.forEach(SocketClient::close);
            }
        }
    }

    @Test
    void kontrollonKerkesenDheRishikonLejetPasNdryshimitTeLlogarise() throws Exception {
        try (var admin = login(adminName);
             var member = createAndLogin(admin, "ndryshim", Role.MEMBER);
             var anonymous = connect(new LinkedBlockingQueue<>())) {
            ok(anonymous, Operation.PING, new Empty(), Code.SESSION_EXPIRED);
            ok(anonymous, Operation.LOGIN, new Credentials(PREFIX + "ndryshim", SECRET + "x"), Code.AUTH_FAILED);
            ok(member, Operation.OPEN_VOTE, new Empty(), Code.INVALID);
            ok(member, Operation.SAVE_MEETING, new MeetingEdit(0, "Provë", "Salla", Instant.now().toEpochMilli()),
                Code.FORBIDDEN);
            ok(admin, Operation.SAVE_USER, new UserEdit(userId(PREFIX + "ndryshim"), "", "Anëtari i provës",
                Role.MEMBER, false, ""), Id.class);
            ok(member, Operation.PING, new Empty(), Code.SESSION_EXPIRED);
            ok(anonymous, Operation.LOGIN, new Credentials(PREFIX + "ndryshim", SECRET), Code.AUTH_FAILED);
        }
    }

    private static List<Code> voteTogether(List<SocketClient> participants, long item) throws Exception {
        var barrier = new CyclicBarrier(participants.size());
        var executor = Executors.newFixedThreadPool(participants.size());
        try {
            var attempts = new ArrayList<java.util.concurrent.Future<Code>>();
            for (int i = 0; i < participants.size(); i++) {
                var client = participants.get(i);
                Choice choice = i < 4 || i >= 10 ? Choice.FOR : i < 7 ? Choice.AGAINST : Choice.ABSTAIN;
                attempts.add(executor.submit(() -> {
                    barrier.await(12, TimeUnit.SECONDS);
                    return client.send(Operation.VOTE, new Cast(item, choice)).get(22, TimeUnit.SECONDS).code();
                }));
            }
            var codes = new ArrayList<Code>();
            for (var attempt : attempts) codes.add(attempt.get(30, TimeUnit.SECONDS));
            return codes;
        } finally {
            executor.shutdownNow();
        }
    }

    private static VoteSnapshot awaitSnapshot(LinkedBlockingQueue<VoteEvent> events, long item,
                                              VotingStatus status, int total) throws InterruptedException {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < limit) {
            VoteEvent event = events.poll(200, TimeUnit.MILLISECONDS);
            if (event == null) continue;
            VoteSnapshot snapshot = event.snapshot();
            if (snapshot.itemId() == item && snapshot.status() == status && snapshot.total() == total) {
                return snapshot;
            }
        }
        throw new AssertionError("Klienti i lidhur nuk mori gjendjen e pritur të votimit.");
    }

    private static SocketClient createAndLogin(SocketClient admin, String suffix, Role role) throws Exception {
        return createAndLogin(admin, suffix, role, new LinkedBlockingQueue<>());
    }

    private static SocketClient createAndLogin(SocketClient admin, String suffix, Role role,
                                               LinkedBlockingQueue<VoteEvent> events) throws Exception {
        String name = PREFIX + suffix;
        ok(admin, Operation.SAVE_USER, new UserEdit(0, name, "Llogari prove " + suffix, role, true, SECRET), Id.class);
        return login(name, events);
    }

    private static void invite(SocketClient secretary, long meeting, long user) throws Exception {
        ok(secretary, Operation.SET_INVITATION, new InvitationEdit(meeting, user, true), Id.class);
    }

    private static long userId(String username) throws SQLException {
        try (var c = store.openConnection()) {
            return JdbcStore.one(c, "SELECT id FROM users WHERE username = ?", row -> row.getLong(1), username);
        }
    }

    private static SocketClient login(String username) throws Exception {
        return login(username, new LinkedBlockingQueue<>());
    }

    private static SocketClient login(String username, LinkedBlockingQueue<VoteEvent> events) throws Exception {
        SocketClient client = connect(events);
        try {
            ok(client, Operation.LOGIN, new Credentials(username, SECRET), User.class);
            client.startHeartbeat();
            return client;
        } catch (Exception | AssertionError ex) {
            client.close();
            throw ex;
        }
    }

    private static SocketClient connect(LinkedBlockingQueue<VoteEvent> events) throws Exception {
        return SocketClient.connect("127.0.0.1", server.port(), trust, events::add, ignored -> {});
    }

    private static <T extends Payload> T ok(SocketClient client, Operation operation, Payload input,
                                             Class<T> type) throws Exception {
        return assertInstanceOf(type, ok(client, operation, input, Code.OK).payload());
    }

    private static Response ok(SocketClient client, Operation operation, Payload input, Code expected) throws Exception {
        Response response = client.send(operation, input).get(24, TimeUnit.SECONDS);
        assertEquals(expected, response.code(), () -> operation + " — " + response.text());
        return response;
    }

    private static void newKeyStore(Path keystore) throws Exception {
        String program = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        var keytool = Path.of(System.getProperty("java.home"), "bin", program);
        var log = directory.resolve("keytool.log");
        Process p = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "prova",
            "-keyalg", "RSA", "-keysize", "2048", "-storetype", "PKCS12", "-keystore", keystore.toString(),
            "-storepass", SECRET, "-dname", "CN=127.0.0.1", "-ext", "SAN=ip:127.0.0.1", "-validity", "2")
            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!p.waitFor(25, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            fail("Keytool nuk e përfundoi krijimin e certifikatës së provës.");
        }
        assertEquals(0, p.exitValue(), "Keytool nuk e krijoi certifikatën e provës.");
    }

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Mungon konfigurimi i testit " + name + ".");
        return value;
    }
}
