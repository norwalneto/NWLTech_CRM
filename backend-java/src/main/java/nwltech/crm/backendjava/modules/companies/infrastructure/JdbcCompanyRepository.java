package nwltech.crm.backendjava.modules.companies.infrastructure;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.companies.domain.*;
@Repository
@Profile({"dev","prod"})
public class JdbcCompanyRepository implements CompanyRepository{
    private final JdbcTemplate db;
    public JdbcCompanyRepository(JdbcTemplate db){this.db=db;}
    @Override public Optional<CompanyProfile> find(String id){
        return db.query("SELECT * FROM crm_v2_companies WHERE id=?",(r,n)->new CompanyProfile(r.getString("id"),r.getString("name"),r.getString("description"),
            r.getString("website"),r.getString("public_email"),r.getString("public_phone"),r.getString("city"),r.getString("registration_document")),id).stream().findFirst();
    }
    @Override public void update(CompanyProfile c){db.update("UPDATE crm_v2_companies SET name=?,description=?,website=?,public_email=?,public_phone=?,city=?,registration_document=? WHERE id=?",c.name(),c.description(),c.website(),c.publicEmail(),c.publicPhone(),c.city(),c.registrationDocument(),c.id());}
    @Override public boolean hasLogo(String id){return db.queryForObject("SELECT COUNT(*) FROM crm_v2_company_logos WHERE company_id=?",Integer.class,id)>0;}
    @Override public Optional<Logo> findLogo(String id){return db.query("SELECT mime,data FROM crm_v2_company_logos WHERE company_id=?",(r,n)->new Logo(r.getString(1),r.getBytes(2)),id).stream().findFirst();}
    @Override public void saveLogo(String id,Logo logo){
        db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,id);
        if(db.update("UPDATE crm_v2_company_logos SET mime=?,data=? WHERE company_id=?",logo.mime(),logo.bytes(),id)==0)db.update("INSERT INTO crm_v2_company_logos(company_id,mime,data) VALUES(?,?,?)",id,logo.mime(),logo.bytes());
    }
    @Override public void removeLogo(String id){db.update("DELETE FROM crm_v2_company_logos WHERE company_id=?",id);}
}


