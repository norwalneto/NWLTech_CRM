package nwltech.crm.backendjava.modules.mcpoauth.application;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.shared.web.CrmException;

@Component
@Profile({"dev","prod"})
public class McpSearchLedger {
    private final JdbcTemplate db;
    public McpSearchLedger(JdbcTemplate db){this.db=db;}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void reserve(String company,String id){
        db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,company);
        if(!db.queryForList("SELECT request_id FROM crm_v2_mcp_search_requests WHERE company_id=? AND request_id=?",company,id).isEmpty())
            throw CrmException.conflict("Já existe uma tentativa com esta chave; consulte o resultado e não repita.");
        long now=Instant.now().getEpochSecond();
        if(!db.queryForList("SELECT request_id FROM crm_v2_mcp_search_requests WHERE company_id=? AND state='PROCESSANDO' AND attempted_at>?",company,now-240).isEmpty())
            throw CrmException.conflict("Já existe uma busca em andamento; consulte o resultado antes de iniciar outra.");
        db.update("INSERT INTO crm_v2_mcp_search_requests(company_id,request_id,attempted_at,state) VALUES(?,?,?,'PROCESSANDO')",company,id,now);
    }
    public Map<String,Object> status(String company,String id){
        var rows=db.queryForList("SELECT request_id,attempted_at,state,encontrados,novos,duplicados,invalidos FROM crm_v2_mcp_search_requests WHERE company_id=? AND request_id=?",company,id);
        if(rows.size()!=1)throw CrmException.notFound();
        var row=new LinkedHashMap<>(rows.getFirst());
        if("PROCESSANDO".equals(row.get("state"))&&((Number)row.get("attempted_at")).longValue()<Instant.now().getEpochSecond()-240)row.put("state","NAO_CONFIRMADO");
        return row;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void complete(String company,String id,Map<String,Object> result){
        db.update("UPDATE crm_v2_mcp_search_requests SET state='CONCLUIDO',encontrados=?,novos=?,duplicados=?,invalidos=? WHERE company_id=? AND request_id=? AND state='PROCESSANDO'",
            result.get("encontrados_na_busca"),result.get("novos_salvos"),result.get("duplicados_ignorados"),result.get("invalidos_ignorados"),company,id);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void uncertain(String company,String id){
        db.update("UPDATE crm_v2_mcp_search_requests SET state='NAO_CONFIRMADO' WHERE company_id=? AND request_id=? AND state='PROCESSANDO'",company,id);
    }
}
