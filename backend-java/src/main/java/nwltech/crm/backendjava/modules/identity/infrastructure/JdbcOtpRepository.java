package nwltech.crm.backendjava.modules.identity.infrastructure;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.identity.domain.*;
@Repository
@Profile({"dev","prod"})
public class JdbcOtpRepository implements OtpRepository{
    private final JdbcTemplate db;
    public JdbcOtpRepository(JdbcTemplate db){this.db=db;}
    @Override public boolean issue(OtpChallenge c){
        if(db.update("UPDATE crm_v2_otp SET nonce=?,code_hash=?,password_version=?,expires_at=?,attempts=0,issued_at=? WHERE otp_key=? AND issued_at<=?",
           c.nonce(),c.codeHash(),c.passwordVersion(),c.expiresAt(),c.issuedAt(),c.key(),c.issuedAt()-60)==1)return true;
        try{db.update("INSERT INTO crm_v2_otp(otp_key,nonce,code_hash,password_version,expires_at,attempts,issued_at) VALUES(?,?,?,?,?,0,?)",c.key(),c.nonce(),c.codeHash(),c.passwordVersion(),c.expiresAt(),c.issuedAt());return true;}
        catch(DuplicateKeyException existing){return false;}
    }
    @Override public boolean incrementAttempt(String key,long now){return db.update("UPDATE crm_v2_otp SET attempts=attempts+1 WHERE otp_key=? AND expires_at>? AND attempts<5",key,now)==1;}
    @Override public Optional<OtpChallenge> findValid(String key,long now){return db.query("SELECT * FROM crm_v2_otp WHERE otp_key=? AND expires_at>?",(r,n)->new OtpChallenge(r.getString("otp_key"),r.getString("nonce"),r.getString("code_hash"),r.getString("password_version"),r.getLong("expires_at"),r.getLong("issued_at")),key,now).stream().findFirst();}
    @Override public boolean consume(String key,String nonce,long now){return db.update("DELETE FROM crm_v2_otp WHERE otp_key=? AND nonce=? AND expires_at>?",key,nonce,now)==1;}
    @Override public void remove(String key,String nonce){db.update("DELETE FROM crm_v2_otp WHERE otp_key=? AND nonce=?",key,nonce);}
}

