package edu.fakulteti.projekti09.protokolli;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Set;

import static edu.fakulteti.projekti09.protokolli.Protocol.MAX_FILE;
import static edu.fakulteti.projekti09.protokolli.Protocol.Message;

public final class MessageCodec {
    public static final int MAX_FRAME = 5 * 1024 * 1024;
    private static final Set<Class<?>> TYPES = Set.of(Protocol.class.getDeclaredClasses());

    private MessageCodec() {}

    public static byte[] encode(Message message) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var objects = new ObjectOutputStream(bytes)) {
            objects.writeObject(message);
        }
        if (bytes.size() > MAX_FRAME) {
            throw new IOException("Mesazhi tejkalon madhësinë e lejuar.");
        }
        return bytes.toByteArray();
    }

    public static void write(DataOutputStream out, byte[] frame) throws IOException {
        out.writeInt(frame.length);
        out.write(frame);
        out.flush();
    }

    public static <T extends Message> T read(DataInputStream in, Class<T> expected) throws IOException {
        int length = in.readInt();
        if (length < 1 || length > MAX_FRAME) {
            throw new IOException("Gjatësia e mesazhit nuk lejohet.");
        }

        byte[] frame = new byte[length];
        in.readFully(frame);
        var bytes = new ByteArrayInputStream(frame);
        try (var objects = new ObjectInputStream(bytes)) {
            objects.setObjectInputFilter(MessageCodec::filter);
            Object message = objects.readObject();
            if (!expected.isInstance(message) || bytes.available() != 0) {
                throw new InvalidObjectException("Mesazh i papritur në protokoll.");
            }
            return expected.cast(message);
        } catch (ClassNotFoundException ex) {
            throw new InvalidObjectException("Tip i panjohur i mesazhit.");
        }
    }

    private static ObjectInputFilter.Status filter(ObjectInputFilter.FilterInfo info) {
        if (info.depth() > 18 || info.references() > 20_000 || info.streamBytes() > MAX_FRAME) {
            return ObjectInputFilter.Status.REJECTED;
        }
        Class<?> type = info.serialClass();
        if (type == null) return ObjectInputFilter.Status.UNDECIDED;
        if (type == byte[].class) return permitted(info.arrayLength() <= MAX_FILE);
        if (type.isArray()) {
            return permitted(TYPES.contains(type.getComponentType()) && info.arrayLength() <= 1000);
        }
        return permitted(TYPES.contains(type) || type == Enum.class || type == String.class);
    }

    private static ObjectInputFilter.Status permitted(boolean allowed) {
        return allowed ? ObjectInputFilter.Status.ALLOWED : ObjectInputFilter.Status.REJECTED;
    }
}
