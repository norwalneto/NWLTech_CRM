package nwltech.crm.backendjava.modules.mcpoauth;

import java.util.Set;
import nwltech.crm.backendjava.modules.mcpoauth.application.McpWhatsAppReplyLedger;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

class McpWhatsAppReplyLedgerTests {
    @Test void durableReservationAndConfirmationAreTenantBound()throws Exception{
        var ds=new DriverManagerDataSource("jdbc:h2:mem:wa_ledger_test;MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
        JdbcTemplate jdbc=new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE crm_v2_companies(id VARCHAR(36) PRIMARY KEY)");
        jdbc.execute("CREATE TABLE crm_v2_conversations(id VARCHAR(36) PRIMARY KEY, company_id VARCHAR(36) NOT NULL)");
        jdbc.update("INSERT INTO crm_v2_companies(id) VALUES(?),(?)","test-a","test-b");
        jdbc.update("INSERT INTO crm_v2_conversations(id,company_id) VALUES(?,?),(?,?)","conv-a","test-a","conv-b","test-b");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V10__mcp_whatsapp_reply_attempts.sql")).execute(ds);
        var ledger=new McpWhatsAppReplyLedger(jdbc);
        ledger.reserve("test-a","conv-a",100);
        assertTrue(ledger.confirmedOutbound("test-a","conv-a").isEmpty());
        assertThrows(CrmException.class,()->ledger.reserve("test-a","conv-a",100));
        ledger.reserve("test-b","conv-b",100);
        ledger.confirm("test-a","conv-a",100,101);
        assertEquals(Set.of(101L),ledger.confirmedOutbound("test-a","conv-a"));
        assertTrue(ledger.confirmedOutbound("test-b","conv-b").isEmpty());
        ledger.confirm("test-b","conv-b",100,102);
        assertEquals(Set.of(102L),ledger.confirmedOutbound("test-b","conv-b"));
        assertTrue(ledger.confirmedOutbound("test-b","conv-a").isEmpty());
        // Reservation and confirmation use independent Spring transactions,
        // so subsequent send rollback never erases a committed attempt.
        assertEquals(Propagation.REQUIRES_NEW,McpWhatsAppReplyLedger.class.getMethod("reserve",String.class,String.class,long.class).getAnnotation(Transactional.class).propagation());
        assertEquals(Propagation.REQUIRES_NEW,McpWhatsAppReplyLedger.class.getMethod("confirm",String.class,String.class,long.class,long.class).getAnnotation(Transactional.class).propagation());
    }
}
