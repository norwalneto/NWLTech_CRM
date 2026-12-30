package nwltech.crm.backendjava.modules.mcpoauth.application;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.shared.web.CrmException;

/** Durable attempt reservation; a provider timeout must never result in a duplicate retry. */
@Component
@Profile({"dev","prod"})
public class McpWhatsAppReplyLedger {
    private final JdbcTemplate db;
    public McpWhatsAppReplyLedger(JdbcTemplate db){this.db=db;}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void reserve(String company,String conversation,long inbound){
        try{
            db.update("INSERT INTO crm_v2_mcp_wa_reply_attempts(company_id,conversation_id,inbound_id,attempted_at) VALUES(?,?,?,?)",
                company,conversation,inbound,Instant.now().getEpochSecond());
        }catch(DuplicateKeyException e){
            throw CrmException.conflict("Já houve tentativa de resposta para esta mensagem. Confira a conversa manualmente; não repita.");
        }
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void confirm(String company,String conversation,long inbound,long outbound){
        if(outbound<=0)return;
        db.update("UPDATE crm_v2_mcp_wa_reply_attempts SET confirmed_outbound_id=? WHERE company_id=? AND conversation_id=? AND inbound_id=? AND confirmed_outbound_id IS NULL",
            outbound,company,conversation,inbound);
    }
    public Set<Long> confirmedOutbound(String company,String conversation){
        return new HashSet<>(db.queryForList("SELECT confirmed_outbound_id FROM crm_v2_mcp_wa_reply_attempts WHERE company_id=? AND conversation_id=? AND confirmed_outbound_id IS NOT NULL",Long.class,company,conversation));
    }
}
