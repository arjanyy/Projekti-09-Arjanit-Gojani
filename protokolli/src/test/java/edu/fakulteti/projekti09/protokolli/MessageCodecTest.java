package edu.fakulteti.projekti09.protokolli;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.util.ArrayList;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;
import static org.junit.jupiter.api.Assertions.*;

class MessageCodecTest {
    @Test
    void lexonDyKornizaTeNjepasnjeshme() throws IOException {
        var request = new Request(47, Operation.VOTE, new Cast(9, Choice.ABSTAIN));
        var event = new VoteEvent(new VoteSnapshot(2, 9, VotingStatus.OPEN, 4, 3, 1));
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        MessageCodec.write(out, MessageCodec.encode(request));
        MessageCodec.write(out, MessageCodec.encode(event));

        var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(request, MessageCodec.read(in, Request.class));
        assertEquals(event, MessageCodec.read(in, VoteEvent.class));
        assertEquals(-1, in.read());
    }

    @Test
    void refuzonGjatesineParaAlokimit() throws IOException {
        var bytes = new ByteArrayOutputStream();
        new DataOutputStream(bytes).writeInt(MessageCodec.MAX_FRAME + 1);
        assertThrows(IOException.class, () -> MessageCodec.read(
            new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), Message.class));
    }

    @Test
    void refuzonKlasatJashteProtokollit() throws IOException {
        var serialized = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(serialized)) {
            out.writeObject(new ArrayList<>());
        }
        var bytes = new ByteArrayOutputStream();
        MessageCodec.write(new DataOutputStream(bytes), serialized.toByteArray());
        assertThrows(java.io.InvalidClassException.class, () -> MessageCodec.read(
            new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), Message.class));
    }

    @Test
    void ruanNumeriminMeTeRiDheGjendjenMeTeAvancuar() {
        var old = new VoteSnapshot(1, 2, VotingStatus.OPEN, 2, 1, 0);
        var recent = new VoteSnapshot(1, 2, VotingStatus.OPEN, 5, 1, 2);
        var closed = new VoteSnapshot(1, 2, VotingStatus.CLOSED, 5, 1, 2);
        assertEquals(recent, old.latest(recent));
        assertEquals(recent, recent.latest(old));
        assertEquals(closed, recent.latest(closed));
    }
}
