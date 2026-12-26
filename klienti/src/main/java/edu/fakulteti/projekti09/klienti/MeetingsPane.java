package edu.fakulteti.projekti09.klienti;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;

final class MeetingsPane extends BorderPane {
    private final FacultyApp app;
    private final User user;
    private final TableView<Meeting> list = new TableView<>();
    private final TableView<AgendaItem> agenda = new TableView<>();
    private final TextField search = new TextField();
    private final DatePicker from = new DatePicker();
    private final DatePicker until = new DatePicker();
    private final VBox filters = new VBox(7);
    private final Label header = Ui.title("Zgjidh një mbledhje");
    private final Label schedule = Ui.muted("");
    private final Label votingSummary = Ui.muted("");
    private final TextArea agendaDescription = new TextArea();
    private final FlowPane meetingActions = new FlowPane(7, 7);
    private final FlowPane itemActions = new FlowPane(7, 7);
    private final Button meetingsButton = Ui.button("Mbledhjet", () -> openMode(false));
    private final Button archiveButton = Ui.button("Arkivi", () -> openMode(true));
    private final Button previous = Ui.button("Para", () -> page(-PAGE_SIZE));
    private final Button next = Ui.button("Pas", () -> page(PAGE_SIZE));
    private final Label pageNumber = Ui.muted("Faqja 1");
    private final Map<Long, VoteSnapshot> snapshots = new HashMap<>();
    private boolean archive;
    private boolean updatingList;
    private boolean updatingAgenda;
    private int offset;
    private long listVersion;
    private long detailVersion;
    private long selectedMeeting;
    private MeetingDetails details;

    MeetingsPane(FacultyApp app, User user) {
        this.app = app;
        this.user = user;
        setPadding(new Insets(18));
        configureTables();
        search.setPromptText("Titull mbledhjeje ose tekst vendimi");
        from.setPromptText("Nga data");
        until.setPromptText("Deri më datë");
        search.setOnAction(event -> search());
        filters.getChildren().addAll(search, Ui.row(from, until), Ui.button("Kërko", this::search));
        filters.managedProperty().bind(filters.visibleProperty());
        HBox modes = Ui.row(meetingsButton, archiveButton, Ui.button("Rifresko", this::loadList));
        if (secretary()) modes.getChildren().add(Ui.primary("Mbledhje e re", () -> editMeeting(null)));
        var left = new VBox(10, modes, filters, list, Ui.row(previous, pageNumber, next));
        left.getStyleClass().add("list-panel");
        VBox.setVgrow(list, Priority.ALWAYS);

        agendaDescription.setEditable(false);
        agendaDescription.setWrapText(true);
        agendaDescription.setPrefRowCount(3);
        agendaDescription.setPromptText("Përshkrimi i pikës");
        var right = new VBox(9, header, schedule, meetingActions, Ui.title("Rendi i ditës"), agenda,
            agendaDescription, votingSummary, itemActions);
        right.getStyleClass().add("detail-panel");
        VBox.setVgrow(agenda, Priority.ALWAYS);
        var split = new SplitPane(left, right);
        split.setDividerPositions(0.39);
        setCenter(split);
        openMode(false);
    }

    private boolean secretary() { return user.role() == Role.SECRETARY; }

    private void configureTables() {
        list.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        list.setPlaceholder(new Label("Nuk ka mbledhje për t’u shfaqur."));
        list.getColumns().addAll(List.of(Ui.column("Mbledhja", 220, Meeting::title),
            Ui.column("Data", 130, row -> Ui.date(row.scheduledAt())),
            Ui.column("Gjendja", 110, row -> row.status().toString())));
        list.getSelectionModel().selectedItemProperty().addListener((observable, old, current) -> {
            if (!updatingList) select(current == null ? 0 : current.id());
        });
        agenda.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        agenda.setPlaceholder(new Label("Nuk ka pika në rendin e ditës."));
        agenda.getColumns().addAll(List.of(Ui.column("Nr.", 45, row -> Integer.toString(row.position())),
            Ui.column("Pika", 280, AgendaItem::title), Ui.column("Votimi", 100, row -> row.vote().status().toString()),
            Ui.column("Për", 55, row -> Integer.toString(row.vote().votesFor())),
            Ui.column("Kundër", 70, row -> Integer.toString(row.vote().votesAgainst())),
            Ui.column("Abstenim", 80, row -> Integer.toString(row.vote().abstentions()))));
        agenda.getSelectionModel().selectedItemProperty().addListener((observable, old, current) -> {
            if (!updatingAgenda) renderItemActions();
        });
    }

    private void openMode(boolean archived) {
        archive = archived;
        offset = 0;
        filters.setVisible(archived);
        meetingsButton.setDisable(!archived);
        archiveButton.setDisable(archived);
        select(0);
        loadList();
    }

    private void page(int delta) {
        offset = Math.max(0, offset + delta);
        loadList();
    }

    private void search() {
        offset = 0;
        loadList();
    }

    private void loadList() {
        long version = ++listVersion;
        Consumer<Meetings> apply = result -> {
            if (version != listVersion) return;
            long keep = selectedMeeting;
            updatingList = true;
            list.getItems().setAll(result.rows());
            list.getSelectionModel().clearSelection();
            list.getItems().stream().filter(row -> row.id() == keep).findFirst()
                .ifPresent(row -> list.getSelectionModel().select(row));
            updatingList = false;
            Meeting row = list.getSelectionModel().getSelectedItem();
            select(row == null ? 0 : row.id());
            previous.setDisable(offset == 0);
            next.setDisable(!result.more());
            pageNumber.setText("Faqja " + (offset / PAGE_SIZE + 1));
        };
        if (archive) {
            LocalDate first = from.getValue();
            LocalDate last = until.getValue();
            if (first != null && last != null && last.isBefore(first)) {
                app.notice("Data e fundit duhet të jetë pas datës së fillimit.");
                return;
            }
            try {
                var query = new ArchiveQuery(search.getText(), first == null ? 0 : startOfDay(first),
                    last == null ? 0 : startOfDay(last.plusDays(1)), offset);
                app.call(Operation.SEARCH_ARCHIVE, query, Meetings.class, apply);
            } catch (RuntimeException ex) {
                app.notice("Jep një interval të vlefshëm datash.");
            }
        } else {
            app.call(Operation.LIST_MEETINGS, new Page(offset), Meetings.class, apply);
        }
    }

    private static long startOfDay(LocalDate day) {
        return day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private void select(long id) {
        if (id != selectedMeeting || id == 0) {
            selectedMeeting = id;
            snapshots.clear();
            details = null;
            renderDetails();
        }
        if (id != 0) refreshDetails();
    }

    private void refreshDetails() {
        long id = selectedMeeting;
        long version = ++detailVersion;
        if (id == 0) return;
        app.call(Operation.GET_MEETING, new Id(id), MeetingDetails.class, result -> {
            if (id == selectedMeeting && version == detailVersion) {
                details = result;
                renderDetails();
            }
        });
    }

    void voteEvent(VoteSnapshot event) {
        if (event.meetingId() != selectedMeeting) return;
        VoteSnapshot previous = snapshots.get(event.itemId());
        VoteSnapshot latest = event.latest(previous);
        snapshots.put(event.itemId(), latest);
        if (latest.equals(previous) || details == null) return;
        if (details.meeting().status() == MeetingStatus.SCHEDULED) {
            refreshDetails();
        } else {
            applyVote(latest);
        }
    }

    private void applyVote(VoteSnapshot snapshot) {
        for (int index = 0; index < agenda.getItems().size(); index++) {
            AgendaItem row = agenda.getItems().get(index);
            if (row.id() != snapshot.itemId()) continue;
            if (!row.vote().equals(snapshot)) {
                boolean selected = agenda.getSelectionModel().getSelectedIndex() == index;
                updatingAgenda = true;
                agenda.getItems().set(index, withSnapshot(row, snapshot));
                if (selected) agenda.getSelectionModel().select(index);
                updatingAgenda = false;
                renderItemActions();
            }
            return;
        }
    }

    private void renderDetails() {
        AgendaItem selected = agenda.getSelectionModel().getSelectedItem();
        meetingActions.getChildren().clear();
        updatingAgenda = true;
        agenda.getItems().clear();
        if (details == null) {
            header.setText(selectedMeeting == 0 ? "Zgjidh një mbledhje" : "Duke ngarkuar mbledhjen…");
            schedule.setText("");
        } else {
            Meeting meeting = details.meeting();
            header.setText(meeting.title());
            schedule.setText(Ui.date(meeting.scheduledAt()) + " · " + meeting.location() + " · " + meeting.status());
            for (AgendaItem item : details.agenda()) {
                VoteSnapshot vote = item.vote().latest(snapshots.get(item.id()));
                snapshots.put(item.id(), vote);
                agenda.getItems().add(withSnapshot(item, vote));
            }
            if (selected != null) {
                agenda.getItems().stream().filter(row -> row.id() == selected.id()).findFirst()
                    .ifPresent(row -> agenda.getSelectionModel().select(row));
            }
            if (agenda.getSelectionModel().isEmpty() && !agenda.getItems().isEmpty()) {
                agenda.getSelectionModel().selectFirst();
            }
            renderMeetingActions(meeting);
        }
        updatingAgenda = false;
        renderItemActions();
    }

    private static AgendaItem withSnapshot(AgendaItem item, VoteSnapshot vote) {
        return new AgendaItem(item.id(), item.position(), item.title(), item.description(), vote, item.myChoice());
    }

    private void renderMeetingActions(Meeting meeting) {
        if (secretary()) {
            meetingActions.getChildren().add(Ui.button("Ftesat dhe pjesëmarrja",
                () -> new MeetingDialogs.InvitationsDialog(app, meeting).show()));
            if (meeting.status().editable()) {
                meetingActions.getChildren().addAll(Ui.button("Përditëso mbledhjen", () -> editMeeting(meeting)),
                    Ui.button("Shto pikë", () -> editAgenda(null)));
            }
            if (meeting.status() == MeetingStatus.DRAFT) {
                meetingActions.getChildren().add(Ui.primary("Publiko thirrjen",
                    () -> change(Operation.PUBLISH_MEETING, meeting.id())));
            }
            if (meeting.status() == MeetingStatus.IN_PROGRESS) {
                meetingActions.getChildren().add(Ui.button("Gjenero procesverbalin",
                    () -> change(Operation.GENERATE_MINUTES, meeting.id())));
            }
            if (meeting.status() == MeetingStatus.FINALIZED) {
                meetingActions.getChildren().add(Ui.button("Arkivo",
                    () -> app.call(Operation.ARCHIVE_MEETING, new Id(meeting.id()), Id.class, ignored -> openMode(true))));
            }
        } else if (meeting.status() == MeetingStatus.SCHEDULED || meeting.status() == MeetingStatus.IN_PROGRESS) {
            var attendance = Ui.primary(details.attended() ? "Pjesëmarrja u konfirmua" : "Konfirmo pjesëmarrjen",
                () -> change(Operation.CONFIRM_ATTENDANCE, meeting.id()));
            attendance.setDisable(details.attended());
            meetingActions.getChildren().add(attendance);
        }
        if (details.minutes() != null) {
            meetingActions.getChildren().add(Ui.button("Procesverbali dhe vendimet", () -> showMinutes(details)));
        }
    }

    private void renderItemActions() {
        itemActions.getChildren().clear();
        AgendaItem item = agenda.getSelectionModel().getSelectedItem();
        if (details == null || item == null) {
            agendaDescription.clear();
            votingSummary.setText("");
            return;
        }
        agendaDescription.setText(item.description());
        VoteSnapshot snapshot = item.vote();
        String choice = item.myChoice() == null ? "" : " · Vota jote  " + item.myChoice();
        votingSummary.setText("Gjithsej  " + snapshot.total() + choice);
        Meeting meeting = details.meeting();
        itemActions.getChildren().add(Ui.button("Materialet",
            () -> new MeetingDialogs.MaterialsDialog(app, item, secretary() && meeting.status().editable()).show()));
        if (secretary()) {
            if (meeting.status().editable()) {
                itemActions.getChildren().addAll(Ui.button("Përditëso pikën", () -> editAgenda(item)),
                    Ui.button("Hiq pikën", () -> {
                        if (MeetingDialogs.confirm(app, "Hiq pikën dhe materialet e saj?")) {
                            change(Operation.REMOVE_AGENDA, item.id());
                        }
                    }));
            }
            if (snapshot.status() == VotingStatus.PENDING
                    && (meeting.status() == MeetingStatus.SCHEDULED || meeting.status() == MeetingStatus.IN_PROGRESS)) {
                itemActions.getChildren().add(Ui.primary("Hap votimin", () -> change(Operation.OPEN_VOTE, item.id())));
            }
            if (snapshot.status() == VotingStatus.OPEN) {
                itemActions.getChildren().add(Ui.primary("Mbyll votimin", () -> change(Operation.CLOSE_VOTE, item.id())));
            }
        } else if (snapshot.status() == VotingStatus.OPEN && item.myChoice() == null) {
            for (Choice option : Choice.values()) {
                itemActions.getChildren().add(Ui.primary(option.toString(),
                    () -> app.call(Operation.VOTE, new Cast(item.id(), option), Id.class, ignored -> refreshDetails())));
            }
        }
    }

    private void change(Operation operation, long id) {
        app.call(operation, new Id(id), Id.class, ignored -> {
            if (operation == Operation.PUBLISH_MEETING || operation == Operation.OPEN_VOTE
                    || operation == Operation.GENERATE_MINUTES) loadList();
            else refreshDetails();
        });
    }

    private void editMeeting(Meeting meeting) {
        LocalDateTime initial = meeting == null ? LocalDateTime.now().plusHours(1).withSecond(0).withNano(0)
            : LocalDateTime.ofInstant(Instant.ofEpochMilli(meeting.scheduledAt()), ZoneId.systemDefault());
        var title = new TextField(meeting == null ? "" : meeting.title());
        var location = new TextField(meeting == null ? "" : meeting.location());
        var date = new DatePicker(initial.toLocalDate());
        var time = new TextField(initial.toLocalTime().toString());
        time.setPromptText("14:30");
        var form = Ui.form();
        Ui.field(form, 0, "Titulli", title);
        Ui.field(form, 1, "Vendi", location);
        Ui.field(form, 2, "Data", date);
        Ui.field(form, 3, "Ora lokale", time);
        var dialog = Ui.dialog(app.window(), meeting == null ? "Mbledhje e re" : "Përditëso mbledhjen",
            form, Ui.SAVE, Ui.CANCEL);
        if (dialog.showAndWait().orElse(Ui.CANCEL) != Ui.SAVE) return;
        try {
            if (date.getValue() == null) throw new IllegalArgumentException();
            var local = date.getValue().atTime(LocalTime.parse(time.getText().strip()));
            var zone = ZoneId.systemDefault();
            if (zone.getRules().getValidOffsets(local).isEmpty()) throw new IllegalArgumentException();
            long timestamp = local.atZone(zone).toInstant().toEpochMilli();
            app.call(Operation.SAVE_MEETING, new MeetingEdit(meeting == null ? 0 : meeting.id(),
                title.getText(), location.getText(), timestamp), Id.class, ignored -> openMode(false));
        } catch (DateTimeParseException | IllegalArgumentException ex) {
            app.notice("Shkruaj një datë dhe orë lokale të vlefshme.");
        }
    }

    private void editAgenda(AgendaItem item) {
        long meeting = selectedMeeting;
        var title = new TextField(item == null ? "" : item.title());
        var description = new TextArea(item == null ? "" : item.description());
        description.setPrefRowCount(4);
        description.setWrapText(true);
        int position = item == null ? firstFreePosition() : item.position();
        var number = new TextField(Integer.toString(position));
        var form = Ui.form();
        Ui.field(form, 0, "Pozicioni", number);
        Ui.field(form, 1, "Titulli", title);
        Ui.field(form, 2, "Përshkrimi", description);
        var dialog = Ui.dialog(app.window(), item == null ? "Shto pikë" : "Përditëso pikën", form, Ui.SAVE, Ui.CANCEL);
        if (dialog.showAndWait().orElse(Ui.CANCEL) != Ui.SAVE) return;
        try {
            var input = new AgendaEdit(meeting, item == null ? 0 : item.id(), Integer.parseInt(number.getText().strip()),
                title.getText(), description.getText());
            app.call(Operation.SAVE_AGENDA, input, Id.class, ignored -> refreshDetails());
        } catch (NumberFormatException ex) {
            app.notice("Pozicioni duhet të jetë numër i plotë.");
        }
    }

    private int firstFreePosition() {
        boolean[] used = new boolean[MAX_AGENDA + 1];
        for (AgendaItem item : agenda.getItems()) {
            if (item.position() >= 1 && item.position() <= MAX_AGENDA) used[item.position()] = true;
        }
        for (int position = 1; position <= MAX_AGENDA; position++) {
            if (!used[position]) return position;
        }
        return MAX_AGENDA;
    }

    private void showMinutes(MeetingDetails view) {
        var text = new TextArea(view.minutes().content());
        text.setEditable(false);
        text.setWrapText(true);
        text.setPrefSize(740, 430);

        var decisions = new TableView<Decision>();
        decisions.setPrefSize(740, 430);
        decisions.getColumns().addAll(List.of(Ui.column("Vendimi", 360, row -> row.description().replace('\n', ' ')),
            Ui.column("Rezultati", 105, row -> row.approved() ? "Miratuar" : "Pa miratim"),
            Ui.column("Për", 55, row -> Integer.toString(row.votesFor())),
            Ui.column("Kundër", 75, row -> Integer.toString(row.votesAgainst())),
            Ui.column("Abstenim", 85, row -> Integer.toString(row.abstentions()))));
        decisions.getItems().setAll(view.decisions());
        var tabs = new TabPane(new Tab("Procesverbali", text), new Tab("Vendimet", decisions));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        var save = Ui.button("Ruaj procesverbalin", () -> {
            var chooser = new FileChooser();
            chooser.setTitle("Ruaj procesverbalin");
            chooser.setInitialFileName("procesverbali-" + view.meeting().id() + ".txt");
            var destination = chooser.showSaveDialog(app.window());
            if (destination != null) {
                app.fileOperation(() -> Files.writeString(destination.toPath(), view.minutes().content(),
                    StandardCharsets.UTF_8), ignored -> app.notice("Procesverbali u ruajt."));
            }
        });
        var content = new VBox(10, Ui.muted("Gjeneruar më " + Ui.date(view.minutes().generatedAt())), tabs, save);
        Ui.dialog(app.window(), "Procesverbali dhe vendimet", content, Ui.CLOSE).showAndWait();
    }

}
