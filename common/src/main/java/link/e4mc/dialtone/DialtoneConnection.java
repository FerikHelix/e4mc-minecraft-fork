package link.e4mc.dialtone;

import link.e4mc.iroh.Connection;

import java.util.concurrent.CompletableFuture;

/** The parts of an Iroh connection that channels need, so that they can be tested without natives. */
interface DialtoneConnection {
    CompletableFuture<DialtoneStream> openStream();

    CompletableFuture<DialtoneStream> acceptStream();

    byte[] exportKeyingMaterial(byte[] label, byte[] context, int length);

    String peerAddress();

    String debugInfo();

    void close();

    static DialtoneConnection of(Connection connection) {
        return new DialtoneConnection() {
            @Override
            public CompletableFuture<DialtoneStream> openStream() {
                return connection.openBi().thenApply(DialtoneStream::of);
            }

            @Override
            public CompletableFuture<DialtoneStream> acceptStream() {
                return connection.acceptBi().thenApply(DialtoneStream::of);
            }

            @Override
            public byte[] exportKeyingMaterial(byte[] label, byte[] context, int length) {
                return connection.exportKeyingMaterial(label, context, length);
            }

            @Override
            public String peerAddress() {
                return connection.peerAddress();
            }

            @Override
            public String debugInfo() {
                return connection.debugInfo();
            }

            @Override
            public void close() {
                connection.close(0, new byte[0]);
            }
        };
    }
}
