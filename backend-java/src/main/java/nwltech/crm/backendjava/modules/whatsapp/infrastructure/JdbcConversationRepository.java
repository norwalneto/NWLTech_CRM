package nwltech.crm.backendjava.modules.whatsapp.infrastructure;
import java.sql.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.whatsapp.domain.*;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;
@Repository
@Profile({"dev","prod"})
public class JdbcConversationRepository implements ConversationRepository{
    private final JdbcTemplate db;
    public JdbcConversationRepository(JdbcTemplate db){this.db=db;}
    private Conversation conversation(ResultSet r,int n)throws SQLException{
        return new Conversation(r.getString("id"),r.getString("company_id"),r.getString("contact_key"),r.getString("phone"),r.getString("bsuid"),r.getString("name"),r.getString("lead_id"),r.getLong("read_id"),r.getBoolean("archived"),r.getObject("archived_at",Long.class),r.getString("archive_reason"),r.getBoolean("ai_paused"),r.getLong("last_received"),r.getLong("last_event"));
    }
    private Message message(ResultSet r,int n)throws SQLException{
        return new Message(r.getLong("id"),r.getString("company_id"),r.getString("conversation_id"),r.getString("meta_id"),r.getString("direction"),r.getString("kind"),r.getString("body"),r.getLong("event_time"),r.getString("delivery_status"),r.getString("referral_id"));
    }
    @Override public void lockCompany(String company){db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,company);}
    @Override public Optional<Conversation> find(String company,String id){return db.query("SELECT * FROM crm_v2_conversations WHERE company_id=? AND id=?",this::conversation,company,id).stream().findFirst();}
    @Override public Optional<Conversation> findContact(String company,String key,String bsuid){
        var matches=db.query("SELECT * FROM crm_v2_conversations WHERE company_id=? AND (contact_key=? OR (bsuid<>'' AND bsuid=?))",this::conversation,company,key,Objects.toString(bsuid,""));
        if(matches.size()>1)throw new DomainValidationException("Contato ambíguo. Revise os registros antes de mesclar.");
        return matches.stream().findFirst();
    }
    @Override public List<Conversation> list(String company,String state){
        String suffix=switch(state){case "ativas"->" AND archived=FALSE";case "arquivadas"->" AND archived=TRUE";case "todas"->"";default->throw new DomainValidationException("Filtro inválido.");};
        return db.query("SELECT * FROM crm_v2_conversations WHERE company_id=?"+suffix+" ORDER BY last_event DESC,id",this::conversation,company);
    }
    @Override public void insert(Conversation c){db.update("INSERT INTO crm_v2_conversations(id,company_id,contact_key,phone,bsuid,name,lead_id,read_id,archived,archive_reason,ai_paused,last_received,last_event) VALUES(?,?,?,?,?,?,?,0,FALSE,'',FALSE,0,0)",c.id(),c.companyId(),c.contactKey(),c.phone(),c.bsuid(),c.name(),c.leadId());}
    @Override public void linkLead(String company,String id,String lead){db.update("UPDATE crm_v2_conversations SET lead_id=? WHERE company_id=? AND id=?",lead,company,id);}
    @Override public void linkPhone(String company,String id,String key,String phone){db.update("UPDATE crm_v2_conversations SET contact_key=?,phone=? WHERE company_id=? AND id=? AND phone=''",key,phone,company,id);}
    @Override public void linkBusinessId(String company,String id,String bsuid){db.update("UPDATE crm_v2_conversations SET bsuid=? WHERE company_id=? AND id=? AND bsuid=''",bsuid,company,id);}
    @Override public Optional<Message> findByMetaId(String company,String meta){return db.query("SELECT * FROM crm_v2_messages WHERE company_id=? AND meta_id=?",this::message,company,meta).stream().findFirst();}
    @Override public List<Message> messages(String company,String conversation){return db.query("SELECT * FROM crm_v2_messages WHERE company_id=? AND conversation_id=? ORDER BY event_time,id",this::message,company,conversation);}
    @Override public Optional<Message> latest(String company,String conversation){return db.query("SELECT * FROM crm_v2_messages WHERE company_id=? AND conversation_id=? ORDER BY event_time DESC,id DESC LIMIT 1",this::message,company,conversation).stream().findFirst();}
    @Override public int unread(String company,String conversation,long read){return db.queryForObject("SELECT COUNT(*) FROM crm_v2_messages WHERE company_id=? AND conversation_id=? AND direction='received' AND id>?",Integer.class,company,conversation,read);}
    @Override public boolean containsMessage(String company,String conversation,long message){return db.queryForObject("SELECT COUNT(*) FROM crm_v2_messages WHERE company_id=? AND conversation_id=? AND id=?",Integer.class,company,conversation,message)>0;}
    @Override public void insertMessage(Message m){db.update("INSERT INTO crm_v2_messages(company_id,conversation_id,meta_id,direction,kind,body,event_time,delivery_status,referral_id) VALUES(?,?,?,?,?,?,?,?,?)",m.companyId(),m.conversationId(),m.metaId(),m.direction(),m.kind(),m.body(),m.eventTime(),m.deliveryStatus(),m.referralId());}
    @Override public void updateLastEvent(String company,String id,long instant){db.update("UPDATE crm_v2_conversations SET last_event=CASE WHEN last_event<? THEN ? ELSE last_event END WHERE company_id=? AND id=?",instant,instant,company,id);}
    @Override public void reopen(String company,String id,long instant){db.update("UPDATE crm_v2_conversations SET last_received=CASE WHEN last_received<? THEN ? ELSE last_received END,archived=FALSE,archived_at=NULL,archive_reason='' WHERE company_id=? AND id=?",instant,instant,company,id);}
    @Override public void markRead(String company,String id,long message){db.update("UPDATE crm_v2_conversations SET read_id=CASE WHEN read_id<? THEN ? ELSE read_id END WHERE company_id=? AND id=?",message,message,company,id);}
    @Override public boolean archive(String company,String id,boolean value,Long at,String reason){return db.update("UPDATE crm_v2_conversations SET archived=?,archived_at=?,archive_reason=? WHERE company_id=? AND id=?",value,at,reason,company,id)==1;}
    @Override public boolean pause(String company,String id,boolean value){return db.update("UPDATE crm_v2_conversations SET ai_paused=? WHERE company_id=? AND id=?",value,company,id)==1;}
    @Override public void delivery(String company,String meta,String state){
        db.update("UPDATE crm_v2_messages SET delivery_status=? WHERE company_id=? AND meta_id=? AND direction='sent' AND (delivery_status IS NULL OR (delivery_status<>'read' AND (delivery_status<>'delivered' OR ?='read') AND (delivery_status<>'failed' OR ? IN ('delivered','read'))))",state,company,meta,state,state);
    }
}


