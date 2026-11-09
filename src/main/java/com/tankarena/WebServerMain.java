package com.tankarena;

/** Public browser release entry point. No JavaFX application or toolkit is started. */
public final class WebServerMain {
    private WebServerMain() { }
    public static void main(String[] args) {
        try {
            WebServer server = new WebServer(WebConfiguration.from(System.getenv()));
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try { server.close(); }
                catch (Exception failure) { System.err.println("Tank Arena shutdown did not finish cleanly."); }
            }, "tank-arena-shutdown"));
            server.start();
            System.out.println("Tank Arena browser server ready: " + server.origin());
            server.join();
            if (!server.healthy()) System.exit(1);
        } catch (IllegalArgumentException configuration) {
            System.err.println(configuration.getMessage());
            System.exit(2);
        } catch (Exception failure) {
            System.err.println("Tank Arena could not start. Check the port and deployment configuration.");
            System.exit(1);
        }
    }
}
