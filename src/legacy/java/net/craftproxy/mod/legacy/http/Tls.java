package net.craftproxy.mod.legacy.http;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * HTTPS for old Java 8 builds. Some launchers still start this Minecraft version with a Java from 2015, which
 * lacks the root certificates many websites use today. They are bundled and trusted in addition to Java's own.
 */
final class Tls {
    static final SSLContext CONTEXT = create();

    private Tls() {
    }

    private static SSLContext create() {
        try {
            SSLContext context = SSLContext.getInstance("TLSv1.2");
            context.init(null, new TrustManager[]{new Either(trustManager(null), trustManager(bundled()))}, null);
            return context;
        } catch (Exception e) {
            System.err.println("[CraftProxy] Only Java's own certificates are available: " + e);
            try {
                return SSLContext.getDefault();
            } catch (GeneralSecurityException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    private static KeyStore bundled() throws Exception {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        try (InputStream in = Tls.class.getResourceAsStream("/assets/craftproxy/roots.pem")) {
            int index = 0;
            for (Certificate certificate : CertificateFactory.getInstance("X.509").generateCertificates(in)) {
                store.setCertificateEntry("root" + index++, certificate);
            }
        }
        return store;
    }

    private static X509TrustManager trustManager(KeyStore store) throws GeneralSecurityException {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        for (TrustManager manager : factory.getTrustManagers()) {
            if (manager instanceof X509TrustManager x509) return x509;
        }
        throw new GeneralSecurityException("No X509 trust manager");
    }

    /** Accepts a server that Java's certificates or the bundled ones vouch for. Host names are checked by the callers. */
    private record Either(X509TrustManager system, X509TrustManager bundled) implements X509TrustManager {
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            try {
                system.checkServerTrusted(chain, authType);
            } catch (CertificateException e) {
                bundled.checkServerTrusted(chain, authType);
            }
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            system.checkClientTrusted(chain, authType);
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            List<X509Certificate> all = new ArrayList<>(Arrays.asList(system.getAcceptedIssuers()));
            all.addAll(Arrays.asList(bundled.getAcceptedIssuers()));
            return all.toArray(new X509Certificate[0]);
        }
    }
}
