package nwltech.crm.backendjava.modules.whatsapp.infrastructure;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import nwltech.crm.backendjava.modules.whatsapp.domain.SignupAttemptRepository;
@Repository
@Profile({"dev","prod"})
public class JdbcSignupAttemptRepository implements SignupAttemptRepository{
    private final JdbcTemplate db;
    public JdbcSignupAttemptRepository(JdbcTemplate db){this.db=db;}
    @Override @Transactional public boolean create(String key,String user,String session,String phase,String selection,long now,long expires){
        db.update("DELETE FROM crm_v2_meta_attempts WHERE expires_at<=?",now);db.queryForObject("SELECT id FROM crm_v2_users WHERE id=? FOR UPDATE",String.class,user);
        if(db.queryForObject("SELECT COUNT(*) FROM crm_v2_meta_attempts WHERE user_id=?",Integer.class,user)>=12)return false;
        db.update("INSERT INTO crm_v2_meta_attempts(state_hash,user_id,session_hash,phase,selection,expires_at) VALUES(?,?,?,?,?,?)",key,user,session,phase,selection,expires);return true;
    }
    @Override @Transactional public Optional<String> consume(String key,String user,String session,String phase,long now){
        var rows=db.queryForList("SELECT selection FROM crm_v2_meta_attempts WHERE state_hash=? AND user_id=? AND session_hash=? AND phase=? AND expires_at>?",String.class,key,user,session,phase,now);
        if(rows.isEmpty()||db.update("DELETE FROM crm_v2_meta_attempts WHERE state_hash=? AND user_id=? AND session_hash=? AND phase=? AND expires_at>?",key,user,session,phase,now)!=1)return Optional.empty();
        return Optional.of(rows.getFirst());
    }
}

