package forge.net;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

import org.testng.Assert;
import org.testng.annotations.Test;

import forge.gamemodes.net.server.FServerManager;
import forge.localinstance.properties.ForgeNetPreferences;
import forge.model.FModel;

/**
 * How a server that wants "any free port" gets one.
 *
 * <p>Every caller that did not have a port in mind picked one by probing — open a
 * {@code ServerSocket(0)}, read its port, <b>close it</b>, then hand the number to
 * {@link FServerManager#startServer} to bind afterwards ({@code PlayBridge.freePort},
 * {@code PortAllocator.allocatePort}). Between the close and the bind anything else on the machine
 * can take that port, and on a claw running several Forge JVMs something did: a CI match start died
 * with {@code java.net.BindException: Address already in use} (run 46226878699, shard 3), and the
 * same race can kill a production match start. Asking for port 0 closes the window — the kernel
 * picks the port inside the bind — but only if the server then says which port it got.
 *
 * <p>A bind that fails must also not leave its two {@code NioEventLoopGroup}s running:
 * {@code startServer} creates them before it binds, and {@code stopServer} returns early while
 * {@code isHosting} is false, so nothing shut them down.
 */
public class FServerPortTest {

    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

    /** Forge's own card data and headless GUI, then never ask about UPnP (it opens a modal dialog). */
    private static void readyForgeWithoutUPnP() {
        TestUtils.ensureFModelInitialized();
        FModel.getNetPreferences().setPref(ForgeNetPreferences.FNetPref.UPnP, "NEVER");
    }

    /** Port 0 is "any free port": the server binds one and reports the one it bound. */
    @Test(timeOut = 60_000)
    public void aServerAskedForPortZeroBindsAFreePortAndSaysWhichOne() throws Exception {
        readyForgeWithoutUPnP();
        final FServerManager server = new FServerManager();
        try {
            server.startServer(0, LOOPBACK);
            Assert.assertTrue(server.isHosting(), "the server is hosting");
            final int port = server.getPort();
            Assert.assertTrue(port > 0, "port 0 means 'any free port', and the server says which it bound; got " + port);
            try (Socket client = new Socket()) {
                client.connect(new InetSocketAddress(LOOPBACK, port), 10_000);
                Assert.assertTrue(client.isConnected(), "the port it reported is the one it listens on");
            }
        } finally {
            server.stopServer();
        }
    }

    /** A bind onto a port something else holds fails, and takes its own event loops with it. */
    @Test(timeOut = 60_000)
    public void aBindThatFailsLeavesNoEventLoopsBehind() throws Exception {
        readyForgeWithoutUPnP();
        try (ServerSocket taken = new ServerSocket(0, 0, LOOPBACK)) {
            final int port = taken.getLocalPort();
            final int before = nettyThreads();
            final FServerManager server = new FServerManager();
            try {
                server.startServer(port, LOOPBACK);
            } catch (final Throwable expected) {
                // A port already held is exactly the race this test is about. Throwable, not
                // RuntimeException: Netty rethrows the original checked BindException unchanged.
            }
            Assert.assertFalse(server.isHosting(), "a server that could not bind is not hosting");
            final long until = System.currentTimeMillis() + 20_000;
            while (nettyThreads() > before && System.currentTimeMillis() < until) {
                Thread.sleep(100);
            }
            // Not assertEquals: another test's own groups may still be winding down, which only ever
            // lowers the count. What must not happen is this attempt's two groups outliving it.
            Assert.assertTrue(nettyThreads() <= before,
                    "a failed bind left its event loops running (stopServer returns early while !isHosting): "
                            + before + " before, " + nettyThreads() + " after");
        }
    }

    /** Live threads of Netty's event loop groups, by the name its default factory gives them. */
    private static int nettyThreads() {
        int count = 0;
        for (final Thread t : Thread.getAllStackTraces().keySet()) {
            final String name = t.getName();
            if (t.isAlive() && name != null && name.startsWith("nioEventLoopGroup")) {
                count++;
            }
        }
        return count;
    }
}
