package edu.fakulteti.projekti09.klienti;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.stage.Window;

final class Ui {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        .withZone(ZoneId.systemDefault());

    private Ui() {}

    static String date(long epoch) { return DATE.format(Instant.ofEpochMilli(epoch)); }

    static String stylesheet() { return Ui.class.getResource("/projekti09.css").toExternalForm(); }

    static Button button(String caption, Runnable action) {
        Button button = new Button(caption);
        button.setOnAction(event -> action.run());
        return button;
    }

    static Button primary(String caption, Runnable action) {
        Button button = button(caption, action);
        button.getStyleClass().add("primary");
        return button;
    }

    static Label title(String title) {
        var label = new Label(title);
        label.getStyleClass().add("heading");
        label.setWrapText(true);
        return label;
    }

    static Label muted(String content) {
        var label = new Label(content);
        label.getStyleClass().add("muted");
        label.setWrapText(true);
        return label;
    }

    static HBox row(Node... nodes) {
        var box = new HBox(8, nodes);
        box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        return box;
    }

    static void field(GridPane grid, int row, String label, Node field) {
        Label caption = new Label(label);
        caption.setLabelFor(field);
        grid.addRow(row, caption, field);
        GridPane.setHgrow(field, javafx.scene.layout.Priority.ALWAYS);
    }

    static GridPane form() {
        var grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(12, 0, 8, 0));
        return grid;
    }

    static Dialog<ButtonType> dialog(Window owner, String title, Node content, ButtonType... buttons) {
        var dialog = new Dialog<ButtonType>();
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setResizable(true);
        dialog.getDialogPane().getStylesheets().add(stylesheet());
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(buttons);
        return dialog;
    }

    static final ButtonType SAVE = new ButtonType("Ruaj", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
    static final ButtonType CANCEL = new ButtonType("Anulo", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
    static final ButtonType CLOSE = new ButtonType("Mbyll", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);

    static <T> TableColumn<T, String> column(String caption, double width, Function<T, String> value) {
        var column = new TableColumn<T, String>(caption);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }
}
