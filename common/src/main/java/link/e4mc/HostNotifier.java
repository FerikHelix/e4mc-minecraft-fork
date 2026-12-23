package link.e4mc;

/** Tells the host what is happening to their shared world. */
interface HostNotifier {
    void domainAssigned(String domain);

    void broadcast(String message);

    void relayLost();

    void error();
}
