package nwltech.crm.backendjava.modules.leads.infrastructure;

import java.sql.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.leads.domain.*;

@Repository
@Profile({"dev","prod"})
public class JdbcLeadRepository implements LeadRepository{
    private final JdbcTemplate db;
    public JdbcLeadRepository(JdbcTemplate db){this.db=db;}
    private Lead row(ResultSet r,int index)throws SQLException{
        return new Lead(r.getString("id"),r.getString("company_id"),r.getString("place_id"),r.getString("name"),r.getString("phone"),
            r.getString("address"),r.getString("city"),r.getString("niche"),r.getString("website"),r.getBoolean("has_site"),r.getDouble("rating"),r.getString("total_reviews"),
            LeadStage.valueOf(r.getString("stage")),r.getString("notes"),r.getTimestamp("created_at").toLocalDateTime());
    }
    @Override public List<Lead> find(String company,LeadStage stage,String city,String niche,boolean noSite){
        List<Object> params=new ArrayList<>();params.add(company);StringBuilder sql=new StringBuilder("SELECT * FROM crm_v2_leads WHERE company_id=?");
        if(stage!=null){sql.append(" AND stage=?");params.add(stage.name());}
        if(city!=null&&!city.isBlank()){sql.append(" AND LOWER(city) LIKE ?");params.add("%"+city.toLowerCase(Locale.ROOT)+"%");}
        if(niche!=null&&!niche.isBlank()){sql.append(" AND LOWER(niche) LIKE ?");params.add("%"+niche.toLowerCase(Locale.ROOT)+"%");}
        if(noSite)sql.append(" AND has_site=FALSE");
        return db.query(sql.append(" ORDER BY created_at DESC,id").toString(),this::row,params.toArray());
    }
    @Override public Optional<Lead> findById(String company,String id){return db.query("SELECT * FROM crm_v2_leads WHERE company_id=? AND id=?",this::row,company,id).stream().findFirst();}
    @Override public Optional<Lead> findByPhone(String company,String key){return db.query("SELECT * FROM crm_v2_leads WHERE company_id=? AND phone_key=?",this::row,company,key).stream().findFirst();}
    @Override public void insert(Lead l){
        try{db.update("INSERT INTO crm_v2_leads(id,company_id,place_id,name,phone,phone_key,whatsapp_link,address,city,niche,website,has_site,rating,total_reviews,stage,notes) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            l.id(),l.companyId(),l.placeId(),l.name(),l.phone(),l.phoneKey(),l.whatsappLink(),l.address(),l.city(),l.niche(),l.website(),l.hasSite(),l.rating(),l.totalReviews(),l.stage().name(),l.notes());
        }catch(DuplicateKeyException e){throw new Conflict();}
    }
    @Override public void update(Lead l){
        try{db.update("UPDATE crm_v2_leads SET name=?,phone=?,phone_key=?,whatsapp_link=?,address=?,city=?,niche=?,website=?,has_site=?,stage=?,notes=? WHERE company_id=? AND id=?",
            l.name(),l.phone(),l.phoneKey(),l.whatsappLink(),l.address(),l.city(),l.niche(),l.website(),l.hasSite(),l.stage().name(),l.notes(),l.companyId(),l.id());}
        catch(DuplicateKeyException e){throw new Conflict();}
    }
    @Override public boolean delete(String company,String id){return db.update("DELETE FROM crm_v2_leads WHERE company_id=? AND id=?",company,id)>0;}
    @Override public int deleteWithoutPhone(String company){return db.update("DELETE FROM crm_v2_leads WHERE company_id=? AND phone_key IS NULL",company);}
}



