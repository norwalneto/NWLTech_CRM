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
        mvc.perform(patch("/api/leads/"+id).cookie(cb).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"status_kanban\":\"FECHADO\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/leads").cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\"Duplicado\",\"telefone\":\"+55 (81) 90000-0000\"}")).andExpect(status().isConflict());
        mvc.perform(patch("/api/leads/"+id).cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"status_kanban\":\"CONTATO\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.lead.status_kanban").value("CONTATO"));
        mvc.perform(get("/api/painel").cookie(ca)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.etapas.CONTATO").value(1));
        mvc.perform(delete("/api/leads/"+id).cookie(cb).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post("/api/auth/sair").cookie(ca).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/sessao").cookie(ca)).andExpect(status().isUnauthorized());
    }
    @Test void deniesCrossSiteMutations()throws Exception {
        Account a=account("owner"); Cookie c=login(a);
        mvc.perform(post("/api/leads").cookie(c).with(csrf()).header("Origin","https://unrelated.invalid")
          .contentType(MediaType.APPLICATION_JSON).content("{\"nome\":\"Não inserir\"}")).andExpect(status().isForbidden());
        assertTrue(leads.list(a.companyId(),null,null,null,false).isEmpty());
    }
}




