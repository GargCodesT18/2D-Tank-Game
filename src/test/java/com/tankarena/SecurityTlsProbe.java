package com.tankarena;

import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

/** Separate JVM makes test trust material environment-only, just like deployment secrets. */
public final class SecurityTlsProbe {
    public static void main(String[] args) throws Exception {
        int port;
        try(ServerSocket reserve=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){port=reserve.getLocalPort();}
        NetworkConfiguration config=new NetworkConfiguration(true,"localhost","127.0.0.1",port,24);
        try(MultiplayerServer server=new MultiplayerServer(config)) {
            server.start();
            boolean untrusted=false;
            try(SSLSocket socket=(SSLSocket)SSLSocketFactory.getDefault().createSocket("localhost",port)) {
                socket.setSoTimeout(5000);socket.startHandshake();
            }catch(SSLException expected){untrusted=true;}
            check(untrusted);
            boolean wrongName=false;
            try(var socket=new NetworkConfiguration(true,"127.0.0.1","127.0.0.1",port,24).connect()) {
                throw new AssertionError("Hostname mismatch accepted");
            }catch(SSLException expected){wrongName=true;}
            check(wrongName);
            List<MultiplayerClient> clients=new ArrayList<>();
            List<BlockingQueue<String>> messages=new ArrayList<>();
            try {
                for(int i=0;i<6;i++) {
                    BlockingQueue<String> queue=new LinkedBlockingQueue<>();messages.add(queue);
                    clients.add(new MultiplayerClient(config,queue::add));
                    check(clients.get(i).isSecure());
                }
                clients.get(0).createRoom(TankType.SCOUT,ArenaMap.INDUSTRIAL_WARZONE);
                String code=await(messages.get(0),"ROOM_CREATED|").split("\\|")[1];
                for(int i=1;i<6;i++){clients.get(i).joinRoom(code,TankType.SCOUT);await(messages.get(i),"ROOM_JOINED|");}
                GameRoom room=server.getRoomManager().getRoom(code);check(room.getPlayerCount()==6);
                for(var client:clients)client.ready();waitUntil(()->room.canStart(1));
                clients.get(0).startMatch();for(var queue:messages)await(queue,"START|");
                for(var client:clients)waitUntil(()->client.consumeSnapshot()!=null);
                clients.get(0).close();waitUntil(()->room.getOwnerPlayerId()==2);check(room.isMatchStarted());
            }finally{clients.forEach(MultiplayerClient::close);}
            waitUntil(()->server.connectionCount()==0 && server.getRoomManager().getRoomCount()==0);
        }
        System.out.println("TLS verification passed.");
    }
    private static void check(boolean condition){if(!condition)throw new AssertionError("TLS verification failed");}
    private static void waitUntil(java.util.function.BooleanSupplier condition)throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
        while(System.nanoTime()<deadline){if(condition.getAsBoolean())return;Thread.sleep(10);}
        throw new AssertionError("TLS state transition timed out");
    }
    private static String await(BlockingQueue<String> queue,String prefix)throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
        while(System.nanoTime()<deadline){String event=queue.poll(100,TimeUnit.MILLISECONDS);if(event!=null&&event.startsWith(prefix))return event;}
        throw new AssertionError("TLS response missing");
    }
    private SecurityTlsProbe() { }
}
