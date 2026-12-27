package nwltech.crm.backendjava.modules.companies.infrastructure;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.companies.domain.BusinessCatalog;
import nwltech.crm.backendjava.modules.companies.domain.BusinessCatalogRepository;

/** Private structured knowledge document per tenant, using the existing knowledge store. */
@Repository
@Profile({"dev","prod"})
public class JdbcBusinessCatalogRepository implements BusinessCatalogRepository {
    private final JdbcTemplate db;
    public JdbcBusinessCatalogRepository(JdbcTemplate db){this.db=db;}
    private String id(String company){return UUID.nameUUIDFromBytes((company+":nwl-business-catalog-v1").getBytes(StandardCharsets.UTF_8)).toString();}
    public Optional<String> read(String company){return db.query("SELECT content FROM crm_v2_materials WHERE company_id=? AND id=? AND name=?",(r,n)->r.getString(1),company,id(company),BusinessCatalog.STORAGE_NAME).stream().findFirst();}
    public void lock(String company){db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,company);}
    public void save(String company,String json){
        int bytes=json.getBytes(StandardCharsets.UTF_8).length;
        if(db.update("UPDATE crm_v2_materials SET content=?,size_bytes=? WHERE company_id=? AND id=? AND name=?",json,bytes,company,id(company),BusinessCatalog.STORAGE_NAME)==0)
            db.update("INSERT INTO crm_v2_materials(id,company_id,name,size_bytes,content) VALUES(?,?,?,?,?)",id(company),company,BusinessCatalog.STORAGE_NAME,bytes,json);
    }
}
