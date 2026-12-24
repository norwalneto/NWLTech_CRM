package nwltech.crm.backendjava.modules.identity.infrastructure;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.identity.domain.*;
@Repository
@Profile({"dev","prod"})
public class JdbcIdentityRepository implements IdentityRepository{
    private final JdbcTemplate db;
    public JdbcIdentityRepository(JdbcTemplate db){this.db=db;}
    private UserCredentials row(java.sql.ResultSet r,int n)throws java.sql.SQLException{
        return new UserCredentials(new Account(r.getString("id"),r.getString("company_id"),r.getString("email"),r.getString("role")),
            r.getString("password_hash"),r.getBoolean("active"),(Long)r.getObject("expires_at",Long.class));
    }
    @Override public boolean masterExists(){return db.queryForObject("SELECT COUNT(*) FROM crm_v2_users WHERE role='master'",Integer.class)>0;}
    @Override public Optional<UserCredentials> findByEmail(String email){return db.query("SELECT * FROM crm_v2_users WHERE email=?",this::row,email).stream().findFirst();}
    @Override public Optional<UserCredentials> findByUserId(String id){return db.query("SELECT * FROM crm_v2_users WHERE id=?",this::row,id).stream().findFirst();}
    @Override public void createCompanyAndUser(UserCredentials u,String name){
        Account a=u.account();
        try{db.update("INSERT INTO crm_v2_companies(id,name,description) VALUES(?,?,?)",a.companyId(),name,"");
            db.update("INSERT INTO crm_v2_users(id,company_id,email,password_hash,role,active,expires_at) VALUES(?,?,?,?,?,?,?)",a.id(),a.companyId(),a.email(),u.passwordHash(),a.role(),u.active(),u.expiresAt());}
        catch(DuplicateKeyException e){throw new Conflict();}
    }
    @Override public Optional<Account> findSession(String hash,long now){
        return db.query("SELECT u.id,u.company_id,u.email,u.role FROM crm_v2_sessions s JOIN crm_v2_users u ON u.id=s.user_id WHERE s.token_hash=? AND s.expires_at>? AND u.active=TRUE AND (u.expires_at IS NULL OR u.expires_at>?)",
            (r,n)->new Account(r.getString(1),r.getString(2),r.getString(3),r.getString(4)),hash,now,now).stream().findFirst();
    }
    @Override public void createSession(String hash,String uid,long expiry){db.update("INSERT INTO crm_v2_sessions(token_hash,user_id,expires_at) VALUES(?,?,?)",hash,uid,expiry);}
    @Override public void revokeSession(String hash){db.update("DELETE FROM crm_v2_sessions WHERE token_hash=?",hash);}
    @Override public void revokeExpiredSessions(long now){db.update("DELETE FROM crm_v2_sessions WHERE expires_at<=?",now);}
    @Override public void updatePassword(String uid,String passwordHash){db.update("UPDATE crm_v2_users SET password_hash=? WHERE id=?",passwordHash,uid);}
    @Override public boolean replacePassword(String uid,String oldHash,String newHash){return db.update("UPDATE crm_v2_users SET password_hash=? WHERE id=? AND password_hash=?",newHash,uid,oldHash)==1;}
    @Override public void revokeUserSessions(String uid){db.update("DELETE FROM crm_v2_sessions WHERE user_id=?",uid);}
}



