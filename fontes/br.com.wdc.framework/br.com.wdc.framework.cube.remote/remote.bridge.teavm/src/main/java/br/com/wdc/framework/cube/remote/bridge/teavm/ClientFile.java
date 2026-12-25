package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.function.Consumer;

/**
 * A file the user chose: its name, size and type, and its bytes read a piece at a time, as a browser's {@code File}
 * reads them ({@link Browser#clientFile}); the callbacks come in a task of their own.
 */
public interface ClientFile {

    String name();

    double size();

    String type();

    /** Reads the bytes from {@code start} to {@code end}: {@code onBytes} gets them, {@code onError} when it cannot. */
    void read(double start, double end, Consumer<byte[]> onBytes, Runnable onError);
}
