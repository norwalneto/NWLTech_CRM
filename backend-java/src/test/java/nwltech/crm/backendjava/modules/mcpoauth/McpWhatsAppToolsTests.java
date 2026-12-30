package nwltech.crm.backendjava.modules.mcpoauth;

import java.time.Instant;
import java.util.*;
import nwltech.crm.backendjava.modules.dot.application.DotAccess;
import nwltech.crm.backendjava.modules.intelligence.application.AiJobQueue;
import nwltech.crm.backendjava.modules.mcpoauth.application.McpWhatsAppReplyLedger;
import nwltech.crm.backendjava.modules.mcpoauth.application.McpWhatsAppTools;
import nwltech.crm.backendjava.modules.tasks.application.TaskService;
import nwltech.crm.backendjava.modules.whatsapp.application.*;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.junit.jupiter.api.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class McpWhatsAppToolsTests {
    static final String COMPANY="tenant-test",OTHER="tenant-other",CONVERSATION="00000000-0000-4000-8000-000000000010";
    final long NOW=Instant.now().getEpochSecond(),CUTOFF=NOW-100;
    final DotAccess dot=mock(DotAccess.class);
    final ConversationService chats=mock(ConversationService.class);
    final MetaChannelService meta=mock(MetaChannelService.class);
    final TaskService tasks=mock(TaskService.class);
    final AiJobQueue jobs=mock(AiJobQueue.class);
    final McpWhatsAppReplyLedger ledger=mock(McpWhatsAppReplyLedger.class);
    final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
    final McpWhatsAppTools service=new McpWhatsAppTools(chats,meta,tasks,jobs,dot,ledger,tx);
    Map<String,Object> msg(long id,String direction,String type,String text,long timestamp){
        Map<String,Object> m=new LinkedHashMap<>();
        m.put("id",id);m.put("direcao",direction);m.put("tipo",type);m.put("texto",text);m.put("instante",timestamp);
        m.put("status",null);m.put("meta_id","fake-meta-id");m.put("origem_anuncio","secret-referral");
        return m;
    }
    Map<String,Object> row(List<Map<String,Object>> history){
        Map<String,Object> last=history.getLast();Map<String,Object> row=new LinkedHashMap<>();
        row.put("id",CONVERSATION);row.put("nome","Contato de teste");row.put("telefone","not-returned");
        row.put("bsuid","not-returned");row.put("ultima_mensagem",last.get("texto"));row.put("lead_id",null);
        row.put("ultima_direcao",last.get("direcao"));row.put("instante",last.get("instante"));row.put("ultimo_id",last.get("id"));
        row.put("janela_24h",true);row.put("ia_pausada",false);row.put("arquivada",false);row.put("mensagens",history);return row;
    }
    Map<String,Object> row(){return row(List.of(msg(10,"received","text","Olá, gostaria de conhecer os sistemas.",NOW-10)));}
    Map<String,Object> reply(){return Map.of("conversa_id",CONVERSATION,"ultimo_id",10L,"mensagem","Olá! Qual processo precisa melhorar?");}
    @BeforeEach void configure(){
        when(meta.config(COMPANY)).thenReturn(Map.of("conectado",true,"recebimento_ativo",true,"integracao_real_habilitada",true,"access_token","DO_NOT_EXPOSE","phone_number_id","DO_NOT_EXPOSE"));
        when(chats.detail(COMPANY,CONVERSATION)).thenReturn(row());
        when(ledger.confirmedOutbound(COMPANY,CONVERSATION)).thenReturn(Set.of());
        when(tx.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    }
    void noSend(){verify(meta,never()).sendAutomatic(anyString(),anyString(),anyLong(),anyString(),anyBoolean());}
    @Test void scopesAndStrictArgs(){
        assertEquals("whatsapp:read",McpWhatsAppTools.scopeFor("wa_conversas"));
        assertEquals("whatsapp:write",McpWhatsAppTools.scopeFor("wa_responder"));
        assertNull(McpWhatsAppTools.scopeFor("wa_resume"));
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_status",Map.of("empresa_id",OTHER),CUTOFF));
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_conversas",Map.of("limite",31),CUTOFF));
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply()));
        noSend();
    }
    @Test void readUsesTenantAndAllowlistedFields(){
        var r=row();when(chats.list(COMPANY,"ativas",true)).thenReturn(Collections.nCopies(31,r));
        var result=(Map<?,?>)service.execute(COMPANY,"wa_conversas",Map.of("limite",30),CUTOFF);
        assertEquals(31,result.get("total"));assertEquals(30,((List<?>)result.get("conversas")).size());
        assertEquals(true,result.get("mais"));
        assertFalse(result.toString().contains("not-returned"));
        var hist=service.execute(COMPANY,"wa_historico",Map.of("conversa_id",CONVERSATION),CUTOFF);
        assertFalse(hist.toString().contains("fake-meta-id"));
        assertFalse(hist.toString().contains("secret-referral"));
        assertFalse(service.execute(COMPANY,"wa_status",Map.of(),CUTOFF).toString().contains("DO_NOT_EXPOSE"));
        when(chats.detail(OTHER,CONVERSATION)).thenThrow(CrmException.notFound());
        assertThrows(CrmException.class,()->service.execute(OTHER,"wa_historico",Map.of("conversa_id",CONVERSATION),CUTOFF));
        noSend();
    }
    @Test void historicalPausedStaleUnsupportedOrOtherAutomationNeverSends(){
        var before=row(List.of(msg(9,"received","text","Old",CUTOFF-1),msg(10,"received","text","Olá",NOW-1)));
        when(chats.detail(COMPANY,CONVERSATION)).thenReturn(before);
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        var paused=row();paused.put("ia_pausada",true);when(chats.detail(COMPANY,CONVERSATION)).thenReturn(paused);
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        var stale=row();stale.put("ultimo_id",11L);when(chats.detail(COMPANY,CONVERSATION)).thenReturn(stale);
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        var unsupported=row(List.of(msg(10,"received","unsupported","[unsupported]",NOW-1)));
        when(chats.detail(COMPANY,CONVERSATION)).thenReturn(unsupported);
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        var expired=row();expired.put("janela_24h",false);when(chats.detail(COMPANY,CONVERSATION)).thenReturn(expired);
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        when(chats.detail(COMPANY,CONVERSATION)).thenReturn(row());
        when(jobs.companyAutoEnabled(COMPANY)).thenReturn(true);
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        when(jobs.companyAutoEnabled(COMPANY)).thenReturn(false);when(dot.activeForCompany(COMPANY)).thenReturn(true);
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        verify(ledger,never()).reserve(anyString(),anyString(),anyLong());noSend();
    }
    @Test void managerQuotesAndPriorHumanHandledRequireOwner(){
        when(chats.detail(COMPANY,CONVERSATION)).thenReturn(row(List.of(msg(10,"received","text","Preciso gerir cartão frota do posto",NOW-10))));
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        when(chats.detail(COMPANY,CONVERSATION)).thenReturn(row(List.of(msg(10,"received","text","Quanto fica?",NOW-10))));
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        when(chats.detail(COMPANY,CONVERSATION)).thenReturn(row(List.of(msg(8,"received","text","Oi",NOW-30),msg(9,"sent","text","Olá",NOW-20),msg(10,"received","text","Mais detalhes",NOW-10))));
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        when(chats.detail(COMPANY,CONVERSATION)).thenReturn(row());
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",Map.of("conversa_id",CONVERSATION,"ultimo_id",10L,"mensagem","Faço por R$ 200"),CUTOFF));
        noSend();
    }
    @Test void confirmedReplyReservesBeforeProviderAndCommitsLedger(){
        var after=row(List.of(msg(10,"received","text","Olá",NOW-10),msg(11,"sent","text","Resposta de teste",NOW)));
        when(chats.detail(COMPANY,CONVERSATION)).thenReturn(row(),row(),after);
        Map<?,?> result=(Map<?,?>)service.execute(COMPANY,"wa_responder",reply(),CUTOFF);
        assertEquals(11L,result.get("mensagem_enviada_id"));
        var order=inOrder(ledger,meta,tx);
        order.verify(ledger).reserve(COMPANY,CONVERSATION,10L);
        order.verify(meta).sendAutomatic(COMPANY,CONVERSATION,10L,"Olá! Qual processo precisa melhorar?",false);
        order.verify(tx).commit(any());
        order.verify(ledger).confirm(COMPANY,CONVERSATION,10L,11L);
    }
    @Test void uncertainSendNeverRetriedAndNoConfirmedLedger(){
        doNothing().doThrow(CrmException.conflict("duplicate")).when(ledger).reserve(COMPANY,CONVERSATION,10L);
        doThrow(CrmException.conflict("timeout")).when(meta).sendAutomatic(anyString(),anyString(),anyLong(),anyString(),anyBoolean());
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        assertThrows(CrmException.class,()->service.execute(COMPANY,"wa_responder",reply(),CUTOFF));
        verify(meta,times(1)).sendAutomatic(anyString(),anyString(),anyLong(),anyString(),anyBoolean());
        verify(ledger,never()).confirm(anyString(),anyString(),anyLong(),anyLong());
    }
    @Test void handoffPausesAndMakesTaskWithoutMessaging(){
        var out=service.execute(COMPANY,"wa_encaminhar",Map.of("conversa_id",CONVERSATION,"ultimo_id",10L,"motivo","Revisão comercial"),CUTOFF);
        assertNotNull(out);verify(chats).pause(COMPANY,CONVERSATION,true);
        verify(tasks).add(eq(COMPANY),isNull(),eq("Atendimento precisa de revisão humana"),eq("Revisão comercial"),eq("IA"),anyString(),isNull());noSend();
    }
}
