package br.com.wdc.framework.cube;

import br.com.wdc.framework.commons.function.ThrowingSupplier;
import br.com.wdc.framework.commons.storage.ClientStorage;

/**
 * Where an application's client is, for what only its host knows: where a load runs, how a file the user chose is
 * read, how a ciphered value is read, what the client keeps, the address published and the client's network address.
 * An application whose host is one object installs it once ({@link CubeApplication#useHost}); without one, each hook
 * of the application does what a local host does, and a host may still override the hook itself.
 */
public interface ClientHost {

    /** Starts a delivery's call off the turn of the actions ({@link CubeApplication#startOffTurn}). */
    void startOffTurn(Runnable call);

    /** Reads a file the user chose from the client ({@link CubeApplication#requestClientFile}). */
    ThrowingSupplier<byte[]> requestClientFile(ChosenFile file, long limit, boolean head);

    /** Every delivery started has had its answer applied ({@link CubeApplication#deliveriesSettled}). */
    void deliveriesSettled();

    /** Deciphers a value the client ciphered ({@link CubeApplication#decipherClientValue}). */
    String decipherClientValue(String b64Text);

    /** What the client keeps for the session ({@link CubeApplication#clientSessionStore}). */
    ClientStorage sessionStore();

    /** What the client keeps across runs ({@link CubeApplication#clientPersistentStore}). */
    ClientStorage persistentStore();

    /** Publishes the address of what the application shows ({@link CubeApplication#updateHistory}). */
    void updateHistory();

    /** The client's network address ({@link CubeApplication#getClientAddress}); {@code null} when none. */
    String clientAddress();
}
