package nwltech.crm.backendjava;

import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.shared.web.CrmSecurityFilter;
import nwltech.crm.backendjava.modules.leads.application.LeadService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.http.MediaType;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import java.util.Map;
import java.util.Arrays;
import java.time.Instant;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import nwltech.crm.backendjava.modules.whatsapp.application.ConversationService;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:crm_v2_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","crm.master.email=","crm.master.password="})
@ActiveProfiles("dev")
class CoreMigrationTests {
    @Autowired WebApplicationContext context;
    @Autowired CrmSecurityFilter filter;
    @Autowired AuthService auth;
    @Autowired LeadService leads;
    @Autowired ConversationService chats;
    @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).addFilters(filter).build();}
    MockMvc mvc;
    private static final String PASSWORD="senha-ficticia-de-teste!";
    private Account account(String role){return auth.createAccount(UUID.randomUUID()+"@example.invalid",PASSWORD,role,"Empresa fictícia");}
    private Cookie login(Account a)throws Exception{
        var result=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
          .content("{\"email\":\""+a.email()+"\",\"senha\":\""+PASSWORD+"\"}"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.pode_buscar").value(a.master())).andReturn();
        Cookie cookie=result.getResponse().getCookie(AuthService.COOKIE);
        assertNotNull(cookie);assertTrue(cookie.isHttpOnly());return cookie;
    }
    @Test void isolationAndPersistence()throws Exception{
        Account a=account("owner"),b=account("owner");
        Cookie ca=login(a),cb=login(b);
        mvc.perform(get("/api/leads")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/leads").cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\"Lead fictício\",\"telefone\":\"81900000000\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.resumo.inseridos").value(1));
        String id=(String)leads.list(a.companyId(),null,null,null,false).getFirst().get("id");
        mvc.perform(get("/api/leads").cookie(cb)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/leads/"+id).cookie(ca)).andExpect(status().isOk()).andExpect(jsonPath("$.lead.id").value(id));
        mvc.perform(get("/api/leads/"+id).cookie(cb)).andExpect(status().isNotFound());
        mvc.perform(patch("/api/leads/"+id).cookie(cb).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"status_kanban\":\"FECHADO\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/leads").cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\"Duplicado\",\"telefone\":\"+55 (81) 90000-0000\"}")).andExpect(status().isConflict());
        mvc.perform(patch("/api/leads/"+id).cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"status_kanban\":\"CONTATO\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.lead.status_kanban").value("CONTATO"));
        mvc.perform(get("/api/painel").cookie(ca)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.etapas.CONTATO").value(1));
        mvc.perform(delete("/api/leads/"+id).cookie(cb).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post("/api/auth/sair").cookie(ca).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/sessao").cookie(ca)).andExpect(status().isUnauthorized());
    }
    @Test void outboundConversationLinksOnlyAnExistingTenantCustomer() throws Exception {
        Account a=account("owner"),b=account("owner");
        Cookie ca=login(a),cb=login(b);
        String phone="5581999990001",otherPhone="5581999990002";
        String ownLead=leads.add(a.companyId(),Map.of("nome","Cliente A", "telefone",phone));
        String samePhoneOtherTenant=leads.add(b.companyId(),Map.of("nome","Cliente B", "telefone",phone));
        leads.add(b.companyId(),Map.of("nome","Apenas B", "telefone",otherPhone));
        long now=Instant.now().getEpochSecond();
        String linked=chats.record(a.companyId(),"+55 (81) 99999-0001","","Cliente A","wamid.fake.outbound-a","sent","template","Mensagem fictícia",now,"",false);
        String unmatched=chats.record(a.companyId(),otherPhone,"","Outro contato","wamid.fake.outbound-b","sent","template","Mensagem fictícia",now,"",false);
        assertEquals(ownLead,chats.detail(a.companyId(),linked).get("lead_id"));
        assertNotEquals(samePhoneOtherTenant,chats.detail(a.companyId(),linked).get("lead_id"));
        assertNull(chats.detail(a.companyId(),unmatched).get("lead_id"));
        assertEquals("NOVO",leads.get(a.companyId(),ownLead).get("status_kanban"));
        assertEquals(1,leads.list(a.companyId(),null,null,null,false).size());
        assertEquals(2,leads.list(b.companyId(),null,null,null,false).size());
        mvc.perform(get("/api/whatsapp/conversas/"+linked).cookie(ca)).andExpect(status().isOk()).andExpect(jsonPath("$.conversa.lead_id").value(ownLead));
        mvc.perform(get("/api/whatsapp/conversas/"+linked).cookie(cb)).andExpect(status().isNotFound());
        mvc.perform(get("/api/leads/"+ownLead).cookie(cb)).andExpect(status().isNotFound());
    }
    @Test void companyProfileLogoAndPermissionsStayTenantScoped() throws Exception {
        Account a=account("owner"),b=account("owner"),reviewer=account("reviewer"),master=account("master");
        Cookie ca=login(a),cb=login(b),cr=login(reviewer),cm=login(master);
        mvc.perform(get("/api/empresa")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/empresa").cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"nome\":\"Loja A\",\"descricao\":\"Serviços A\",\"website\":\"https://example.invalid\",\"cidade\":\"Recife\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nome").value("Loja A"));
        mvc.perform(get("/api/empresa").cookie(cb)).andExpect(status().isOk()).andExpect(jsonPath("$.nome").value("Empresa fictícia"));
        mvc.perform(put("/api/empresa").cookie(cr).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\"Bloquear\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(put("/api/empresa").cookie(cm).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\"NWL Master\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nome").value("NWL Master"));
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",buffer));
        byte[] logo=buffer.toByteArray();
        mvc.perform(post("/api/empresa/logo").cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_OCTET_STREAM).header("X-CRM-Logo-Mime","image/png").content(logo))
            .andExpect(status().isOk()).andExpect(jsonPath("$.tem_logo").value(true));
        mvc.perform(get("/api/empresa/logo").cookie(ca)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG)).andExpect(content().bytes(logo));
        mvc.perform(get("/api/empresa/logo").cookie(cb)).andExpect(status().isNotFound());
        mvc.perform(get("/api/empresa").cookie(cb)).andExpect(status().isOk()).andExpect(jsonPath("$.tem_logo").value(false));
        mvc.perform(post("/api/empresa/logo").cookie(cr).with(csrf()).contentType(MediaType.APPLICATION_OCTET_STREAM).header("X-CRM-Logo-Mime","image/png").content(logo))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/empresa/logo").cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_OCTET_STREAM).header("X-CRM-Logo-Mime","image/png").content(Arrays.copyOf(logo,33)))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/empresa/logo").cookie(ca)).andExpect(status().isOk()).andExpect(content().bytes(logo));
        mvc.perform(delete("/api/empresa/logo").cookie(ca).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.tem_logo").value(false));
        mvc.perform(get("/api/empresa/logo").cookie(ca)).andExpect(status().isNotFound());
    }
    @Test void deniesCrossSiteMutations()throws Exception {
        Account a=account("owner"); Cookie c=login(a);
        mvc.perform(post("/api/leads").cookie(c).with(csrf()).header("Origin","https://unrelated.invalid")
          .contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\"Não inserir\"}")).andExpect(status().isForbidden());
        assertTrue(leads.list(a.companyId(),null,null,null,false).isEmpty());
    }
}




