package nwltech.crm.backendjava.modules.companies.infrastructure;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import nwltech.crm.backendjava.modules.companies.domain.InvitationRepository;
@Repository
@Profile({"dev","prod"})
public class JdbcInvitationRepository implements InvitationRepository{
    private final JdbcTemplate db;
    public JdbcInvitationRepository(JdbcTemplate db){this.db=db;}
    @Override public void replace(String issuer,String email,String hash,long expires,long now){
        db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,issuer);
        db.update("DELETE FROM crm_v2_invites WHERE expires_at<=? OR email=?",now,email);
        db.update("INSERT INTO crm_v2_invites(email,token_hash,expires_at) VALUES(?,?,?)",email,hash,expires);
    }
    @Override public Optional<String> findValid(String hash,long now){return db.queryForList("SELECT email FROM crm_v2_invites WHERE token_hash=? AND expires_at>?",String.class,hash,now).stream().findFirst();}
    @Override public boolean consume(String hash,long now){return db.update("DELETE FROM crm_v2_invites WHERE token_hash=? AND expires_at>?",hash,now)==1;}
}

