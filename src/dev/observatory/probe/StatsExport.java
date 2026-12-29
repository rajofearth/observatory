package dev.observatory.probe;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.io.*;
import java.time.*;

/** Explicit action only. Read existing local report; never launches collection or schedules an upload. */
final class StatsExport {
    static synchronized RelayFileQueue.Transfer stage(Context c,String day,String desktop,boolean includeApps)throws Exception{
        RelayRegistry r=RelayLocal.registry(c);RelayCrypto.Identity self=RelayLocal.identity(c);
        RelayRegistry.Device peer=StatsExportProtocol.destination(r,self,desktop);
        LocalDate date=LocalDate.parse(day);
        if(date.isAfter(LocalDate.now())||date.isBefore(LocalDate.of(2000,1,1)))throw new IOException("Choose an existing calendar day");
        long start=date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        JSONObject report=Store.get(c).dashboardStrict(start);
        SharedPreferences p=c.getSharedPreferences("observatory_stats_export",Context.MODE_PRIVATE);
        String key="revision-"+self.peer.id;long rev=p.getLong(key,0L)+1;
        if(rev<1||rev>2000000000L)throw new IOException("Summary revision counter exhausted");
        JSONObject doc=StatsExportProtocol.project(report,day,self,includeApps,rev,System.currentTimeMillis());
        JSONObject signed=StatsExportProtocol.signed(doc,self);
        byte[] body=RelayCrypto.bytes(RelayCrypto.canonical(signed));
        // Re-read the owner registry immediately before creating a recipient-encrypted spool.
        RelayRegistry current=RelayLocal.registry(c);RelayCrypto.Identity identity=RelayLocal.identity(c);
        RelayRegistry.Device currentPeer=StatsExportProtocol.destination(current,identity,desktop);
        if(!RelayCrypto.canonical(current.signed).equals(RelayCrypto.canonical(r.signed))||!identity.peer.id.equals(self.peer.id))throw new SecurityException("Paired registry changed; select again");
        if(!p.edit().putLong(key,rev).commit())throw new IOException("Could not save revision");
        try{return RelayFileQueue.stage(new File(c.getFilesDir(),"device-transfers"),new ByteArrayInputStream(body),"obs-stats-"+day+".json",StatsExportProtocol.MIME,"stats",self,currentPeer.peer,null);}
        finally{java.util.Arrays.fill(body,(byte)0);}
    }
}
