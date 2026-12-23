package link.e4mc.dialtone;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/** A connection and its only stream, whose operations are completed by the test. */
class FakeTransport implements DialtoneConnection, DialtoneStream {
    final CompletableFuture<DialtoneStream> opening = new CompletableFuture<>();
    record Write(byte[] data, CompletableFuture<Void> done) {}

    final List<Write> writes = new CopyOnWriteArrayList<>();
    CompletableFuture<byte[]> reading;
    int connectionCloses = 0;
    int streamCloses = 0;

    final DialtoneStream stream = new DialtoneStream() {
        @Override
        public CompletableFuture<byte[]> read(int maxLength) {
            return FakeTransport.this.read(maxLength);
        }

        @Override
        public CompletableFuture<Void> write(byte[] data) {
            return FakeTransport.this.write(data);
        }

        @Override
        public void close() {
            streamCloses++;
        }
    };

    @Override
    public CompletableFuture<DialtoneStream> openStream() {
        return opening;
    }

    @Override
    public CompletableFuture<DialtoneStream> acceptStream() {
        return opening;
    }

    @Override
    public CompletableFuture<byte[]> read(int maxLength) {
        reading = new CompletableFuture<>();
        return reading;
    }

    @Override
    public CompletableFuture<Void> write(byte[] data) {
        var write = new Write(data, new CompletableFuture<>());
        writes.add(write);
        return write.done;
    }

    @Override
    public byte[] exportKeyingMaterial(byte[] label, byte[] context, int length) {
        return new byte[length];
    }

    @Override
    public String peerAddress() {
        return "peer";
    }

    @Override
    public String debugInfo() {
        return "fake";
    }

    @Override
    public void close() {
        connectionCloses++;
    }
}
