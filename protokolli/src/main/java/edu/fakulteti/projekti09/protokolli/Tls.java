package edu.fakulteti.projekti09.protokolli;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

public final class Tls {
    private Tls() {}

    public static SSLContext server(Path path, char[] password) throws GeneralSecurityException, IOException {
        KeyStore keys = KeyStore.getInstance(path.toFile(), password);
        var factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keys, password);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(), null, null);
        return context;
    }

    public static SSLContext client(Path path, char[] password) throws GeneralSecurityException, IOException {
        KeyStore trust = KeyStore.getInstance(path.toFile(), password);
        var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        return context;
    }
}
