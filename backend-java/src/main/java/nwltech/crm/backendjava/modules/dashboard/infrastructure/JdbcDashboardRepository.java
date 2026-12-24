package nwltech.crm.backendjava.modules.dashboard.infrastructure;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataAccessException;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.dashboard.domain.*;
@Repository
@Profile({"dev","prod"})
public class JdbcDashboardRepository implements DashboardRepository{
    private final JdbcTemplate db;
    public JdbcDashboardRepository(JdbcTemplate db){this.db=db;}
    @Override public void verifyStorage(){db.queryForObject("SELECT 1",Integer.class);}
    @Override public void verifyReadiness(){
        // Readiness is deliberately independent of automatic startup migrations.
        // Only validate/inspect existing history; never migrate, baseline, repair or clean.
        try{
            var flyway=Flyway.configure().dataSource(Objects.requireNonNull(db.getDataSource()))
                .locations("classpath:db/migration").cleanDisabled(true).baselineOnMigrate(false).load();
            if(!flyway.validateWithResult().validationSuccessful||flyway.info().pending().length!=0)
                throw notReady();
            // A valid history alone cannot prove a table was not removed out of band.
            var tables=List.of("crm_v2_companies","crm_v2_users","crm_v2_sessions","crm_v2_otp","crm_v2_invites",
                "crm_v2_company_logos","crm_v2_leads","crm_v2_tasks","crm_v2_whatsapp_channels","crm_v2_conversations",
                "crm_v2_messages","crm_v2_meta_attempts","crm_v2_ai_settings","crm_v2_materials","crm_v2_ai_jobs","crm_v2_ai_insights");
            db.queryForList(String.join(" UNION ALL ",tables.stream().map(t->"SELECT 1 FROM "+t+" WHERE 1=0").toList()));
            db.queryForList("SELECT display_phone,verified_name FROM crm_v2_whatsapp_channels WHERE 1=0");
        }catch(FlywayException|DataAccessException e){throw notReady();}
    }
    private CrmException notReady(){
        return new CrmException(HttpStatus.SERVICE_UNAVAILABLE,"Estrutura de banco ainda não validada. Confira as migrações.");
    }
    @Override public DashboardMetrics metrics(String company){
        Map<String,Integer> count=new LinkedHashMap<>();for(String s:List.of("NOVO","PENDENTE","CONTATO","FECHADO","PERDIDO"))count.put(s,0);
        db.query("SELECT stage,COUNT(*) FROM crm_v2_leads WHERE company_id=? GROUP BY stage",r->{count.put(r.getString(1),r.getInt(2));},company);
        int tasks=db.queryForObject("SELECT COUNT(*) FROM crm_v2_tasks WHERE company_id=? AND status='ABERTA'",Integer.class,company);
        return new DashboardMetrics(Map.copyOf(count),tasks);
    }
}


