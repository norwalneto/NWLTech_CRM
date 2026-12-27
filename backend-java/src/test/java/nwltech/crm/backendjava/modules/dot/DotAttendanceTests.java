package nwltech.crm.backendjava.modules.dot;

import java.util.*;
import nwltech.crm.backendjava.modules.dot.application.*;
import nwltech.crm.backendjava.modules.tasks.application.TaskService;
import nwltech.crm.backendjava.modules.intelligence.application.AiJobQueue;
import nwltech.crm.backendjava.modules.whatsapp.application.*;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DotAttendanceTests {
    final DotAccess access=mock(DotAccess.class);
    final ConversationService chats=mock(ConversationService.class);
    final MetaChannelService meta=mock(MetaChannelService.class);
    final TaskService tasks=mock(TaskService.class);
    final AiJobQueue jobs=mock(AiJobQueue.class);
    final DotAttendance service=new DotAttendance(access,chats,meta,tasks,jobs);
    Map<String,Object> row(boolean paused,long id){
        return Map.of("id","conv","ultima_direcao","received","janela_24h",true,"ia_pausada",paused,"instante",200L,"ultimo_id",id,"arquivada",false);
    }
    void configure(){
        when(access.startAfter()).thenReturn(100L);
        when(access.eligibleMessage("conv",10,200)).thenReturn(true);
        when(meta.config("c")).thenReturn(Map.of("conectado",true,"recebimento_ativo",true));
        when(chats.detail("c","conv")).thenReturn(row(false,10));
        when(chats.list("c","ativas",true)).thenReturn(List.of(row(false,10)));
        when(chats.messages("c","conv")).thenReturn(List.of(Map.of("id",10L,"tipo","text")));
    }
    @Test void outdatedOrPausedNeverSends(){
        configure();
        assertThrows(CrmException.class,()->service.send("c","conv",9,"Oi"));
        when(chats.detail("c","conv")).thenReturn(row(true,10));
        assertThrows(CrmException.class,()->service.send("c","conv",10,"Oi"));
        verify(meta,never()).sendAutomatic(anyString(),anyString(),anyLong(),anyString(),anyBoolean());
    }
    @Test void successfulSendDelegatesOnlyForEligibleText(){
        configure();
        assertEquals(true,service.send("c","conv",10,"Oi").get("sucesso"));
        verify(meta).sendAutomatic("c","conv",10,"Oi",false);
    }
    @Test void nativeApiAutomaticModePreventsDotSend(){
        configure();when(jobs.companyAutoEnabled("c")).thenReturn(true);
        assertThrows(CrmException.class,()->service.send("c","conv",10,"Oi"));
        verify(meta,never()).sendAutomatic(anyString(),anyString(),anyLong(),anyString(),anyBoolean());
    }
    @Test void uncertainTransmissionRequiresHumanReviewAndDoesNotRetry(){
        configure();
        doThrow(CrmException.conflict("uncertain")).when(meta).sendAutomatic("c","conv",10,"Oi",false);
        assertThrows(CrmException.class,()->service.send("c","conv",10,"Oi"));
        verify(meta,times(1)).sendAutomatic("c","conv",10,"Oi",false);
    }
}
