package nwltech.crm.backendjava.modules.dot.application;

import java.util.*;
import nwltech.crm.backendjava.modules.tasks.application.TaskService;
import nwltech.crm.backendjava.modules.intelligence.application.AiJobQueue;
import nwltech.crm.backendjava.modules.whatsapp.application.ConversationService;
import nwltech.crm.backendjava.modules.whatsapp.application.MetaChannelService;
import nwltech.crm.backendjava.shared.web.CrmException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile({"dev","prod"})
public class DotAttendance {
    private final DotAccess access;
    private final ConversationService chats;
    private final MetaChannelService meta;
    private final TaskService tasks;
    private final AiJobQueue jobs;
    public DotAttendance(DotAccess access,ConversationService chats,MetaChannelService meta,TaskService tasks,AiJobQueue jobs) {
        this.access=access;this.chats=chats;this.meta=meta;this.tasks=tasks;this.jobs=jobs;
    }
    private long number(Object n){return n instanceof Number number?number.longValue():0;}
    private boolean pending(Map<String,Object> row) {
        return "received".equals(row.get("ultima_direcao"))&&!Boolean.TRUE.equals(row.get("arquivada"));
    }
    private boolean eligible(String company,Map<String,Object> row){
        return pending(row)&&Boolean.TRUE.equals(row.get("janela_24h"))&&!Boolean.TRUE.equals(row.get("ia_pausada"))
            &&access.eligibleMessage(Objects.toString(row.get("id"),""),number(row.get("ultimo_id")),number(row.get("instante")));
    }
    public Map<String,Object> toggle(String company,boolean value){
        if(value&&jobs.companyAutoEnabled(company))throw CrmException.conflict("Desative o atendimento automático pela API antes de ativar o MCP.");
        access.toggle(value);return status(company);
    }
    public Map<String,Object> status(String company){
        var cfg=meta.config(company);
        long pending=access.startAfter()==0?0:chats.list(company,"ativas",true).stream().filter(this::pending)
            .filter(row->number(row.get("instante"))>=access.startAfter()).count();
        return Map.ofEntries(Map.entry("conectado",Boolean.TRUE.equals(cfg.get("conectado"))),Map.entry("recebimento_ativo",Boolean.TRUE.equals(cfg.get("recebimento_ativo"))),
            Map.entry("mcp_configurado",access.configured()),Map.entry("mcp_ativo",access.active()),Map.entry("modo_teste",access.testMode()),
            Map.entry("api_automatica",jobs.companyAutoEnabled(company)),Map.entry("envio_dot_habilitado",access.canSend()&&!jobs.companyAutoEnabled(company)),
            Map.entry("inicio_automacao",access.startAfter()),Map.entry("pendentes_novas",pending),Map.entry("respondidas_dot",access.sent()),Map.entry("ultima_resposta",access.lastSent()));
    }
    public List<Map<String,Object>> pending(String company,int limit) {
        return chats.list(company,"ativas",true).stream().filter(this::pending).limit(Math.max(1,Math.min(limit,30))).map(row->{
            Map<String,Object> result=new LinkedHashMap<>();
            for(String key:List.of("id","nome","ultima_mensagem","ultimo_id","instante","janela_24h","ia_pausada","nao_lidas"))
                result.put(key,row.get(key));
            result.put("elegivel",eligible(company,row));
            return result;
        }).toList();
    }
    public Map<String,Object> history(String company,String conversation) {
        var row=chats.detail(company,conversation);
        var history=chats.messages(company,conversation);
        return Map.of("id",conversation,"nome",Objects.toString(row.get("nome"),""),"elegivel",eligible(company,row),
            "ultimo_id",number(row.get("ultimo_id")),"mensagens",history.subList(Math.max(0,history.size()-20),history.size()).stream().map(m->{
                Map<String,Object> keep=new LinkedHashMap<>();
                for(String key:List.of("id","direcao","tipo","texto","instante","status"))keep.put(key,m.get(key));
                return keep;
            }).toList());
    }
    public Map<String,Object> send(String company,String conversation,long expected,String message) {
        synchronized(access){
        access.requireSend();
        if(jobs.companyAutoEnabled(company))throw CrmException.conflict("Atendimento automático pela API está ativo.");
        if(expected<=0||message==null||message.isBlank()||message.length()>1500)throw CrmException.invalid("Mensagem inválida.");
        var detail=chats.detail(company,conversation);
        if(number(detail.get("ultimo_id"))!=expected||!eligible(company,detail))throw CrmException.conflict("Conversa não elegível ou já respondida.");
        if(chats.messages(company,conversation).stream().noneMatch(m->number(m.get("id"))==expected&&"text".equals(m.get("tipo"))))throw CrmException.conflict("Mensagem não textual; precisa de revisão humana.");
        var status=status(company);
        if(!Boolean.TRUE.equals(status.get("conectado"))||!Boolean.TRUE.equals(status.get("recebimento_ativo")))throw CrmException.conflict("Canal não verificado.");
        try{
            meta.sendAutomatic(company,conversation,expected,message.strip(),false);
        } catch(RuntimeException e){
            throw CrmException.conflict("Envio não confirmado. Não repita; verifique a conversa manualmente.");
        }
        access.recordSent();
        return Map.of("sucesso",true,"conversa_id",conversation,"mensagem_recebida_id",expected);
        }
    }
    @Transactional
    public Map<String,Object> resume(String company,String conversation,long expected) {
        chats.lockCompany(company);
        var detail=chats.detail(company,conversation);
        if(expected<=0||number(detail.get("ultimo_id"))!=expected)throw CrmException.conflict("A conversa mudou.");
        chats.pause(company,conversation,false);
        return Map.of("sucesso",true,"conversa_id",conversation,"ia_pausada",false);
    }
    @Transactional
    public Map<String,Object> handoff(String company,String conversation,long expected,String reason) {
        if(expected<=0||reason==null||reason.isBlank()||reason.length()>600)throw CrmException.invalid("Informe o motivo.");
        chats.lockCompany(company);
        var detail=chats.detail(company,conversation);
        if(number(detail.get("ultimo_id"))!=expected)throw CrmException.conflict("A conversa mudou.");
        chats.pause(company,conversation,true);
        tasks.add(company,(String)detail.get("lead_id"),"Atendimento precisa de revisão humana",reason,"IA","dot:"+conversation+":"+expected,null);
        return Map.of("sucesso",true,"conversa_id",conversation,"ia_pausada",true);
    }
}
