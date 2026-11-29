package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.security.KeyStore;

import javax.net.ssl.*;

/** Ephemeral TLS identity for loopback protocol tests. */
public final class LoopbackTls {
    /** Prevents instantiation of the loopback TLS fixture factory. */
    private LoopbackTls() {}

    /**
     * Creates a self-signed localhost identity and the matching test trust anchor.
     *
     * @param dir private temporary directory for the keystore
     * @return server and client context for the local fixture
     * @throws Exception if keystore creation or TLS initialization fails
     */
    public static SSLContext create(Path dir) throws Exception {
        Path ks = dir.resolve("fixture.p12");
        String pwd = "local-fixture";
        var keytool =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "keytool")
                                        .toString(),
                                "-genkeypair",
                                "-alias",
                                "local",
                                "-dname",
                                "CN=localhost",
                                "-ext",
                                "SAN=dns:localhost,ip:127.0.0.1",
                                "-keyalg",
                                "EC",
                                "-validity",
                                "2",
                                "-keystore",
                                ks.toString(),
                                "-storepass",
                                pwd,
                                "-keypass",
                                pwd)
                        .redirectErrorStream(true)
                        .start();
        assertEquals(0, keytool.waitFor(), new String(keytool.getInputStream().readAllBytes()));
        var store = KeyStore.getInstance(ks.toFile(), pwd.toCharArray());
        var keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, pwd.toCharArray());
        var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(store);
        var ssl = SSLContext.getInstance("TLS");
        ssl.init(keys.getKeyManagers(), trust.getTrustManagers(), null);
        return ssl;
    }
}
