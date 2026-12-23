package link.e4mc.dialtone;

import link.e4mc.iroh.Stream;

import java.util.concurrent.CompletableFuture;

/** The parts of an Iroh stream that channels need, so that they can be tested without natives. */
interface DialtoneStream {
    /** Completes with null at the end of the stream. */
    CompletableFuture<byte[]> read(int maxLength);

    /** Copies the data before returning. */
    CompletableFuture<Void> write(byte[] data);

    void close();

    static DialtoneStream of(Stream stream) {
        return new DialtoneStream() {
            @Override
            public CompletableFuture<byte[]> read(int maxLength) {
                return stream.readIrohStreamByteArray(maxLength);
            }

            @Override
            public CompletableFuture<Void> write(byte[] data) {
                return stream.writeIrohStreamByteArray(data, 0, data.length);
            }

            @Override
            public void close() {
                stream.close();
            }
        };
    }
}
