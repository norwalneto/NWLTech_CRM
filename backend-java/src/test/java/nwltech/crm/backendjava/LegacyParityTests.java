package nwltech.crm.backendjava;

import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.modules.identity.domain.Account;
import nwltech.crm.backendjava.modules.intelligence.application.AiService;
import nwltech.crm.backendjava.modules.companies.application.BusinessCatalogService;
import nwltech.crm.backendjava.modules.companies.domain.BusinessCatalog;
import nwltech.crm.backendjava.modules.intelligence.domain.AiSettingsRepository;
import nwltech.crm.backendjava.modules.leads.application.LeadService;
import nwltech.crm.backendjava.modules.whatsapp.application.MetaChannelService;
import nwltech.crm.backendjava.modules.whatsapp.domain.*;
import nwltech.crm.backendjava.shared.security.SecretVault;
import nwltech.crm.backendjava.shared.web.CrmException;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={
 "spring.datasource.url=jdbc:h2:mem:parity_v2;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
 "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
 "crm.master.email=","crm.master.password=","crm.demo.signup=true","crm.whatsapp.enabled=false","crm.review.channel-enabled=false"
})
@ActiveProfiles("dev")
class LegacyParityTests {
    @Autowired WebApplicationContext context;
    @Autowired AuthService auth;
    @Autowired AiService ai;
    @Autowired BusinessCatalogService catalog;
    @Autowired AiSettingsRepository aiRepository;
    @Autowired LeadService leads;
    MockMvc mvc;
    @BeforeEach void setup(){mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();}
    @Test void usernameReviewRegistrationAndIsolation() throws Exception {
        String username="t"+UUID.randomUUID().toString().substring(0,8);
        mvc.perform(post("/revisao/api/auth/registrar").contentType(MediaType.APPLICATION_JSON)
            .content("{\"usuario\":\""+username+"\",\"senha\":\"Teste-senha-123\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.usuario").value(username));
        var login=mvc.perform(post("/revisao/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content("{\"usuario\":\""+username+"\",\"senha\":\"Teste-senha-123\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revisao").value(true)).andExpect(jsonPath("$.pode_buscar").value(false)).andReturn();
        Cookie cookie=login.getResponse().getCookie(AuthService.COOKIE);assertNotNull(cookie);
        mvc.perform(get("/revisao/api/leads").cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(post("/api/buscar").cookie(cookie).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"nicho\":\"teste\",\"cidade\":\"teste\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/whatsapp/config").cookie(cookie).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/empresa/perfil-comercial")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/empresa/perfil-comercial").cookie(cookie).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/ia/config").cookie(cookie).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isMethodNotAllowed());
    }
    @Test void materialParidadeAndSitePresence() {
        Account tenant=auth.createAccount(UUID.randomUUID()+"@example.invalid","senha-ficticia-1234","owner","Teste sintético");
        byte[] utf16="Preço do fictício: consultar equipe.".getBytes(StandardCharsets.UTF_16);
        var material=ai.upload(tenant.companyId(),"catalogo.md",utf16);assertNotNull(material.get("id"));
        assertEquals(1,ai.materials(tenant.companyId()).size());
        var duplicate=assertThrows(CrmException.class,()->ai.upload(tenant.companyId(),"CATALOGO.MD",utf16));
        assertEquals(409,duplicate.status().value());
        assertThrows(CrmException.class,()->ai.upload(tenant.companyId(),"invalido.txt",new byte[]{65,1,66}));
        String id=leads.importLead(tenant.companyId(),Map.of("nome","Empresa fictícia","place_id","place-ficticio","website","","tem_site",true));
        assertEquals(true,leads.get(tenant.companyId(),id).get("tem_site"));
        assertTrue(leads.list(tenant.companyId(),null,null,null,true).isEmpty());
    }
    @Test void structuredCommercialCatalogIsIsolatedAndDoesNotReplaceExistingMaterials(){
        Account a=auth.createAccount(UUID.randomUUID()+"@example.invalid","senha-ficticia-1234","owner","Empresa sintética A");
        Account b=auth.createAccount(UUID.randomUUID()+"@example.invalid","senha-ficticia-1234","owner","Empresa sintética B");
        assertEquals(0,catalog.get(a.companyId()).versao());
        var item=new BusinessCatalog.Item(UUID.randomUUID().toString(),"SERVICO","Serviço fictício A","Rede","Marca teste","Modelo fictício","","Descrição","","CONSULTA","","SOB_CONSULTA",true,"");
        var inactive=new BusinessCatalog.Item(UUID.randomUUID().toString(),"PRODUTO","Não expor este item","","","","","","","FIXO","10,50","INDISPONIVEL",false,"");
        var profile=new BusinessCatalog(0,"Tecnologia","Empresas","","","","","Não inventar disponibilidade",List.of(item,inactive));
        var saved=catalog.save(a.companyId(),profile);
        assertEquals(1,saved.versao());assertEquals(2,catalog.get(a.companyId()).itens().size());
        assertEquals(0,catalog.get(b.companyId()).itens().size());
        assertTrue(catalog.context(a.companyId()).contains("Serviço fictício A"));
        assertFalse(catalog.context(a.companyId()).contains("Não expor este item"));
        assertFalse(catalog.context(b.companyId()).contains("Serviço fictício A"));
        assertThrows(CrmException.class,()->catalog.save(a.companyId(),profile));
        assertEquals(0,ai.materials(a.companyId()).size());
        var document=ai.upload(a.companyId(),"material_existente.md","Conteúdo sintético".getBytes(StandardCharsets.UTF_8));
        assertEquals(1,ai.materials(a.companyId()).size());assertNotNull(document.get("id"));
        String reserved=UUID.nameUUIDFromBytes((a.companyId()+":nwl-business-catalog-v1").getBytes(StandardCharsets.UTF_8)).toString();
        assertFalse(aiRepository.removeMaterial(a.companyId(),reserved));
        assertEquals(2,catalog.get(a.companyId()).itens().size());
    }
    @Test void metaCatalogPaginationWithoutProviderCall(){
        SecretVault vault=new SecretVault(Base64.getEncoder().encodeToString(new byte[32]));
        String company="test-company",encrypted=vault.seal(company+":meta","fake-test-token");
        ChannelRepository repo=new ChannelRepository(){
            public Optional<Channel> find(String c){return Optional.of(new Channel(c,"111111","222222",encrypted,true,true,null,"",""));}
            public Optional<String> companyFor(String w,String ph){return Optional.empty();}
            public void reserve(String c,String w,String ph,String t,boolean v){}public void markVerified(String c,String ph){}public void markSubscribed(String c){}public void setExpiry(String c,long expiry){}public void setIdentity(String c,String ph,String name){}
        };
        MetaGateway fake=new MetaGateway(){
            public boolean enabled(){return true;}public String version(){return "v00.0";}public void requireEnabled(){}
            public Map<String,Object> get(String path,String token,Map<String,?> query){
                Map<String,Object> row=Map.of("id","1","name","modelo_1","language","pt_BR","status","APPROVED","components",List.of(Map.of("type","BODY","text","Texto fictício")));
                if(query.containsKey("after"))return Map.of("data",List.of(row,Map.of("id","2","name","modelo_2","language","pt_BR","status","PENDING")));
                return Map.of("data",List.of(row),"paging",Map.of("next","https://not-followed.invalid","cursors",Map.of("after","page2")));
            }
            public Map<String,Object> post(String path,String token,Map<String,?> data){throw new AssertionError("Nenhum envio esperado");}
        };
        var service=new MetaChannelService(repo,vault,fake,null,"","","","","","","");
        var catalog=service.catalog(company,false,null);assertTrue(catalog.complete());assertEquals(2,catalog.items().size());
        assertEquals("Texto fictício",catalog.items().getFirst().get("corpo"));assertEquals(1,service.catalog(company,true,null).items().size());
    }
}

