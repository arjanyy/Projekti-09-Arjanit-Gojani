package edu.fakulteti.projekti09.klienti;

import java.nio.file.Files;
import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;

final class MeetingDialogs {
    private MeetingDialogs() {}

    static boolean confirm(FacultyApp app, String question) {
        var yes = new javafx.scene.control.ButtonType("Hiq", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        return Ui.dialog(app.window(), "Konfirmo heqjen", new Label(question), yes, Ui.CANCEL)
            .showAndWait().orElse(Ui.CANCEL) == yes;
    }

    static final class InvitationsDialog {
        private final FacultyApp app;
        private final Meeting meeting;
        private final TableView<Invitation> table = new TableView<>();
        private final Button previous = Ui.button("Para", () -> page(-PAGE_SIZE));
        private final Button next = Ui.button("Pas", () -> page(PAGE_SIZE));
        private int offset;

        InvitationsDialog(FacultyApp app, Meeting meeting) {
            this.app = app;
            this.meeting = meeting;
        }

        void show() {
            table.setPrefSize(675, 385);
            table.setPlaceholder(new Label("Nuk ka anëtarë në këtë faqe."));
            table.getColumns().addAll(List.of(Ui.column("Emri", 210, Invitation::fullName),
                Ui.column("Përdoruesi", 145, Invitation::username),
                Ui.column("Ftesa", 85, row -> row.invited() ? "Po" : "Jo"),
                Ui.column("Pjesëmarrja", 120, row -> row.attended() ? "Konfirmuar" : "Pa konfirmim"),
                Ui.column("Llogaria", 90, row -> row.active() ? "Aktive" : "Joaktive")));
            var toggle = Ui.button("Shto ose hiq ftesën", () -> {
                Invitation row = table.getSelectionModel().getSelectedItem();
                if (row != null) app.call(Operation.SET_INVITATION,
                    new InvitationEdit(meeting.id(), row.userId(), !row.invited()), Id.class, ignored -> load());
            });
            toggle.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
            var content = new VBox(10, table, Ui.row(previous, next));
            if (meeting.status().editable()) content.getChildren().add(toggle);
            var dialog = Ui.dialog(app.window(), "Ftesat dhe pjesëmarrja", content, Ui.CLOSE);
            dialog.setOnShown(event -> load());
            dialog.showAndWait();
        }

        private void page(int delta) {
            offset = Math.max(0, offset + delta);
            load();
        }

        private void load() {
            int cursor = offset;
            app.call(Operation.LIST_INVITATIONS, new ItemPage(meeting.id(), cursor), Invitations.class, result -> {
                if (offset != cursor) return;
                table.getItems().setAll(result.rows());
                previous.setDisable(offset == 0);
                next.setDisable(!result.more());
            });
        }
    }

    static final class MaterialsDialog {
        private final FacultyApp app;
        private final AgendaItem item;
        private final boolean editable;
        private final TableView<Material> table = new TableView<>();
        private final Button previous = Ui.button("Para", () -> page(-PAGE_SIZE));
        private final Button next = Ui.button("Pas", () -> page(PAGE_SIZE));
        private int offset;

        MaterialsDialog(FacultyApp app, AgendaItem item, boolean editable) {
            this.app = app;
            this.item = item;
            this.editable = editable;
        }

        void show() {
            table.setPrefSize(610, 355);
            table.setPlaceholder(new Label("Kjo pikë nuk ka materiale në këtë faqe."));
            table.getColumns().addAll(List.of(Ui.column("Skedari", 440, Material::fileName),
                Ui.column("Madhësia (bajt)", 150, row -> Integer.toString(row.sizeBytes()))));
            var download = Ui.primary("Shkarko", this::download);
            download.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
            var actions = Ui.row(previous, next, download);
            if (editable) {
                var remove = Ui.button("Hiq materialin", this::remove);
                remove.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
                actions.getChildren().addAll(Ui.button("Ngarko material", this::upload), remove);
            }
            var dialog = Ui.dialog(app.window(), "Materialet · " + item.title(), new VBox(10, table, actions), Ui.CLOSE);
            dialog.setOnShown(event -> load());
            dialog.showAndWait();
        }

        private void page(int delta) {
            offset = Math.max(0, offset + delta);
            load();
        }

        private void load() {
            int cursor = offset;
            app.call(Operation.LIST_MATERIALS, new ItemPage(item.id(), cursor), Materials.class, result -> {
                if (offset != cursor) return;
                table.getItems().setAll(result.rows());
                previous.setDisable(offset == 0);
                next.setDisable(!result.more());
            });
        }

        private void upload() {
            var chooser = new FileChooser();
            chooser.setTitle("Zgjidh materialin");
            var file = chooser.showOpenDialog(app.window());
            if (file == null) return;
            app.fileOperation(() -> {
                try (var input = Files.newInputStream(file.toPath())) {
                    return input.readNBytes(MAX_FILE + 1);
                }
            }, bytes -> {
                if (bytes.length == 0 || bytes.length > MAX_FILE) {
                    app.notice("Materiali duhet të ketë nga 1 bajt deri në 4 MiB.");
                } else {
                    app.call(Operation.UPLOAD_MATERIAL, new Upload(item.id(), file.getName(), bytes), Id.class,
                        ignored -> load());
                }
            });
        }

        private void download() {
            Material row = table.getSelectionModel().getSelectedItem();
            if (row == null) return;
            var chooser = new FileChooser();
            chooser.setTitle("Ruaj materialin");
            chooser.setInitialFileName(row.fileName());
            var file = chooser.showSaveDialog(app.window());
            if (file != null) {
                app.call(Operation.DOWNLOAD_MATERIAL, new Id(row.id()), FileData.class, download ->
                    app.fileOperation(() -> Files.write(file.toPath(), download.content()),
                        ignored -> app.notice("Materiali u ruajt.")));
            }
        }

        private void remove() {
            Material row = table.getSelectionModel().getSelectedItem();
            if (row != null && confirm(app, "Hiq materialin e zgjedhur?")) {
                app.call(Operation.REMOVE_MATERIAL, new Id(row.id()), Id.class, ignored -> load());
            }
        }
    }
}
