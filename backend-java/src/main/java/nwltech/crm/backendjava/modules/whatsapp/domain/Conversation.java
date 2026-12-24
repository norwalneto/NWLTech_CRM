package nwltech.crm.backendjava.modules.whatsapp.domain;
import java.time.Instant;
public record Conversation(String id,String companyId,String contactKey,String phone,String bsuid,String name,String leadId,
    long readId,boolean archived,Long archivedAt,String archiveReason,boolean aiPaused,long lastReceived,long lastEvent){
    public long windowExpiry(){return lastReceived>0?lastReceived+86400:0;}
    public boolean windowOpen(){return windowExpiry()>Instant.now().getEpochSecond();}
}

