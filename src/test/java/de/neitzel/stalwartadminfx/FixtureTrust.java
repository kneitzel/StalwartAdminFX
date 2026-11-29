package de.neitzel.stalwartadminfx;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Arrays;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.extension.*;

/** Installs the controlled server's CA for one integration test, including in reused test JVMs. */
final class FixtureTrust implements BeforeEachCallback, AfterEachCallback {
    /** Creates a JUnit extension that saves and restores the JVM TLS context for a controlled test. */
    FixtureTrust() {}

    /** JVM-wide TLS context to restore after the controlled fixture finishes. */
    private SSLContext previous;

    /**
     * Installs the fixture CA for clients that use the JVM's default TLS context.
     *
     * @param ignored JUnit context for the current fixture
     * @throws Exception if the configured truststore cannot initialize the JVM TLS context
     */
    @Override public void beforeEach(ExtensionContext ignored) throws Exception {
        var config=JsonParser.parseString(Files.readString(Path.of(System.getenv("STALWART_FX_FIXTURE"),"profile.json"))).getAsJsonObject();
        var store=KeyStore.getInstance("PKCS12");
        char[] password=config.get("truststore_password").getAsString().toCharArray();
        try(var input=Files.newInputStream(Path.of(config.get("truststore_file").getAsString()))){
            store.load(input,password);
        }finally{Arrays.fill(password,'\0');}
        var trust=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(store);
        var context=SSLContext.getInstance("TLS");context.init(null,trust.getTrustManagers(),null);
        previous=SSLContext.getDefault();
        SSLContext.setDefault(context);
    }

    /**
     * Restores the default TLS context saved before the fixture ran.
     *
     * @param ignored JUnit context for the current fixture
     */
    @Override public void afterEach(ExtensionContext ignored) {
        if(previous!=null)SSLContext.setDefault(previous);
    }
}
