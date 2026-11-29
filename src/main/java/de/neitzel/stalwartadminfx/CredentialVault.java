package de.neitzel.stalwartadminfx;

import com.github.javakeyring.Keyring;

/**
 * Boundary to the operating system's credential manager. Only API keys and refresh tokens are
 * eligible.
 */
interface CredentialVault {
    /**
     * Looks up a reusable credential.
     *
     * @param id profile credential namespace
     * @return stored secret, or null when absent
     * @throws Exception if the operating system storage is unavailable
     */
    String read(String id) throws Exception;

    /**
     * Stores a reusable credential in the operating system keyring.
     *
     * @param id profile credential namespace
     * @param value API key or refresh token
     * @throws Exception if the credential cannot be saved
     */
    void save(String id, String value) throws Exception;

    /**
     * Removes an obsolete credential.
     *
     * @param id profile credential namespace
     * @throws Exception if the credential cannot be removed
     */
    void remove(String id) throws Exception;

    /**
     * Provides the native macOS, Windows or Linux credential backend.
     *
     * @return operating-system keyring boundary opened on demand
     */
    static CredentialVault system() {
        return new CredentialVault() {
            /** Service namespace used to isolate this application’s entries in the system keyring. */
            private static final String SERVICE = "de.neitzel.StalwartAdminFX";

            @Override
            public String read(String id) throws Exception {
                try (Keyring ring = Keyring.create()) {
                    return ring.getPassword(SERVICE, id);
                }
            }

            @Override
            public void save(String id, String value) throws Exception {
                try (Keyring ring = Keyring.create()) {
                    ring.setPassword(SERVICE, id, value);
                }
            }

            @Override
            public void remove(String id) throws Exception {
                try (Keyring ring = Keyring.create()) {
                    ring.deletePassword(SERVICE, id);
                }
            }
        };
    }

    /**
     * Provides a backend for a host without persistent credential storage.
     *
     * @return unavailable storage that permits callers to operate in session-only mode
     */
    static CredentialVault memoryOnly() {
        return new CredentialVault() {
            @Override
            public String read(String id) {
                return null;
            }

            @Override
            public void save(String id, String value) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void remove(String id) {}
        };
    }
}
