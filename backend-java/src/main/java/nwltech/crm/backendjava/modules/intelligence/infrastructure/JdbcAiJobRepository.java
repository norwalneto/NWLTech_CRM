package nwltech.crm.backendjava.modules.intelligence.infrastructure;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.intelligence.domain.*;
@Repository
@Profile({"dev","prod"})
public class JdbcAiJobRepository implements AiJobRepository{
    private final JdbcTemplate db;
    public JdbcAiJobRepository(JdbcTemplate db){this.db=db;}
    @Override public boolean enqueue(AiJob job,long now,int limit){
        db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,job.company());
        if(db.queryForObject("SELECT COUNT(*) FROM crm_v2_ai_jobs WHERE company_id=? AND created_epoch>=?",Integer.class,job.company(),now-(now%86400))>=limit)return false;
        try{db.update("INSERT INTO crm_v2_ai_jobs(id,company_id,kind,entity_id,event_key,status,created_epoch) VALUES(?,?,?,?,?,'PENDENTE',?)",job.id(),job.company(),job.kind(),job.entity(),job.eventKey(),now);return true;}
        catch(DuplicateKeyException e){return false;}
    }
    @Override public Optional<AiJob> claimNext(){
        var rows=db.query("SELECT id,company_id,kind,entity_id,event_key FROM crm_v2_ai_jobs WHERE status='PENDENTE' ORDER BY created_epoch,id LIMIT 1",
            (r,n)->new AiJob(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5)));
        if(rows.isEmpty())return Optional.empty();var j=rows.getFirst();return db.update("UPDATE crm_v2_ai_jobs SET status='PROCESSANDO' WHERE id=? AND status='PENDENTE'",j.id())==1?Optional.of(j):Optional.empty();
    }
    @Override public void saveInsight(AiInsight i){db.update("INSERT INTO crm_v2_ai_insights(id,company_id,kind,entity_id,summary,next_action,priority,created_epoch) VALUES(?,?,?,?,?,?,?,?)",i.jobId(),i.company(),i.kind(),i.entity(),i.summary(),i.nextAction(),i.priority(),i.createdEpoch());}
    @Override public void finish(AiJob j,String state){db.update("UPDATE crm_v2_ai_jobs SET status=? WHERE id=? AND company_id=?",state,j.id(),j.company());}
    @Override public List<AiInsight> insights(String company){return db.query("SELECT * FROM crm_v2_ai_insights WHERE company_id=? ORDER BY created_epoch DESC LIMIT 20",(r,n)->new AiInsight(r.getString("id"),r.getString("company_id"),r.getString("kind"),r.getString("entity_id"),r.getString("summary"),r.getString("next_action"),r.getString("priority"),r.getLong("created_epoch")),company);}
}

