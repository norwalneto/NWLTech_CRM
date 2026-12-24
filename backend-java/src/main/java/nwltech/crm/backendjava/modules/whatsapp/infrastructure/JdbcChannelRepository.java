package nwltech.crm.backendjava.modules.whatsapp.infrastructure;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.whatsapp.domain.ChannelRepository;
@Repository
@Profile({"dev","prod"})
public class JdbcChannelRepository implements ChannelRepository{
    private final JdbcTemplate db;
    public JdbcChannelRepository(JdbcTemplate db){this.db=db;}
    @Override public Optional<Channel> find(String company){return db.query("SELECT * FROM crm_v2_whatsapp_channels WHERE company_id=?",(r,n)->new Channel(r.getString("company_id"),r.getString("waba_id"),r.getString("phone_id"),r.getString("encrypted_token"),r.getBoolean("verified"),r.getBoolean("subscribed"),r.getObject("expires_at",Long.class),r.getString("display_phone"),r.getString("verified_name")),company).stream().findFirst();}
    @Override public Optional<String> companyFor(String waba,String phone){return db.queryForList("SELECT company_id FROM crm_v2_whatsapp_channels WHERE waba_id=? AND phone_id=?",String.class,waba,phone).stream().findFirst();}
    @Override public void reserve(String company,String waba,String phone,String encrypted,boolean verified){
        db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,company);
        var old=find(company);
        if(old.isPresent()&&(!old.get().phone().equals(phone)||!old.get().waba().equals(waba)))throw new Conflict();
        try{
            if(db.update("UPDATE crm_v2_whatsapp_channels SET encrypted_token=?,verified=?,subscribed=FALSE,expires_at=NULL WHERE company_id=?",encrypted,verified,company)==0)
                db.update("INSERT INTO crm_v2_whatsapp_channels(company_id,waba_id,phone_id,encrypted_token,verified) VALUES(?,?,?,?,?)",company,waba,phone,encrypted,verified);
        }catch(DuplicateKeyException e){throw new Conflict();}
    }
    @Override public void markVerified(String company,String phone){db.update("UPDATE crm_v2_whatsapp_channels SET verified=TRUE WHERE company_id=? AND phone_id=?",company,phone);}
    @Override public void markSubscribed(String company){db.update("UPDATE crm_v2_whatsapp_channels SET subscribed=TRUE WHERE company_id=?",company);}
    @Override public void setExpiry(String company,long expiry){db.update("UPDATE crm_v2_whatsapp_channels SET expires_at=? WHERE company_id=?",expiry,company);}
    @Override public void setIdentity(String company,String phone,String name){db.update("UPDATE crm_v2_whatsapp_channels SET display_phone=?,verified_name=? WHERE company_id=?",phone,name,company);}
}


