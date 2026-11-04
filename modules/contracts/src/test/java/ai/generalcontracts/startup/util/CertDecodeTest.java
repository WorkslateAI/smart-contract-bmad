package ai.generalcontracts.startup.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CertDecodeTest {
    private static final String STORE_PASSWORD = "test-keystore-password";
    private static final String PASSWORD_ENV = "CLIENT_KEYSTORE_PASSWORD";
    private static final String KEYTOOL_PASSWORD_ENV = "CERTDECODE_TEST_PASSWORD";
    private static final String ALIAS = "test-client";

    @TempDir
    Path temporaryDirectory;

    @Test
    void mainLoadsDefaultClientKeystoreAndPrintsItsCertificate() throws Exception {
        Path keystore = temporaryDirectory.resolve("Workslate-PKI/keystores/client-keystore.p12");
        createKeystore(keystore);

        CommandResult result = runMain(temporaryDirectory, STORE_PASSWORD);

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("alias name: " + ALIAS, "CN=CertDecodeTest");
    }

    @Test
    void mainAcceptsAnAlternateKeystorePath() throws Exception {
        Path keystore = temporaryDirectory.resolve("custom/client.p12");
        createKeystore(keystore);

        CommandResult result = runMain(temporaryDirectory, STORE_PASSWORD, keystore.toString());

        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("alias name: " + ALIAS);
    }

    @Test
    void mainFailsClearlyWhenPasswordIsMissing() throws Exception {
        CommandResult result = runMain(temporaryDirectory, null);

        assertThat(result.exitCode()).isNotZero();
        assertThat(result.output()).contains("Set CLIENT_KEYSTORE_PASSWORD");
    }

    @Test
    void rejectsAnEmptyPkcs12Keystore() throws Exception {
        char[] password = STORE_PASSWORD.toCharArray();
        KeyStore keystore = KeyStore.getInstance("PKCS12");
        keystore.load(null, password);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        keystore.store(encoded, password);

        assertThatThrownBy(() -> CertDecode.decodeCertificate(
                new ByteArrayInputStream(encoded.toByteArray()),
                password
        ))
                .isInstanceOf(GeneralSecurityException.class)
                .hasMessage("Keystore contains no certificates.");
    }

    private void createKeystore(Path keystore) throws Exception {
        Files.createDirectories(keystore.getParent());
        Path keytool = Paths.get(
                System.getProperty("java.home"),
                "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "keytool.exe" : "keytool"
        );
        ProcessBuilder builder = new ProcessBuilder(
                keytool.toString(),
                "-genkeypair",
                "-alias", ALIAS,
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-validity", "1",
                "-dname", "CN=CertDecodeTest",
                "-storetype", "PKCS12",
                "-keystore", keystore.toString(),
                "-storepass:env", KEYTOOL_PASSWORD_ENV,
                "-keypass:env", KEYTOOL_PASSWORD_ENV,
                "-noprompt"
        ).redirectErrorStream(true);
        builder.environment().put(KEYTOOL_PASSWORD_ENV, STORE_PASSWORD);
        Process process = builder.start();

        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(finished)
                .as("keytool should finish. Output: %s", output)
                .isTrue();
        assertThat(process.exitValue())
                .as("keytool should create the test keystore. Output: %s", output)
                .isZero();
    }

    private CommandResult runMain(Path workingDirectory, String password, String... args) throws Exception {
        Path java = Paths.get(
                System.getProperty("java.home"),
                "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java"
        );
        Path classes = Paths.get(CertDecode.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> command = new ArrayList<>(List.of(
                java.toString(),
                "-cp", classes.toString(),
                CertDecode.class.getName()
        ));
        command.addAll(List.of(args));

        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(workingDirectory.toFile())
                .redirectErrorStream(true);
        if (password == null) {
            builder.environment().remove(PASSWORD_ENV);
        } else {
            builder.environment().put(PASSWORD_ENV, password);
        }

        Process process = builder.start();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        assertThat(finished).isTrue();
        return new CommandResult(
                process.exitValue(),
                new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
        );
    }

    private record CommandResult(int exitCode, String output) {
    }
}
