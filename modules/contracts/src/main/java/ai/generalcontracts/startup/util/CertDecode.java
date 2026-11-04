package ai.generalcontracts.startup.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.Arrays;
import java.util.Enumeration;

public class CertDecode {

    public static void main(String[] args) throws IOException, GeneralSecurityException {
        if (args.length > 1) {
            throw new IllegalArgumentException("Usage: CertDecode [keystore-path]");
        }

        Path keystorePath = args.length == 1
                ? Paths.get(args[0])
                : Paths.get("Workslate-PKI", "keystores", "client-keystore.p12");
        String password = System.getenv("CLIENT_KEYSTORE_PASSWORD");
        if (password == null || password.isEmpty()) {
            throw new IllegalStateException("Set CLIENT_KEYSTORE_PASSWORD to load the client keystore.");
        }

        char[] passwordChars = password.toCharArray();
        try (InputStream input = Files.newInputStream(keystorePath)) {
            decodeCertificate(input, passwordChars);
        } finally {
            Arrays.fill(passwordChars, '\0');
        }
    }

    public static void decodeCertificate(InputStream input, char[] password)
            throws IOException, GeneralSecurityException {
        KeyStore keystore = KeyStore.getInstance("PKCS12");
        keystore.load(input, password);
        printCertificates(keystore);
    }

    public static void decodeCertificate(InputStream input) {
        try (InputStream ownedInput = input) {
            KeyStore keystore = KeyStore.getInstance(KeyStore.getDefaultType());
            keystore.load(ownedInput, new char[0]);
            printCertificates(keystore);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Unable to decode keystore.", e);
        }
    }

    private static void printCertificates(KeyStore keystore) throws GeneralSecurityException {
        Enumeration<String> aliases = keystore.aliases();
        if (!aliases.hasMoreElements()) {
            throw new GeneralSecurityException("Keystore contains no certificates.");
        }
        while (aliases.hasMoreElements()) {
            String alias = aliases.nextElement();
            Certificate certificate = keystore.getCertificate(alias);
            if (certificate == null) {
                throw new GeneralSecurityException("No certificate found for keystore alias: " + alias);
            }
            System.out.println("alias name: " + alias);
            System.out.println(certificate);
        }
    }
}