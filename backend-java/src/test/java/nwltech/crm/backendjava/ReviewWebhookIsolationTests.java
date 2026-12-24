package nwltech.crm.backendjava;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.modules.leads.application.LeadService;
import nwltech.crm.backendjava.shared.web.CrmSecurityFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:crm_review_webhook;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "crm.master.email=","crm.master.password=","crm.whatsapp.enabled=false",
    "crm.review.channel-enabled=true","crm.review.username=reviewer-test","crm.review.waba-id=111111",
    "crm.review.phone-id=222222","crm.review.access-token=synthetic-only-token",
    "crm.review.allowed-recipients=5581999999999",
    "crm.review.webhook-app-secret=synthetic-only-review-secret","crm.review.webhook-verify-token=synthetic-only-review-verify"
})
@ActiveProfiles("dev")
class ReviewWebhookIsolationTests {
    @Autowired AuthService auth;
    @Autowired JdbcTemplate db;
    @Autowired LeadService leads;
    @Autowired WebApplicationContext context;
    @Autowired CrmSecurityFilter filter;

    @Test void dedicatedReviewCallbackCannotWriteToMasterEvenWithMatchingNumber()throws Exception{
        var owner=auth.createAccount("owner-review-test@example.invalid","synthetic-password-123","owner","Empresa fictícia");
        var reviewer=auth.createReviewer("reviewer-test","synthetic-password-123");
        var mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).addFilters(filter).build();
        mvc.perform(get("/revisao/webhook").param("hub.mode","subscribe").param("hub.verify_token","synthetic-only-review-verify").param("hub.challenge","review-test"))
            .andExpect(status().isOk()).andExpect(content().string("review-test"));
        String body="{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"111111\",\"changes\":[{\"field\":\"messages\",\"value\":{\"metadata\":{\"phone_number_id\":\"222222\"},\"messages\":[{\"id\":\"wamid.review-synthetic\",\"from\":\"5581999999999\",\"type\":\"text\",\"text\":{\"body\":\"Teste fictício\"}}]}}]}]}";
        Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec("synthetic-only-review-secret".getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        String signature="sha256="+HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        db.update("INSERT INTO crm_v2_whatsapp_channels(company_id,waba_id,phone_id,encrypted_token,verified) VALUES(?,?,?,?,FALSE)",owner.companyId(),"111111","222222","");
        mvc.perform(post("/revisao/webhook").header("X-Hub-Signature-256",signature).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        assertEquals(0,leads.list(owner.companyId(),null,null,null,false).size());
        assertEquals(0,leads.list(reviewer.companyId(),null,null,null,false).size());
        db.update("DELETE FROM crm_v2_whatsapp_channels WHERE company_id=?",owner.companyId());
        db.update("INSERT INTO crm_v2_whatsapp_channels(company_id,waba_id,phone_id,encrypted_token,verified) VALUES(?,?,?,?,FALSE)",reviewer.companyId(),"111111","222222","");
        mvc.perform(post("/revisao/webhook").header("X-Hub-Signature-256",signature).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        assertEquals(1,leads.list(reviewer.companyId(),null,null,null,false).size());
        assertEquals(0,leads.list(owner.companyId(),null,null,null,false).size());
    }
}
