package nwltech.crm.backendjava.modules.dashboard.infrastructure;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.dashboard.domain.*;
@Repository
@Profile({"dev","prod"})
public class JdbcDashboardRepository implements DashboardRepository{
    private final JdbcTemplate db;
    public JdbcDashboardRepository(JdbcTemplate db){this.db=db;}
    @Override public void verifyStorage(){db.queryForObject("SELECT 1",Integer.class);}
    @Override public DashboardMetrics metrics(String company){
        Map<String,Integer> count=new LinkedHashMap<>();for(String s:List.of("NOVO","PENDENTE","CONTATO","FECHADO","PERDIDO"))count.put(s,0);
        db.query("SELECT stage,COUNT(*) FROM crm_v2_leads WHERE company_id=? GROUP BY stage",r->{count.put(r.getString(1),r.getInt(2));},company);
        int tasks=db.queryForObject("SELECT COUNT(*) FROM crm_v2_tasks WHERE company_id=? AND status='ABERTA'",Integer.class,company);
        return new DashboardMetrics(Map.copyOf(count),tasks);
    }
}


