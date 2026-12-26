package edu.fakulteti.projekti09.protokolli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.PKIXBuilderParameters;
import java.security.cert.TrustAnchor;
import java.security.cert.X509CertSelector;
import java.security.cert.X509Certificate;
import java.util.Set;
import javax.net.ssl.CertPathTrustManagerParameters;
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

    public static SSLContext client(Path certificate) throws GeneralSecurityException, IOException {
        if (Files.notExists(certificate)) return SSLContext.getDefault();

        X509Certificate server;
        try (var input = Files.newInputStream(certificate)) {
            server = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(input);
        }
        server.checkValidity();
        var parameters = new PKIXBuilderParameters(Set.of(new TrustAnchor(server, null)), new X509CertSelector());
        var factory = TrustManagerFactory.getInstance("PKIX");
        factory.init(new CertPathTrustManagerParameters(parameters));
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        return context;
    }
}
