package edu.fakulteti.projekti09.klienti;

import java.util.List;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;

final class AdminPane extends VBox {
    private final FacultyApp app;
    private final TableView<User> users = new TableView<>();
    private final Button previous = Ui.button("Para", () -> page(-PAGE_SIZE));
    private final Button next = Ui.button("Pas", () -> page(PAGE_SIZE));
    private final Label pageNumber = Ui.muted("Faqja 1");
    private int offset;

    AdminPane(FacultyApp app) {
        super(12);
        this.app = app;
        setPadding(new Insets(20));
        users.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        users.setPlaceholder(new Label("Nuk ka llogari në këtë faqe."));
        users.getColumns().addAll(List.of(Ui.column("Përdoruesi", 180, User::username),
            Ui.column("Emri i plotë", 280, User::fullName), Ui.column("Roli", 150, row -> row.role().toString()),
            Ui.column("Statusi", 130, row -> row.active() ? "Aktive" : "Joaktive")));
        var edit = Ui.button("Përditëso llogarinë", () -> edit(users.getSelectionModel().getSelectedItem()));
        edit.disableProperty().bind(users.getSelectionModel().selectedItemProperty().isNull());
        VBox.setVgrow(users, Priority.ALWAYS);
        getChildren().addAll(Ui.title("Llogaritë e përdoruesve"),
            Ui.row(Ui.primary("Llogari e re", () -> edit(null)), edit, Ui.button("Rifresko", this::load)),
            users, Ui.row(previous, pageNumber, next));
        load();
    }

    private void page(int delta) {
        offset = Math.max(0, offset + delta);
        load();
    }

    private void load() {
        int requested = offset;
        app.call(Operation.LIST_USERS, new Page(requested), Users.class, result -> {
            if (offset != requested) return;
            users.getItems().setAll(result.rows());
            previous.setDisable(offset == 0);
            next.setDisable(!result.more());
            pageNumber.setText("Faqja " + (offset / PAGE_SIZE + 1));
        });
    }

    private void edit(User user) {
        var username = new TextField(user == null ? "" : user.username());
        username.setDisable(user != null);
        var name = new TextField(user == null ? "" : user.fullName());
        var roles = new ComboBox<Role>();
        roles.getItems().setAll(Role.values());
        roles.setValue(user == null ? Role.MEMBER : user.role());
        var active = new CheckBox("Lejo identifikimin");
        active.setSelected(user == null || user.active());
        var password = new PasswordField();
        password.setPromptText(user == null ? "Të paktën 10 karaktere" : "Plotëso për ta rivendosur");
        var form = Ui.form();
        Ui.field(form, 0, "Përdoruesi", username);
        Ui.field(form, 1, "Emri i plotë", name);
        Ui.field(form, 2, "Roli", roles);
        Ui.field(form, 3, "Aktivizimi", active);
        Ui.field(form, 4, "Fjalëkalimi", password);
        var dialog = Ui.dialog(app.window(), user == null ? "Llogari e re" : "Përditëso llogarinë",
            form, Ui.SAVE, Ui.CANCEL);
        if (dialog.showAndWait().orElse(Ui.CANCEL) == Ui.SAVE) {
            var request = new UserEdit(user == null ? 0 : user.id(), username.getText().strip(), name.getText(),
                roles.getValue(), active.isSelected(), password.getText());
            password.clear();
            app.call(Operation.SAVE_USER, request, Id.class, ignored -> load());
        }
    }
}
