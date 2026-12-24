package nwltech.crm.backendjava.modules.tasks.infrastructure;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.tasks.domain.*;
@Repository
@Profile({"dev","prod"})
public class JdbcTaskRepository implements TaskRepository{
    private final JdbcTemplate db;
    public JdbcTaskRepository(JdbcTemplate db){this.db=db;}
    @Override public List<Task> list(String company){
        return db.query("SELECT * FROM crm_v2_tasks WHERE company_id=? ORDER BY CASE WHEN status='ABERTA' THEN 0 ELSE 1 END,created_at DESC",(r,n)->{
            Timestamp due=r.getTimestamp("due_at");
            return new Task(r.getString("id"),r.getString("company_id"),r.getString("lead_id"),r.getString("title"),r.getString("description"),
                due==null?null:due.toLocalDateTime(),TaskStatus.valueOf(r.getString("status")),r.getString("source"),r.getString("dedupe_key"),r.getTimestamp("created_at").toLocalDateTime());
        },company);
    }
    @Override public boolean insert(Task t){
        try{db.update("INSERT INTO crm_v2_tasks(id,company_id,lead_id,title,description,due_at,status,source,dedupe_key) VALUES(?,?,?,?,?,?,?,?,?)",
            t.id(),t.companyId(),t.leadId(),t.title(),t.description(),t.due()==null?null:Timestamp.valueOf(t.due()),t.status().name(),t.source(),t.dedupeKey());return true;}
        catch(DuplicateKeyException e){if(t.dedupeKey()==null)throw e;return false;}
    }
    @Override public boolean changeStatus(String company,String id,TaskStatus status){return db.update("UPDATE crm_v2_tasks SET status=? WHERE company_id=? AND id=?",status.name(),company,id)==1;}
    @Override public boolean hasOpenWithPrefix(String company,String prefix){
        return db.queryForObject("SELECT COUNT(*) FROM crm_v2_tasks WHERE company_id=? AND status='ABERTA' AND dedupe_key LIKE ?",Integer.class,company,prefix+"%")>0;
    }
}


