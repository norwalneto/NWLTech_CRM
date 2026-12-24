package nwltech.crm.backendjava;

import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.shared.web.CrmSecurityFilter;
import nwltech.crm.backendjava.modules.whatsapp.application.ConversationService;
import nwltech.crm.backendjava.modules.leads.application.LeadService;
import nwltech.crm.backendjava.modules.tasks.application.TaskService;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={
 "spring.datasource.url=jdbc:h2:mem:crm_webhook_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
 "crm.master.email=","crm.master.password=","crm.whatsapp.app-secret=segredo-sintetico-de-teste",
 "crm.whatsapp.verify-token=verificacao-sintetica-de-teste","crm.whatsapp.enabled=false","crm.ai.core-enabled=false"
})
@ActiveProfiles("dev")
class WebhookMigrationTests{
    @Autowired WebApplicationContext context;
    @Autowired CrmSecurityFilter filter;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate db;
    @Autowired ConversationService chats;
    @Autowired LeadService leads;
    @Autowired TaskService tasks;
    MockMvc mvc;
    private String signature(String raw)throws Exception{
        Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec("segredo-sintetico-de-teste".getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        return "sha256="+HexFormat.of().formatHex(m.doFinal(raw.getBytes(StandardCharsets.UTF_8)));
    }
    private void deliver(String body)throws Exception{
        mvc.perform(post("/api/webhooks/whatsapp/empresas").header("X-Hub-Signature-256",signature(body)).contentType(MediaType.APPLICATION_JSON).content(body.getBytes(StandardCharsets.UTF_8))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("recebido"));
    }
    private String event(String waba,String phone,String messageId,boolean echo){
        String field=echo?"smb_message_echoes":"messages",messages=echo?"message_echoes":"messages",direction=echo?"to":"from";
        return "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\""+waba+"\",\"changes\":[{\"field\":\""+field+"\",\"value\":{\"metadata\":{\"phone_number_id\":\""+phone+"\"},\""+messages+"\":[{\"id\":\""+messageId+"\",\""+direction+"\":\"5581999999999\",\"type\":\"text\",\"text\":{\"body\":\"Mensagem fictícia\"}}]}}]}]}";
    }
    @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).addFilters(filter).build();}
    @Test void signedWebhookDeduplicatesAndIsolates()throws Exception{
        Account a=auth.createAccount(UUID.randomUUID()+"@example.invalid","senha-ficticia-segura!","owner","Empresa A fictícia");
        Account b=auth.createAccount(UUID.randomUUID()+"@example.invalid","senha-ficticia-segura!","owner","Empresa B fictícia");
        db.update("INSERT INTO crm_v2_whatsapp_channels(company_id,waba_id,phone_id,encrypted_token,verified) VALUES(?,?,?,?,FALSE)",a.companyId(),"111111","222222","");
        String msg=event("111111","222222","wamid.synthetic-one",false);
        mvc.perform(post("/api/webhook/whatsapp").contentType(MediaType.APPLICATION_JSON).content(msg)).andExpect(status().isForbidden());
        deliver(event("333333","222222","wamid.wrong-account",false));
        deliver(msg);deliver(msg);
        assertEquals(1,leads.list(a.companyId(),null,null,null,false).size());
        assertTrue(leads.list(b.companyId(),null,null,null,false).isEmpty());
        var conv=chats.list(a.companyId(),"ativas",false);
        assertEquals(1,conv.size());String id=Objects.toString(conv.getFirst().get("id"));
        assertEquals(1,chats.messages(a.companyId(),id).size());assertEquals(1,tasks.list(a.companyId()).size());
        chats.archive(a.companyId(),id,true,"Teste");
        assertTrue(chats.list(a.companyId(),"ativas",true).isEmpty());
        deliver(event("111111","222222","wamid.synthetic-two",false));
        assertEquals(1,chats.list(a.companyId(),"ativas",true).size());
        deliver(event("111111","222222","wamid.echo",true));deliver(event("111111","222222","wamid.echo",true));
        assertEquals(3,chats.messages(a.companyId(),id).size());
        assertEquals(true,chats.detail(a.companyId(),id).get("ia_pausada"));
        assertEquals(1,tasks.list(a.companyId()).size());
        assertTrue(chats.list(b.companyId(),"todas",true).isEmpty());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM crm_v2_ai_jobs",Integer.class));
    }
    @Test void legacyCompanyWebhookRejectsAlteredBodyAndReviewIsClosed()throws Exception{
        String original=event("111111","222222","wamid.test-tamper",false);
        mvc.perform(post("/api/webhooks/whatsapp/empresas").header("X-Hub-Signature-256",signature(original)).contentType(MediaType.APPLICATION_JSON).content(original+" ")).andExpect(status().isForbidden());
        mvc.perform(post("/api/webhooks/whatsapp/empresas").contentType(MediaType.APPLICATION_JSON).content(original)).andExpect(status().isForbidden());
        mvc.perform(post("/revisao/webhook").header("X-Hub-Signature-256",signature(original)).contentType(MediaType.APPLICATION_JSON).content(original)).andExpect(status().isNotFound());
    }
    @Test void challengeVerification()throws Exception{
        for(String route:List.of("/api/webhooks/whatsapp/empresas","/api/webhook/whatsapp/empresas","/api/webhook/whatsapp","/webhook")){
            mvc.perform(get(route).param("hub.mode","subscribe").param("hub.verify_token","verificacao-sintetica-de-teste").param("hub.challenge","12345")).andExpect(status().isOk()).andExpect(content().string("12345"));
        }
        mvc.perform(get("/api/webhooks/whatsapp/empresas").param("hub.mode","subscribe").param("hub.verify_token","verificacao-sintetica-de-teste").param("hub.challenge","")).andExpect(status().isForbidden());
        mvc.perform(get("/revisao/webhook").param("hub.mode","subscribe").param("hub.verify_token","verificacao-sintetica-de-teste").param("hub.challenge","12345")).andExpect(status().isNotFound());
        mvc.perform(get("/api/webhook/whatsapp").param("hub.mode","subscribe").param("hub.verify_token","errado").param("hub.challenge","123")).andExpect(status().isForbidden());
    }
}




