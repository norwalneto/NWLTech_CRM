package nwltech.crm.backendjava.modules.tasks.application;
import java.util.*;
import java.sql.Timestamp;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.modules.tasks.domain.*;
import nwltech.crm.backendjava.modules.leads.application.LeadLookup;
import nwltech.crm.backendjava.shared.web.CrmException;
@Service
@Profile({"dev","prod"})
public class TaskService{
    private final TaskRepository repository;private final LeadLookup leads;
    public TaskService(TaskRepository repository,LeadLookup leads){this.repository=repository;this.leads=leads;}
    public List<Map<String,Object>> list(String company){
        return repository.list(company).stream().<Map<String,Object>>map(t->{
            var m=new LinkedHashMap<String,Object>();m.put("id",t.id());m.put("lead_id",t.leadId());m.put("titulo",t.title());m.put("descricao",t.description());
            m.put("vence_em",t.due());m.put("status",t.status().name());m.put("origem",t.source());m.put("criado_em",t.createdAt());return m;
        }).toList();
    }
    @Transactional public void add(String company,String lead,String title,String detail,String source,String dedupe,Timestamp due){
        if(lead!=null&&!leads.exists(company,lead))throw CrmException.notFound();
        repository.insert(Task.create(company,lead,title,detail,due==null?null:due.toLocalDateTime(),source,dedupe));
    }
    @Transactional public void change(String company,String id,String status){
        if(!repository.changeStatus(company,id,TaskStatus.parse(status)))throw CrmException.notFound();
    }
    public boolean hasOpenWithPrefix(String company,String prefix){return repository.hasOpenWithPrefix(company,prefix);}
}


