package com.tankarena;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import javax.net.ssl.*;

/** One configuration boundary. Remote connections require explicit production mode and JSSE TLS. */
record NetworkConfiguration(boolean production, String host, String bind, int port, int maxConnections) {
    NetworkConfiguration {
        if (port < 0 || port > 65535 || (production && port == 0)
                || maxConnections < 1 || maxConnections > 128 || !validHost(host) || !validHost(bind)
                || (!production && (!loopback(host) || !loopback(bind))))
            throw new IllegalArgumentException("Invalid network configuration");
    }

    static NetworkConfiguration load(boolean server) {
        return from(System.getProperties(), System.getenv(), server);
    }

    static NetworkConfiguration from(Properties properties, Map<String,String> env, boolean server) {
        String mode = value(properties,env,"mode","development");
        if (!mode.equals("development") && !mode.equals("production")) throw invalid();
        boolean production = mode.equals("production");
        String host = value(properties,env,"server.host",production ? "" : "127.0.0.1");
        String bind = value(properties,env,"server.bind",production && server ? "" : "127.0.0.1");
        String port = value(properties,env,"server.port",production ? "" : "5050");
        try {
            int parsed = Integer.parseInt(port);
            if(parsed == 0) throw invalid(); // Ephemeral ports are reserved for local test constructors.
            return new NetworkConfiguration(production,host,bind,parsed,
                    Integer.parseInt(value(properties,env,"server.maxConnections","24")));
        } catch (NumberFormatException ex) { throw invalid(); }
    }

    static NetworkConfiguration local(int port) { return local("127.0.0.1",port); }
    static NetworkConfiguration local(String host,int port) {
        return new NetworkConfiguration(false,host,"127.0.0.1",port,24);
    }
    private static String value(Properties props,Map<String,String> env,String key,String fallback) {
        return props.getProperty("tankarena."+key,
                env.getOrDefault("TANKARENA_"+key.replace('.','_').toUpperCase(Locale.ROOT),fallback)).trim();
    }
    private static boolean validHost(String host) {
        return host != null && host.length() <= 253 && !host.isEmpty()
                && host.matches("[A-Za-z0-9:._-]+") && !host.startsWith("-");
    }
    private static boolean loopback(String host) {
        if (host == null) return false;
        if(host.equalsIgnoreCase("localhost") || host.equals("::1")) return true;
        if(!host.matches("127(\\.[0-9]{1,3}){3}")) return false;
        for(String part:host.split("\\.")) if(Integer.parseInt(part)>255) return false;
        return true;
    }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid network configuration"); }

    ServerSocket listen() throws IOException {
        ServerSocket socket = production ? context(true).getServerSocketFactory().createServerSocket() : new ServerSocket();
        try {
            if(socket instanceof SSLServerSocket tls) tls.setEnabledProtocols(new String[]{"TLSv1.3","TLSv1.2"});
            InetAddress address = InetAddress.getByName(bind);
            if(!production && !address.isLoopbackAddress()) throw new IOException("Invalid local binding");
            socket.bind(new InetSocketAddress(address,port),maxConnections);
            return socket;
        } catch(IOException | RuntimeException ex) { socket.close(); throw ex; }
    }

    Socket connect() throws IOException {
        Socket socket = production ? context(false).getSocketFactory().createSocket() : new Socket();
        try {
            socket.connect(new InetSocketAddress(host,port),5000);
            if(!production && !socket.getInetAddress().isLoopbackAddress()) throw new IOException("Invalid local endpoint");
            socket.setSoTimeout(5000);
            if(socket instanceof SSLSocket tls) {
                SSLParameters params = tls.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");
                params.setProtocols(new String[]{"TLSv1.3","TLSv1.2"});
                tls.setSSLParameters(params);
                tls.startHandshake();
            }
            return socket;
        } catch(IOException | RuntimeException ex) { socket.close(); throw ex; }
    }

    /** Secrets are environment-only and never included in records, exceptions, UI or logs. */
    private static SSLContext context(boolean server) throws IOException {
        char[] password = null;
        try {
            String prefix = server ? "TANKARENA_TLS_KEYSTORE" : "TANKARENA_TLS_TRUSTSTORE";
            String file = System.getenv(prefix);
            KeyManager[] keys = null; TrustManager[] trust = null;
            if(server || file != null) {
                String secret = System.getenv(prefix+"_PASSWORD");
                if(file == null || secret == null || secret.isEmpty()) throw new IOException("TLS configuration unavailable");
                password = secret.toCharArray();
                Path path = Path.of(file);
                if(Files.size(path)>4_194_304 || Files.isSymbolicLink(path)) throw new IOException("Invalid TLS store");
                KeyStore store = KeyStore.getInstance("PKCS12");
                try(InputStream in = Files.newInputStream(path,java.nio.file.LinkOption.NOFOLLOW_LINKS)) { store.load(in,password); }
                if(server) {
                    KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
                    factory.init(store,password); keys = factory.getKeyManagers();
                } else {
                    TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                    factory.init(store); trust = factory.getTrustManagers();
                }
            }
            SSLContext context = SSLContext.getInstance("TLS"); context.init(keys,trust,null); return context;
        } catch(IOException | GeneralSecurityException | RuntimeException ex) {
            throw new IOException("TLS configuration unavailable");
        } finally { if(password != null) Arrays.fill(password,'\0'); }
    }

    @Override public String toString() { return "NetworkConfiguration[mode="+(production?"production":"development")+"]"; }
}
