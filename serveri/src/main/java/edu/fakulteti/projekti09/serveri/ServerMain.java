package edu.fakulteti.projekti09.serveri;

import edu.fakulteti.projekti09.protokolli.Tls;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Properties;
import java.util.function.Function;

public final class ServerMain {
    private ServerMain() {}

    public static void main(String[] args) {
        try {
            run(args);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (SQLException ex) {
            System.err.println("MySQL nuk e pranoi veprimin. SQLState " + ex.getSQLState() + ", kodi " + ex.getErrorCode() + ".");
            System.exit(1);
        } catch (AppException | IllegalArgumentException ex) {
            System.err.println(ex.getMessage());
            System.exit(1);
        } catch (Exception ex) {
            System.err.println("Serveri nuk u nis. Kontrollo konfigurimin TLS dhe adresën e dëgjimit.");
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        Properties local = loadLocalSettings();
        var database = credentials(local, "PROJECT09_DB_URL", "PROJECT09_DB_USER", "PROJECT09_DB_PASSWORD");
        var store = new JdbcStore(require(database, "PROJECT09_DB_URL"), require(database, "PROJECT09_DB_USER"),
            require(database, "PROJECT09_DB_PASSWORD"));
        if (args.length == 3 && args[0].equals("init-admin")) {
            var auth = new AuthService(store, new PasswordHasher());
            auth.bootstrap(args[1], args[2], require(System::getenv, "PROJECT09_ADMIN_PASSWORD"));
            System.out.println("Llogaria e administratorit u aktivizua.");
            return;
        }
        if (args.length != 0) {
            throw new IllegalArgumentException("Përdor serverin pa argumente ose init-admin <përdoruesi> <emri>.");
        }

        int port = setting(local, "PROJECT09_PORT", 9443, 1, 65_535);
        int sessions = setting(local, "PROJECT09_SESSIONS", 32, 1, 256);
        String host = System.getenv().getOrDefault("PROJECT09_BIND", local.getProperty("PROJECT09_BIND", "127.0.0.1"));
        var keystore = credentials(local, "PROJECT09_KEYSTORE", "PROJECT09_KEYSTORE_PASSWORD");
        char[] password = require(keystore, "PROJECT09_KEYSTORE_PASSWORD").toCharArray();
        javax.net.ssl.SSLContext tls;
        try {
            tls = Tls.server(Path.of(require(keystore, "PROJECT09_KEYSTORE")), password);
        } finally {
            Arrays.fill(password, '\0');
        }
        try (var connection = store.openConnection()) {
            Integer ready = JdbcStore.one(connection, "SELECT 1 FROM users LIMIT 1", row -> row.getInt(1));
            if (ready == null) System.out.println("Baza është gati. Cakto administratorin me init-admin.");
        }
        try (var server = new TcpServer(tls, new InetSocketAddress(host, port), sessions, store)) {
            Runtime.getRuntime().addShutdownHook(new Thread(server::close, "serveri-mbyllje"));
            System.out.printf("Serveri TLS dëgjon në %s:%d (%d seanca).%n", host, server.port(), sessions);
            server.await();
        }
    }

    private static Properties loadLocalSettings() {
        Path path = Path.of(System.getProperty("project09.server.config", "konfigurimi-lokal/serveri.properties"));
        var local = new Properties();
        try (var reader = Files.newBufferedReader(path)) {
            local.load(reader);
        } catch (NoSuchFileException ignored) {
            // Një instalim mund ta marrë të gjithë konfigurimin nga mjedisi.
        } catch (IOException | IllegalArgumentException ex) {
            throw new IllegalArgumentException("Nuk u lexua konfigurimi lokal " + path + ".", ex);
        }
        return local;
    }

    private static Function<String, String> credentials(Properties local, String... names) {
        // URL-ja dhe kredencialet duhet të vijnë nga i njëjti burim.
        if (Arrays.stream(names).map(System::getenv).allMatch(ServerMain::hasValue)
            || !Arrays.stream(names).map(local::getProperty).allMatch(ServerMain::hasValue)) {
            return System::getenv;
        }
        return local::getProperty;
    }

    private static boolean hasValue(String value) {
        return value != null && !value.isBlank();
    }

    private static String require(Function<String, String> source, String name) {
        String value = source.apply(name);
        if (!hasValue(value)) throw new IllegalArgumentException("Mungon konfigurimi " + name + ".");
        return value;
    }

    private static int setting(Properties local, String name, int fallback, int min, int max) {
        String configured = System.getenv().getOrDefault(name, local.getProperty(name));
        if (configured == null) return fallback;
        try {
            int value = Integer.parseInt(configured);
            if (value >= min && value <= max) return value;
        } catch (NumberFormatException ignored) {}
        throw new IllegalArgumentException(name + " duhet të jetë një numër nga " + min + " deri në " + max + ".");
    }
}
