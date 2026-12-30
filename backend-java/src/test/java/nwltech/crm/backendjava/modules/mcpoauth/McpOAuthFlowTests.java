package nwltech.crm.backendjava.modules.mcpoauth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.mcpoauth.application.McpOAuthService;
import nwltech.crm.backendjava.modules.mcpoauth.domain.OAuthRules;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.junit.jupiter.api.*;
import jakarta.servlet.http.Cookie;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import nwltech.crm.backendjava.shared.web.CrmSecurityFilter;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:mcp_oauth_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","crm.master.email=","crm.master.password=","crm.mcp.oauth.enabled=true","crm.mcp.oauth.issuer=https://mcp.example.invalid"})
@ActiveProfiles("dev")
class McpOAuthFlowTests {
    @Autowired McpOAuthService service;
    @Autowired AuthService auth;
    @Autowired WebApplicationContext context;
    @Autowired CrmSecurityFilter filter;
    private static final String REDIRECT="https://client.example.invalid/callback",RESOURCE="https://mcp.example.invalid/mcp";
    private static final String VERIFIER="abcde12345abcde12345abcde12345abcde12345ABCDE12345";
    private Account account(String role){return auth.createAccount(UUID.randomUUID()+"@example.invalid","password-fictitious-123!",role,"Empresa fictícia");}
    private static String challenge()throws Exception{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(VERIFIER.getBytes(StandardCharsets.US_ASCII)));}
    private String register(Account a){return (String)service.register(a,Map.of("label","Assistente fictício","provider","claude","redirectUri",REDIRECT,"scopes","status:read profile:read")).get("clientId");}
    private Map<String,String> request(String id)throws Exception{return new HashMap<>(Map.of("client_id",id,"response_type","code","redirect_uri",REDIRECT,"scope","status:read","state","state-test-1","code_challenge",challenge(),"code_challenge_method","S256","resource",RESOURCE,"decision","allow"));}
    private static String extract(String redirect){return java.net.URI.create(redirect).getRawQuery().split("&")[0].substring(5);}
    private Map<String,String> exchange(String client,String code){return new HashMap<>(Map.of("client_id",client,"grant_type","authorization_code","redirect_uri",REDIRECT,"code",code,"code_verifier",VERIFIER,"resource",RESOURCE));}
    @Test void codePkceTenantScopeRotationAndRevocation()throws Exception{
        Account a=account("owner"),b=account("owner"),r=account("reviewer");String id=register(a);
        assertThrows(CrmException.class,()->service.preview(b,request(id)));
        assertThrows(CrmException.class,()->service.list(r));
        assertThrows(CrmException.class,()->service.revoke(b,id));
        var p=request(id); p.put("redirect_uri","https://other.example.invalid/callback");assertThrows(CrmException.class,()->service.preview(a,p));p.put("redirect_uri",REDIRECT);
        p.put("resource","https://other.example.invalid/mcp");assertThrows(CrmException.class,()->service.preview(a,p));p.put("resource",RESOURCE);
        p.put("scope","conversation:read");assertThrows(CrmException.class,()->service.preview(a,p));p.put("scope","status:read");
        assertEquals("status:read",service.preview(a,p).get("scopes"));
        String code=extract(service.consent(a,p).get("redirect"));var exchange=exchange(id,code);exchange.put("code_verifier","X".repeat(43));assertThrows(CrmException.class,()->service.token(exchange));exchange.put("code_verifier",VERIFIER);
        var token=service.token(exchange);String current=(String)token.get("access_token"),refresh=(String)token.get("refresh_token");
        assertThrows(CrmException.class,()->service.token(exchange));
        assertNotNull(service.resourceAccess("Bearer "+current,"status"));
        assertThrows(CrmException.class,()->service.resourceAccess("Bearer "+current,"contexto_empresa"));
        assertThrows(CrmException.class,()->service.resourceAccess("Bearer "+current,"historico"));
        var refreshed=service.token(Map.of("client_id",id,"grant_type","refresh_token","refresh_token",refresh,"resource",RESOURCE));
        assertThrows(CrmException.class,()->service.token(Map.of("client_id",id,"grant_type","refresh_token","refresh_token",refresh,"resource",RESOURCE)));
        assertThrows(CrmException.class,()->service.resourceAccess("Bearer "+current,"status"));
        String next=(String)refreshed.get("access_token");assertNotNull(service.resourceAccess("Bearer "+next,"status"));
        service.revoke(a,id);assertThrows(CrmException.class,()->service.resourceAccess("Bearer "+next,"status"));
    }
    @Test void denialNoGrantAndInputValidation()throws Exception{
        Account a=account("owner");var p=request(register(a));p.put("decision","deny");assertTrue(service.consent(a,p).get("redirect").contains("error=access_denied"));
        assertThrows(CrmException.class,()->OAuthRules.redirect("http://client.example.invalid/callback"));
        assertEquals("http://localhost:7777/oauth/callback",OAuthRules.redirect("http://localhost:7777/oauth/callback"));
        assertThrows(CrmException.class,()->OAuthRules.redirect("https://user:secret@client.example.invalid/"));
        assertThrows(CrmException.class,()->OAuthRules.scopes("conversation:read"));
        assertTrue(OAuthRules.pkce(VERIFIER,challenge()));
        assertFalse(OAuthRules.pkce("x".repeat(43),challenge()));
    }
    @Test void controllerRequiresOwnerAndCsrfAndProtectsExternalAccess()throws Exception{
        MockMvc mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).addFilters(filter).build();
        Account a=account("owner");Cookie cookie=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\""+a.email()+"\",\"senha\":\"password-fictitious-123!\"}")).andExpect(status().isOk()).andReturn().getResponse().getCookie(AuthService.COOKIE);
        assertNotNull(cookie);String payload="{\"label\":\"MCP Teste\",\"provider\":\"claude\",\"redirectUri\":\"https://client.example.invalid/callback\",\"scopes\":\"status:read\"}";
        mvc.perform(get("/api/mcp/clients")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/mcp/clients").cookie(cookie).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isForbidden());
        mvc.perform(post("/api/mcp/clients").cookie(cookie).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk()).andExpect(jsonPath("$.clientId").isString());
        mvc.perform(get("/api/mcp/clients").cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$.clients.length()").value(1));
        mvc.perform(post("/api/mcp/oauth/resource").contentType(MediaType.APPLICATION_JSON).content("{\"operation\":\"status\"}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/mcp/oauth/token").contentType(MediaType.APPLICATION_FORM_URLENCODED).param("resource",RESOURCE).param("client_id","wrong").param("grant_type","authorization_code")).andExpect(status().isBadRequest());
    }
    @Test void expandedScopesDispatchOnlyOperationsForThisConsent()throws Exception{
        Account a=account("owner"),b=account("owner");
        String all="status:read profile:read crm:read crm:write whatsapp:read whatsapp:write";
        String id=(String)service.register(a,Map.of("label","Grok fictício","provider","grok","redirectUri",REDIRECT,"scopes",all)).get("clientId");
        Map<String,String> p=request(id);p.put("scope",all);
        assertThrows(CrmException.class,()->service.preview(b,p));
        String code=extract(service.consent(a,p).get("redirect"));
        Map<String,Object> grant=service.token(exchange(id,code));
        String bearer="Bearer "+grant.get("access_token");
        assertNotNull(service.resourceAccess(bearer,"painel_crm",Map.of()));
        assertNotNull(service.resourceAccess(bearer,"wa_status",Map.of()));
        assertThrows(CrmException.class,()->service.resourceAccess(bearer,"mover_lead",Map.of("empresa_id",b.companyId(),"id",UUID.randomUUID().toString(),"status_kanban","NOVO")));
        assertThrows(CrmException.class,()->service.resourceAccess(bearer,"wa_responder",Map.of("telefone","123","mensagem","Teste")));
        assertThrows(CrmException.class,()->service.resourceAccess(bearer,"listar_credenciais",Map.of()));
        service.revoke(a,id);assertThrows(CrmException.class,()->service.resourceAccess(bearer,"painel_crm"));
    }
    @Test void searchOnlyMasterRequiresFreshConsentAndExistingClientId() throws Exception {
        Account master=account("master"),owner=account("owner");String id=register(master);
        assertThrows(CrmException.class,()->service.allowSearch(owner,id));
        assertThrows(CrmException.class,()->service.register(owner,Map.of("label","Busca","provider","grok","redirectUri",REDIRECT,"scopes","buscador:execute")));
        String code=extract(service.consent(master,request(id)).get("redirect"));
        var grant=service.token(exchange(id,code));String bearer="Bearer "+grant.get("access_token");
        assertThrows(CrmException.class,()->service.resourceAccess(bearer,"buscador_status"));
        service.allowSearch(master,id);
        assertThrows(CrmException.class,()->service.resourceAccess(bearer,"buscador_status"));
        var p=request(id);p.put("scope","status:read buscador:execute");
        assertThrows(CrmException.class,()->service.preview(owner,p));
        String newCode=extract(service.consent(master,p).get("redirect"));
        String newBearer="Bearer "+service.token(exchange(id,newCode)).get("access_token");
        assertNotNull(service.resourceAccess(newBearer,"buscador_status"));
        assertThrows(CrmException.class,()->service.resourceAccess(newBearer,"buscador_executar",Map.of()));
        // No paid provider call: test environment deliberately disables search.
        assertThrows(CrmException.class,()->service.resourceAccess(newBearer,"buscador_executar",Map.of("confirmar_custo",true)));
        service.revoke(master,id);
        assertThrows(CrmException.class,()->service.resourceAccess(newBearer,"buscador_status"));
    }
}
