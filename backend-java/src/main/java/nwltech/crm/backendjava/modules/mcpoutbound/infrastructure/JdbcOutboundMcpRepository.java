package nwltech.crm.backendjava.modules.mcpoutbound.infrastructure;

import java.util.List;
import nwltech.crm.backendjava.modules.mcpoutbound.domain.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile({"dev","prod"})
public class JdbcOutboundMcpRepository implements OutboundMcpRepository {
    private final JdbcTemplate db;
    public JdbcOutboundMcpRepository(JdbcTemplate db) { this.db=db; }

    @Override public void lockCompany(String company) {
        db.queryForObject("SELECT id FROM crm_v2_companies WHERE id=? FOR UPDATE",String.class,company);
    }
    @Override public List<OutboundMcpRegistration> list(String company) {
        return db.query("SELECT id,name,endpoint,selected FROM crm_v2_mcp_outbound WHERE company_id=? ORDER BY created_at,id",
            (rs,n)->new OutboundMcpRegistration(rs.getString("id"),rs.getString("name"),rs.getString("endpoint"),rs.getBoolean("selected")),company);
    }
    @Override public void create(String company,OutboundMcpRegistration item) {
        db.update("INSERT INTO crm_v2_mcp_outbound(id,company_id,name,endpoint,selected) VALUES (?,?,?,?,FALSE)",item.id(),company,item.nome(),item.url());
    }
    @Override public boolean update(String company,OutboundMcpRegistration item) {
        return db.update("UPDATE crm_v2_mcp_outbound SET name=?,endpoint=? WHERE company_id=? AND id=?",item.nome(),item.url(),company,item.id())==1;
    }
    @Override public void clearSelection(String company) {
        db.update("UPDATE crm_v2_mcp_outbound SET selected=FALSE WHERE company_id=? AND selected=TRUE",company);
    }
    @Override public boolean select(String company,String id) {
        return db.update("UPDATE crm_v2_mcp_outbound SET selected=TRUE WHERE company_id=? AND id=?",company,id)==1;
    }
    @Override public boolean remove(String company,String id) {
        return db.update("DELETE FROM crm_v2_mcp_outbound WHERE company_id=? AND id=?",company,id)==1;
    }
}
