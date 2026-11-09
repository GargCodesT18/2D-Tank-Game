package com.tankarena;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RegenerationNetworkTest {
    @Test void serverHealingCrossesTcpAndClientHealCommandIsRejected() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();
            try(SixPlayerTest.Client host=new SixPlayerTest.Client(server.getPort());SixPlayerTest.Client guest=new SixPlayerTest.Client(server.getPort())) {
                host.client.createRoom(TankType.ASSAULT,ArenaMap.DESERT_OUTPOST);String code=host.await("ROOM_CREATED|").split("\\|")[1];
                guest.client.joinRoom(code,TankType.ASSAULT);guest.await("ROOM_JOINED|");GameRoom room=server.getRoomManager().getRoom(code);
                host.client.ready();guest.client.ready();SixPlayerTest.await(()->room.canStart(1));host.client.startMatch();host.await("START|");
                // Prepare the fixture before publishing it through the room's volatile world boundary.
                GameWorld fixture=new GameWorld(Collections.nCopies(2,TankType.ASSAULT),ArenaMap.DESERT_OUTPOST);
                for(Tank tank:fixture.getTanks())tank.takeDamage(60);
                for(int i=0;i<118;i++)fixture.updateMultiplayer(.05,List.of());room.setWorld(fixture);
                host.client.send("HEAL|100000");assertEquals("ERROR|INVALID_COMMAND",host.await("ERROR|"));
                GameWorld replica=new GameWorld(Collections.nCopies(2,TankType.ASSAULT),ArenaMap.DESERT_OUTPOST);
                SixPlayerTest.await(()->{String state=host.client.consumeSnapshot();if(state!=null)replica.applyNetworkSnapshot(state);return replica.getPlayerHealth()>40&&replica.getPlayerHealth()<50&&replica.getTank(0).isRegenerating();});
                double accepted=replica.getPlayerHealth();for(int i=0;i<200;i++)replica.updateEffects(.05);
                assertEquals(accepted,replica.getPlayerHealth());assertTrue(replica.getTank(0).isRegenerating());
                assertEquals(0,replica.getPlayerDamageDealt(0));assertEquals(0,replica.getPlayerShotsFired(0));
                assertThrows(IllegalStateException.class,()->replica.configureRegeneration(new RegenerationRules(0,1,1)));
            }
            SixPlayerTest.await(()->server.getRoomManager().getRoomCount()==0);
        }
    }
}
