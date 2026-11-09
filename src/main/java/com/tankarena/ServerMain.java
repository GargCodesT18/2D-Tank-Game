package com.tankarena;

/** Dedicated server entry point; it survives room-host departures independently of any client. */
public final class ServerMain {
    public static void main(String[] args) {
        try {
            if(args.length>1)throw new IllegalArgumentException();
            if(args.length==1)System.setProperty("tankarena.server.port",args[0]);
            try(MultiplayerServer server=new MultiplayerServer(NetworkConfiguration.load(true))) {
                Runtime.getRuntime().addShutdownHook(new Thread(server::close,"tank-arena-server-shutdown"));
                server.start();System.out.println("Tank Arena authoritative service ready.");
                new java.util.concurrent.CountDownLatch(1).await();
            }
        } catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        catch(java.io.IOException | IllegalArgumentException invalid) {
            PrivacyDiagnostics.report(PrivacyDiagnostics.Event.SERVICE_START_FAILED);
            System.exit(1);
        }
    }
    private ServerMain() { }
}
