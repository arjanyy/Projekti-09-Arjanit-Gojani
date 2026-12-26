package edu.fakulteti.projekti09.serveri;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

final class TcpServer implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(TcpServer.class.getName());
    private final ServerSocket listener;
    private final ExecutorService readers;
    private final ExecutorService writers;
    private final Set<ClientSession> sessions = ConcurrentHashMap.newKeySet();
    private final VoteEventHub events;
    private final RequestDispatcher dispatcher;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final CountDownLatch stopped = new CountDownLatch(1);

    TcpServer(SSLContext tls, InetSocketAddress address, int maxSessions, JdbcStore store) throws IOException {
        listener = tls.getServerSocketFactory().createServerSocket();
        try {
            listener.bind(address, maxSessions);
        } catch (IOException ex) {
            listener.close();
            throw ex;
        }
        readers = new ThreadPoolExecutor(maxSessions, maxSessions, 0, TimeUnit.SECONDS, new SynchronousQueue<>(),
            work -> new Thread(work, "serveri-seanca"));
        writers = new ThreadPoolExecutor(maxSessions, maxSessions, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(maxSessions), work -> new Thread(work, "serveri-shkrues"));
        events = new VoteEventHub(store, sessions);
        dispatcher = new RequestDispatcher(store, events);
        events.start();
        new Thread(this::acceptConnections, "serveri-pranues").start();
    }

    int port() { return listener.getLocalPort(); }

    void await() throws InterruptedException { stopped.await(); }

    private void acceptConnections() {
        try {
            while (!closed.get()) {
                var socket = (SSLSocket) listener.accept();
                var session = new ClientSession(socket, dispatcher, writers, sessions::remove);
                sessions.add(session);
                try {
                    readers.execute(session);
                } catch (RejectedExecutionException ex) {
                    session.close();
                }
            }
        } catch (IOException ex) {
            if (!closed.get()) LOG.log(System.Logger.Level.ERROR, "Pranimi i lidhjeve u ndërpre.", ex);
        } finally {
            close();
            stopped.countDown();
        }
    }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        try { listener.close(); } catch (IOException ignored) {}
        readers.shutdownNow();
        sessions.forEach(ClientSession::close);
        events.close();
        writers.shutdownNow();
    }
}
