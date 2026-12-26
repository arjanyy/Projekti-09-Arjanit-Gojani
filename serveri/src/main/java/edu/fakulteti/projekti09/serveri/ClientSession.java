package edu.fakulteti.projekti09.serveri;

import edu.fakulteti.projekti09.protokolli.MessageCodec;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.net.ssl.SSLSocket;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;

final class ClientSession implements Runnable, AutoCloseable {
    private final SSLSocket socket;
    private final RequestDispatcher dispatcher;
    private final ExecutorService writers;
    private final Consumer<ClientSession> onClose;
    private final ArrayBlockingQueue<byte[]> outgoing = new ArrayBlockingQueue<>(16);
    private final Semaphore queuedBytes = new Semaphore(8 * 1024 * 1024);
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile AuthService.Identity identity;

    ClientSession(SSLSocket socket, RequestDispatcher dispatcher, ExecutorService writers,
                  Consumer<ClientSession> onClose) {
        this.socket = socket;
        this.dispatcher = dispatcher;
        this.writers = writers;
        this.onClose = onClose;
    }

    AuthService.Identity identity() { return identity; }

    void authenticate(AuthService.Identity authenticated) { identity = authenticated; }

    @Override public void run() {
        try {
            socket.setSoTimeout(8_000);
            socket.startHandshake();
            socket.setSoTimeout(45_000);
            var in = new DataInputStream(socket.getInputStream());
            writers.execute(this::writeMessages);
            while (!closed.get()) {
                Request request = MessageCodec.read(in, Request.class);
                Response response = dispatcher.dispatch(this, request);
                try {
                    enqueue(MessageCodec.encode(response));
                } catch (IOException tooLarge) {
                    enqueue(MessageCodec.encode(new Response(response.requestId(), Code.CONFLICT,
                        "Përgjigjja tejkalon madhësinë e lejuar.", new Empty())));
                }
            }
        } catch (IOException | RejectedExecutionException ignored) {
            // Fundi i stream-it, timeout-i dhe mesazhet e palexueshme mbyllin seancën.
        } finally {
            close();
        }
    }

    void enqueue(byte[] frame) {
        if (closed.get()) return;
        if (!queuedBytes.tryAcquire(frame.length)) {
            close();
            return;
        }
        if (closed.get() || !outgoing.offer(frame)) {
            queuedBytes.release(frame.length);
            close();
        }
    }

    private void writeMessages() {
        try {
            var out = new DataOutputStream(socket.getOutputStream());
            while (!closed.get()) {
                byte[] frame = outgoing.poll(1, TimeUnit.SECONDS);
                if (frame == null) continue;
                try {
                    MessageCodec.write(out, frame);
                } finally {
                    queuedBytes.release(frame.length);
                }
            }
        } catch (IOException ignored) {
            // Mbyllja e socket-it zgjon lexuesin ose shkruesin e bllokuar.
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            close();
        }
    }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        try { socket.close(); } catch (IOException ignored) {}
        outgoing.clear();
        onClose.accept(this);
    }
}
