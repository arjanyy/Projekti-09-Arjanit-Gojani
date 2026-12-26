package edu.fakulteti.projekti09.protokolli;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;

public final class SocketClient implements AutoCloseable {
    private static final String INTERRUPTED = "Lidhja me serverin u ndërpre. Identifikohu përsëri.";
    private final SSLSocket socket;
    private final Consumer<VoteEvent> events;
    private final Consumer<String> disconnected;
    private final ConcurrentHashMap<Long, CompletableFuture<Response>> pending = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean heartbeatStarted = new AtomicBoolean();
    private final ExecutorService writer = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(16), work -> daemon(work, "klienti-shkrues"));
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(
        work -> daemon(work, "klienti-ping"));

    public static SocketClient connect(String host, int port, SSLContext tls, Consumer<VoteEvent> events,
                                       Consumer<String> disconnected) throws IOException {
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress(host, port), 5_000);
            raw.setSoTimeout(8_000);
            SSLSocket socket = (SSLSocket) tls.getSocketFactory().createSocket(raw, host, port, true);
            var parameters = socket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(parameters);
            socket.startHandshake();
            socket.setSoTimeout(45_000);
            return new SocketClient(socket, events, disconnected);
        } catch (IOException | RuntimeException ex) {
            try { raw.close(); } catch (IOException ignored) {}
            throw ex;
        }
    }

    private SocketClient(SSLSocket socket, Consumer<VoteEvent> events, Consumer<String> disconnected) {
        this.socket = socket;
        this.events = Objects.requireNonNull(events);
        this.disconnected = Objects.requireNonNull(disconnected);
        daemon(this::readResponses, "klienti-lexues").start();
    }

    public CompletableFuture<Response> send(Operation operation, Payload payload) {
        long id = sequence.incrementAndGet();
        var future = new CompletableFuture<Response>();
        pending.put(id, future);
        future.orTimeout(20, TimeUnit.SECONDS).whenComplete((response, failure) -> {
            pending.remove(id, future);
            if (failure instanceof java.util.concurrent.TimeoutException) {
                shutdown("Serveri nuk u përgjigj brenda afatit. Identifikohu përsëri.");
            }
        });
        try {
            writer.execute(() -> sendFrame(new Request(id, operation, payload), future));
        } catch (RejectedExecutionException ex) {
            future.completeExceptionally(new IOException(closed.get() ? INTERRUPTED
                : "Ka shumë kërkesa në pritje. Provo përsëri."));
        }
        return future;
    }

    public void startHeartbeat() {
        if (!closed.get() && heartbeatStarted.compareAndSet(false, true)) {
            try {
                heartbeat.scheduleWithFixedDelay(() -> send(Operation.PING, new Empty()).thenAccept(response -> {
                    if (!response.successful()) shutdown(response.text());
                }), 12, 12, TimeUnit.SECONDS);
            } catch (RejectedExecutionException ignored) {
                // Mbyllja e lidhjes mund të ndodhë gjatë nisjes së heartbeat-it.
            }
        }
    }

    private void sendFrame(Request request, CompletableFuture<Response> future) {
        if (future.isDone()) return;
        byte[] frame;
        try {
            frame = MessageCodec.encode(request);
        } catch (IOException ex) {
            future.completeExceptionally(ex);
            return;
        }
        try {
            MessageCodec.write(new DataOutputStream(socket.getOutputStream()), frame);
        } catch (IOException ex) {
            shutdown(INTERRUPTED);
        }
    }

    private void readResponses() {
        try {
            var in = new DataInputStream(socket.getInputStream());
            while (!closed.get()) {
                Message message = MessageCodec.read(in, Message.class);
                if (message instanceof Response response) {
                    var future = pending.get(response.requestId());
                    if (future != null) future.complete(response);
                } else if (message instanceof VoteEvent event) {
                    events.accept(event);
                } else {
                    throw new IOException("Serveri dërgoi një mesazh të papritur.");
                }
            }
        } catch (IOException | RuntimeException ex) {
            shutdown(INTERRUPTED);
        }
    }

    private void shutdown(String reason) {
        if (!closed.compareAndSet(false, true)) return;
        try { socket.close(); } catch (IOException ignored) {}
        writer.shutdownNow();
        heartbeat.shutdownNow();
        pending.forEach((id, future) -> future.completeExceptionally(new IOException(INTERRUPTED)));
        if (reason != null) disconnected.accept(reason);
    }

    @Override public void close() { shutdown(null); }

    private static Thread daemon(Runnable work, String name) {
        var thread = new Thread(work, name);
        thread.setDaemon(true);
        return thread;
    }
}
