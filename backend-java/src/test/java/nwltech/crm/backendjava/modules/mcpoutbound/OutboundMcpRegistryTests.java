package nwltech.crm.backendjava.modules.mcpoutbound;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.mcpoutbound.application.OutboundMcpRegistry;
import nwltech.crm.backendjava.modules.mcpoutbound.domain.OutboundMcpRegistration;
import nwltech.crm.backendjava.shared.web.CrmSecurityFilter;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.http.MediaType;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:mcp_outbound_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","crm.master.email=","crm.master.password="})
@ActiveProfiles("dev")
class OutboundMcpRegistryTests {
    private static final String PATH="/api/empresa/mcp-externos", PASSWORD="senha-ficticia-de-teste!";
    @Autowired WebApplicationContext context;
    @Autowired CrmSecurityFilter filter;
    @Autowired AuthService auth;
    @Autowired OutboundMcpRegistry registry;
    private MockMvc mvc;
    @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).addFilters(filter).build();}
    private Account account(String role){return auth.createAccount(UUID.randomUUID()+"@example.invalid",PASSWORD,role,"Empresa fictícia");}
    private Cookie login(Account a)throws Exception{
        Cookie c=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
          .content("{\"email\":\""+a.email()+"\",\"senha\":\""+PASSWORD+"\"}"))
          .andExpect(status().isOk()).andReturn().getResponse().getCookie(AuthService.COOKIE);
        assertNotNull(c);return c;
    }
    private static String data(String name,String endpoint){return "{\"nome\":\""+name+"\",\"url\":\""+endpoint+"\"}";}
    @Test void rejectsUnsafeRegistration() {
        assertEquals("https://mcp.example.com/mcp",OutboundMcpRegistration.validateUrl("HTTPS://MCP.Example.COM:443/mcp"));
        for(String url:new String[]{"http://mcp.example.com/mcp","https://user:pass@mcp.example.com/mcp",
            "https://mcp.example.com/mcp?token=x","https://mcp.example.com/mcp#x","https://localhost/mcp",
            "https://127.0.0.1/mcp","https://[::1]/mcp","https://mcp.internal/mcp","https://mcp.example.com:8080/mcp",
            "https://mcp.example.com//secret","https://mcp.example.com/%2fsecret"})
            assertThrows(DomainValidationException.class,()->OutboundMcpRegistration.validateUrl(url),url);
    }
    @Test void apiIsOwnerOnlyTenantIsolatedAndDoesNotEnableExecution()throws Exception{
        Account a=account("owner"),b=account("owner"),reviewer=account("reviewer");
        Cookie ca=login(a),cb=login(b),cr=login(reviewer);
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).cookie(cr)).andExpect(status().isForbidden());
        mvc.perform(post(PATH).cookie(ca).contentType(MediaType.APPLICATION_JSON).content(data("A","https://mcp.example.com/a")))
            .andExpect(status().isForbidden());
        mvc.perform(post(PATH).cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(data("A","https://mcp.example.com/a")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.execucao_habilitada").value(false)).andExpect(jsonPath("$.registros[0].selecionado").value(false));
        String id=registry.view(a.companyId()).registros().getFirst().id();
        mvc.perform(get(PATH).cookie(cb)).andExpect(status().isOk()).andExpect(jsonPath("$.registros.length()").value(0));
        mvc.perform(post(PATH+"/"+id+"/selecionar").cookie(cb).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(put(PATH+"/"+id).cookie(cb).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(data("B","https://mcp.example.com/b")))
            .andExpect(status().isNotFound());
        mvc.perform(delete(PATH+"/"+id).cookie(cb).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post(PATH).cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(data("Dup","https://mcp.example.com/a")))
            .andExpect(status().isConflict());
        mvc.perform(post(PATH).cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(data("X","https://mcp.example.com/b")))
            .andExpect(status().isOk());
        String second=registry.view(a.companyId()).registros().stream().filter(r->!r.id().equals(id)).findFirst().orElseThrow().id();
        mvc.perform(post(PATH+"/"+id+"/selecionar").cookie(ca).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.execucao_habilitada").value(false));
        mvc.perform(post(PATH+"/"+second+"/selecionar").cookie(ca).with(csrf())).andExpect(status().isOk());
        assertEquals(1,registry.view(a.companyId()).registros().stream().filter(OutboundMcpRegistration::selecionado).count());
        assertEquals(second,registry.view(a.companyId()).registros().stream().filter(OutboundMcpRegistration::selecionado).findFirst().orElseThrow().id());
        mvc.perform(put(PATH+"/"+second).cookie(ca).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(data("C","https://mcp.example.com/c")))
            .andExpect(status().isOk());
        assertFalse(registry.view(a.companyId()).registros().stream().anyMatch(OutboundMcpRegistration::selecionado));
        mvc.perform(post(PATH+"/"+id+"/selecionar").cookie(ca).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(PATH+"/selecao/limpar").cookie(ca).with(csrf())).andExpect(status().isOk());
        assertFalse(registry.view(a.companyId()).registros().stream().anyMatch(OutboundMcpRegistration::selecionado));
        mvc.perform(delete(PATH+"/"+id).cookie(ca).with(csrf())).andExpect(status().isOk());
        assertEquals(1,registry.view(a.companyId()).registros().size());
    }
}
