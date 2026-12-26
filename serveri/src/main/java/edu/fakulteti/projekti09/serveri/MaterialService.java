package edu.fakulteti.projekti09.serveri;

import java.sql.Connection;
import java.sql.SQLException;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;
import static edu.fakulteti.projekti09.serveri.JdbcStore.*;
import static edu.fakulteti.projekti09.serveri.MeetingService.*;

final class MaterialService {
    Materials listMaterials(Connection c, User actor, ItemPage page) throws SQLException {
        long meeting = itemMeeting(c, page.id());
        viewMeeting(c, actor, meeting);
        requireItem(c, page.id(), meeting);
        var rows = list(c, """
            SELECT id, file_name, size_bytes FROM materials WHERE agenda_item_id = ?
            ORDER BY id LIMIT ? OFFSET ?
            """, row -> new Material(row.getLong("id"), row.getString("file_name"),
                row.getInt("size_bytes")), page.id(), PAGE_SIZE + 1, Validation.offset(page.offset()));
        return new Materials(rows.stream().limit(PAGE_SIZE).toArray(Material[]::new), rows.size() > PAGE_SIZE);
    }

    Id upload(Connection c, User actor, Upload upload) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        String name = Validation.fileName(upload.fileName());
        byte[] content = Validation.required(upload.content());
        if (content.length == 0 || content.length > MAX_FILE) {
            throw Validation.invalid("Materiali duhet të ketë nga 1 bajt deri në 4 MiB.");
        }
        long meeting = itemMeeting(c, upload.itemId());
        editableMeeting(c, actor, meeting);
        requireItem(c, upload.itemId(), meeting);
        long id = insert(c, """
            INSERT INTO materials (agenda_item_id, file_name, size_bytes, content) VALUES (?, ?, ?, ?)
            """, upload.itemId(), name, content.length, content);
        audit(c, actor.id(), "MATERIAL_UPLOADED", "MATERIAL", id);
        return new Id(id);
    }

    FileData download(Connection c, User actor, long material) throws SQLException {
        viewMeeting(c, actor, materialMeeting(c, material));
        FileData file = one(c, "SELECT file_name, content FROM materials WHERE id = ?",
            row -> new FileData(row.getString("file_name"), row.getBytes("content")), material);
        if (file == null) throw new AppException(Code.NOT_FOUND);
        return file;
    }

    Id remove(Connection c, User actor, long material) throws SQLException {
        AuthService.requireRole(actor, Role.SECRETARY);
        editableMeeting(c, actor, materialMeeting(c, material));
        if (update(c, "DELETE FROM materials WHERE id = ?", material) == 0) {
            throw new AppException(Code.NOT_FOUND);
        }
        audit(c, actor.id(), "MATERIAL_REMOVED", "MATERIAL", material);
        return new Id(material);
    }

    private static long materialMeeting(Connection c, long material) throws SQLException {
        Long meeting = one(c, """
            SELECT a.meeting_id FROM materials m JOIN agenda_items a ON a.id = m.agenda_item_id
            WHERE m.id = ?
            """, row -> row.getLong(1), Validation.id(material));
        if (meeting == null) throw new AppException(Code.NOT_FOUND);
        return meeting;
    }

    private static void requireItem(Connection c, long item, long meeting) throws SQLException {
        if (one(c, "SELECT id FROM agenda_items WHERE id = ? AND meeting_id = ?",
                row -> row.getLong(1), item, meeting) == null) {
            throw new AppException(Code.NOT_FOUND);
        }
    }
}
