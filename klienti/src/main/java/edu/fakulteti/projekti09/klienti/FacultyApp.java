package edu.fakulteti.projekti09.klienti;

import edu.fakulteti.projekti09.protokolli.SocketClient;
import edu.fakulteti.projekti09.protokolli.Tls;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;

public final class FacultyApp extends Application {
    private final ExecutorService background = Executors.newFixedThreadPool(2, work -> {
        var thread = new Thread(work, "klienti-veprime");
        thread.setDaemon(true);
        return thread;
    });
    private final BorderPane shell = new BorderPane();
    private final Label status = new Label();
    private Stage stage;
    private SocketClient client;
    private MeetingsPane meetings;
    private long generation;
    private String lastHost = System.getenv().getOrDefault("PROJECT09_HOST", "127.0.0.1");
    private String lastPort = System.getenv().getOrDefault("PROJECT09_PORT", "9443");
    private String lastTruststore = System.getenv().getOrDefault("PROJECT09_TRUSTSTORE", "");
    private String lastUsername = "";

    public static void main(String[] args) { launch(args); }

    @Override public void start(Stage primary) {
        stage = primary;
        status.getStyleClass().add("status");
        status.setWrapText(true);
        status.setMaxWidth(Double.MAX_VALUE);
        shell.setBottom(status);
        var scene = new Scene(shell, 1210, 780);
        scene.getStylesheets().add(Ui.stylesheet());
        stage.setScene(scene);
        stage.setTitle("Mbledhjet dhe vendimet e fakultetit");
        stage.setMinWidth(900);
        stage.setMinHeight(620);
        loginView("");
        stage.show();
    }

    Window window() { return stage; }

    void notice(String message) { status.setText(message); }

    <T extends Payload> void call(Operation operation, Payload input, Class<T> type, Consumer<T> success) {
        SocketClient current = client;
        if (current == null) return;
        current.send(operation, input).whenComplete((response, failure) -> Platform.runLater(() -> {
            if (current != client) return;
            if (failure != null) {
                notice("Kërkesa nuk u përfundua. Kontrollo lidhjen para se ta përsëritësh.");
            } else if (response.code() == Code.SESSION_EXPIRED) {
                loginView(response.text());
            } else if (!response.successful()) {
                notice(response.text());
            } else if (type.isInstance(response.payload())) {
                notice(response.text());
                success.accept(type.cast(response.payload()));
            } else {
                loginView("Serveri dërgoi të dhëna të papritura. Identifikohu përsëri.");
            }
        }));
    }

    <T> void fileOperation(Callable<T> work, Consumer<T> success) {
        long ticket = generation;
        background.execute(() -> {
            try {
                T result = work.call();
                Platform.runLater(() -> {
                    if (ticket == generation) success.accept(result);
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    if (ticket == generation) notice("Skedari nuk mund të lexohet ose të ruhet.");
                });
            }
        });
    }

    private void loginView(String message) {
        generation++;
        if (client != null) client.close();
        client = null;
        meetings = null;
        shell.setTop(null);

        var host = new TextField(lastHost);
        var port = new TextField(lastPort);
        var trust = new TextField(lastTruststore);
        var trustPassword = new PasswordField();
        var user = new TextField(lastUsername);
        var password = new PasswordField();
        trust.setPromptText("Rruga e truststore-it (.p12)");
        trustPassword.setPromptText("Sipas konfigurimit të klientit");
        var form = Ui.form();
        Ui.field(form, 0, "Serveri", host);
        Ui.field(form, 1, "Porti", port);
        Ui.field(form, 2, "Truststore", trust);
        Ui.field(form, 3, "Fjalëkalimi i truststore-it", trustPassword);
        Ui.field(form, 4, "Përdoruesi", user);
        Ui.field(form, 5, "Fjalëkalimi", password);

        var submit = new Button("Identifikohu");
        submit.getStyleClass().add("primary");
        submit.setDefaultButton(true);
        submit.setOnAction(event -> {
            int number;
            try {
                number = Integer.parseInt(port.getText().strip());
                if (number < 1 || number > 65_535) throw new NumberFormatException();
            } catch (NumberFormatException ex) {
                notice("Shkruaj një port nga 1 deri në 65535.");
                return;
            }

            lastHost = host.getText().strip();
            lastPort = Integer.toString(number);
            lastTruststore = trust.getText().strip();
            lastUsername = user.getText().strip();
            String configuredTrustPassword = trustPassword.getText().isEmpty()
                ? System.getenv().getOrDefault("PROJECT09_TRUSTSTORE_PASSWORD", "") : trustPassword.getText();
            if (lastHost.isEmpty() || lastTruststore.isEmpty() || lastUsername.isEmpty() || password.getText().isEmpty()) {
                notice("Plotëso serverin, truststore-in, përdoruesin dhe fjalëkalimin.");
                return;
            }
            char[] trustSecret = configuredTrustPassword.toCharArray();
            var credentials = new Credentials(lastUsername, password.getText());
            password.clear();
            trustPassword.clear();
            submit.setDisable(true);
            notice("Duke u lidhur me serverin…");
            long ticket = ++generation;
            String address = lastHost;
            String trustPath = lastTruststore;
            background.execute(() -> connect(ticket, address, number, trustPath, trustSecret, credentials, submit));
        });

        var card = new VBox(10, Ui.title("Mbledhjet e fakultetit"), form, submit);
        card.getStyleClass().add("login-card");
        card.setMaxSize(555, Region.USE_PREF_SIZE);
        var center = new javafx.scene.layout.StackPane(card);
        center.setPadding(new Insets(28));
        shell.setCenter(center);
        notice(message);
    }

    private void connect(long ticket, String host, int port, String trust, char[] secret, Credentials credentials,
                         Button submit) {
        try {
            var tls = Tls.client(Path.of(trust), secret);
            SocketClient connected = SocketClient.connect(host, port, tls, event -> Platform.runLater(() -> {
                if (generation == ticket && meetings != null) meetings.voteEvent(event.snapshot());
            }), reason -> Platform.runLater(() -> {
                if (generation == ticket) loginView(reason);
            }));
            connected.send(Operation.LOGIN, credentials).whenComplete((response, failure) -> Platform.runLater(() -> {
                if (generation != ticket) {
                    connected.close();
                    return;
                }
                if (failure != null || !response.successful() || !(response.payload() instanceof User)) {
                    connected.close();
                    notice(failure == null ? response.text() : "Serveri nuk e përfundoi identifikimin.");
                    submit.setDisable(false);
                    return;
                }
                client = connected;
                connected.startHeartbeat();
                dashboard((User) response.payload());
            }));
        } catch (Exception ex) {
            Platform.runLater(() -> {
                if (generation != ticket) return;
                notice("Lidhja TLS dështoi. Kontrollo adresën, certifikatën dhe truststore-in.");
                submit.setDisable(false);
            });
        } finally {
            Arrays.fill(secret, '\0');
        }
    }

    private void dashboard(User user) {
        var identity = Ui.muted(user.fullName() + " · " + user.role());
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var top = Ui.row(Ui.title("Mbledhjet e fakultetit"), spacer, identity,
            Ui.button("Dil", () -> loginView("Seanca u mbyll.")));
        top.getStyleClass().add("top-bar");
        top.setAlignment(Pos.CENTER_LEFT);
        shell.setTop(top);

        if (user.role() == Role.ADMIN) {
            shell.setCenter(new AdminPane(this));
        } else {
            meetings = new MeetingsPane(this, user);
            shell.setCenter(meetings);
        }
        notice("Mirë se erdhe, " + user.fullName() + ".");
    }

    @Override public void stop() {
        generation++;
        if (client != null) client.close();
        background.shutdownNow();
    }
}
