package nwltech.crm.backendjava.modules.intelligence.infrastructure;
import java.sql.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.intelligence.domain.*;
import nwltech.crm.backendjava.modules.companies.domain.BusinessCatalog;
@Repository
@Profile({"dev","prod"})
public class JdbcAiSettingsRepository implements AiSettingsRepository{
    private final JdbcTemplate db;
    public JdbcAiSettingsRepository(JdbcTemplate db){this.db=db;}
    @Override public Optional<AiSettings> find(String company){
        return db.query("SELECT * FROM crm_v2_ai_settings WHERE company_id=?",(r,n)->new AiSettings(r.getString("model"),r.getString("instructions"),r.getString("knowledge"),r.getString("examples"),r.getString("encrypted_key"),r.getBoolean("automatic"),r.getBoolean("core_enabled")),company).stream().findFirst();
    }
    @Override public void save(String company,AiSettings s){
        db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,company);
        if(db.update("UPDATE crm_v2_ai_settings SET model=?,instructions=?,knowledge=?,examples=?,encrypted_key=?,automatic=?,core_enabled=? WHERE company_id=?",s.model(),s.instructions(),s.knowledge(),s.examples(),s.encryptedKey(),s.automatic(),s.coreEnabled(),company)==0)
            db.update("INSERT INTO crm_v2_ai_settings(company_id,model,instructions,knowledge,examples,encrypted_key,automatic,core_enabled) VALUES(?,?,?,?,?,?,?,?)",company,s.model(),s.instructions(),s.knowledge(),s.examples(),s.encryptedKey(),s.automatic(),s.coreEnabled());
    }
    private AiMaterial material(ResultSet r,int n)throws SQLException{return new AiMaterial(r.getString("id"),r.getString("name"),r.getInt("size_bytes"),r.getString("content"),r.getTimestamp("created_at").toLocalDateTime());}
    @Override public List<AiMaterial> materials(String company){return db.query("SELECT * FROM crm_v2_materials WHERE company_id=? AND name<>? ORDER BY created_at DESC",this::material,company,BusinessCatalog.STORAGE_NAME);}
    @Override public Optional<AiMaterial> findMaterial(String company,String id){return db.query("SELECT * FROM crm_v2_materials WHERE company_id=? AND id=? AND name<>?",this::material,company,id,BusinessCatalog.STORAGE_NAME).stream().findFirst();}
    @Override public AddResult addMaterial(String company,AiMaterial m,int limit){
        db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,company);
        var names=db.queryForList("SELECT name FROM crm_v2_materials WHERE company_id=? AND name<>?",String.class,company,BusinessCatalog.STORAGE_NAME);
        if(names.stream().anyMatch(n->java.text.Normalizer.normalize(n,java.text.Normalizer.Form.NFC).equalsIgnoreCase(m.name())))return AddResult.DUPLICATE;
        if(names.size()>=limit)return AddResult.LIMIT;
        db.update("INSERT INTO crm_v2_materials(id,company_id,name,size_bytes,content) VALUES(?,?,?,?,?)",m.id(),company,m.name(),m.byteCount(),m.content());return AddResult.ADDED;
    }
    @Override public boolean removeMaterial(String company,String id){return db.update("DELETE FROM crm_v2_materials WHERE id=? AND company_id=? AND name<>?",id,company,BusinessCatalog.STORAGE_NAME)==1;}
}


