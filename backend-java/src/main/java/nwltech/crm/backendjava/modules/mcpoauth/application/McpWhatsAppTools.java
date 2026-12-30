package nwltech.crm.backendjava.modules.mcpoauth.application;

import java.text.Normalizer;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import nwltech.crm.backendjava.modules.dot.application.DotAccess;
import nwltech.crm.backendjava.modules.intelligence.application.AiJobQueue;
import nwltech.crm.backendjava.modules.tasks.application.TaskService;
import nwltech.crm.backendjava.modules.whatsapp.application.ConversationService;
import nwltech.crm.backendjava.modules.whatsapp.application.MetaChannelService;
import nwltech.crm.backendjava.shared.web.CrmException;

/**
 * OAuth-protected WhatsApp business tools. The dispatcher supplies company and
 * original consent timestamp after authenticating an owner/master's grant.
 * No caller-selected tenant, channel IDs, phone destination or credentials.
 */
@Service
@Profile({"dev","prod"})
public class McpWhatsAppTools {
    private final ConversationService chats;
    private final MetaChannelService meta;
    private final TaskService tasks;
    private final AiJobQueue jobs;
    private final DotAccess dot;
    private final McpWhatsAppReplyLedger ledger;
    private final TransactionTemplate tx;

    public McpWhatsAppTools(ConversationService chats,MetaChannelService meta,TaskService tasks,AiJobQueue jobs,
                            DotAccess dot,McpWhatsAppReplyLedger ledger,PlatformTransactionManager manager){
        this.chats=chats;this.meta=meta;this.tasks=tasks;this.jobs=jobs;this.dot=dot;this.ledger=ledger;
        this.tx=new TransactionTemplate(manager);
    }
    public static String scopeFor(String operation){
        if(operation==null)return null;
        return switch(operation){
            case "wa_status","wa_conversas","wa_historico" -> "whatsapp:read";
            case "wa_responder","wa_encaminhar" -> "whatsapp:write";
            default -> null;
        };
    }
    public Object execute(String company,String operation,Map<String,Object> args){
        return execute(company,operation,args,0L);
    }
    public Object execute(String company,String operation,Map<String,Object> args,long cutoffEpoch){
        if(company==null||company.isBlank()||scopeFor(operation)==null||args==null)throw CrmException.invalid("Operação WhatsApp inválida.");
        return switch(operation){
            case "wa_status" -> {validateKeys(args,Set.of(),Set.of());yield status(company);}
            case "wa_conversas" -> {
                validateKeys(args,Set.of("filtro","limite","offset"),Set.of());
                String filter=text(args,"filtro",30,"ativas");
                if(!Set.of("ativas","arquivadas","todas","pendentes").contains(filter))throw CrmException.invalid("Filtro inválido.");
                yield list(company,filter,integer(args,"limite",1,30,20),integer(args,"offset",0,100000,0));
            }
            case "wa_historico" -> {
                validateKeys(args,Set.of("conversa_id","limite","offset"),Set.of("conversa_id"));
                yield history(company,conversationId(args),integer(args,"limite",1,30,20),integer(args,"offset",0,100000,0));
            }
            case "wa_responder" -> {
                validateKeys(args,Set.of("conversa_id","ultimo_id","mensagem"),Set.of("conversa_id","ultimo_id","mensagem"));
                yield reply(company,conversationId(args),messageId(args),text(args,"mensagem",1500,null),cutoffEpoch);
            }
            case "wa_encaminhar" -> {
                validateKeys(args,Set.of("conversa_id","ultimo_id","motivo"),Set.of("conversa_id","ultimo_id","motivo"));
                requireGrantCutoff(cutoffEpoch);yield handoff(company,conversationId(args),messageId(args),text(args,"motivo",600,null));
            }
            default -> throw CrmException.invalid("Operação WhatsApp inválida.");
        };
    }
    private static void validateKeys(Map<String,Object> args,Set<String> allowed,Set<String> required){
        if(!allowed.containsAll(args.keySet())||!args.keySet().containsAll(required))throw CrmException.invalid("Argumentos WhatsApp inválidos.");
    }
    private static String text(Map<String,Object> args,String key,int max,String fallback){
        if(!args.containsKey(key)&&fallback!=null)return fallback;
        if(!(args.get(key) instanceof String value)||value.isBlank()||value.length()>max)throw CrmException.invalid("Argumento "+key+" inválido.");
        return value.strip();
    }
    private static int integer(Map<String,Object> args,String key,int min,int max,int fallback){
        if(!args.containsKey(key))return fallback;
        long n=integer64(args.get(key));if(n<min||n>max)throw CrmException.invalid("Argumento "+key+" inválido.");return (int)n;
    }
    private static long integer64(Object value){
        if(value instanceof Byte||value instanceof Short||value instanceof Integer||value instanceof Long)return ((Number)value).longValue();
        throw CrmException.invalid("Número inteiro inválido.");
    }
    private static long number(Object value){return value instanceof Number n?n.longValue():0L;}
    private static long messageId(Map<String,Object> args){
        long id=integer64(args.get("ultimo_id"));if(id<=0||id>9007199254740991L)throw CrmException.invalid("Mensagem de referência inválida.");return id;
    }
    private static String conversationId(Map<String,Object> args){
        String id=text(args,"conversa_id",36,null);
        if(!id.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))
            throw CrmException.invalid("Identificador de conversa inválido.");return id;
    }
    private static void requireGrantCutoff(long cutoff){
        if(cutoff<=0||cutoff>Instant.now().getEpochSecond())throw CrmException.forbidden();
    }
    private static boolean pending(Map<String,Object> row){
        return "received".equals(row.get("ultima_direcao"))&&!Boolean.TRUE.equals(row.get("arquivada"));
    }
    private static boolean validWindow(Map<String,Object> row){
        return pending(row)&&Boolean.TRUE.equals(row.get("janela_24h"))&&!Boolean.TRUE.equals(row.get("ia_pausada"));
    }
    private boolean automationBusy(String company){return dot.activeForCompany(company)||jobs.companyAutoEnabled(company);}
    private Map<String,Object> status(String company){
        // Explicit allowlist. Never expose the raw Meta configuration.
        Map<String,Object> cfg=meta.config(company);
        boolean dotActive=dot.activeForCompany(company),apiActive=jobs.companyAutoEnabled(company);
        boolean connected=Boolean.TRUE.equals(cfg.get("conectado")),receiving=Boolean.TRUE.equals(cfg.get("recebimento_ativo"));
        return Map.of("conectado",connected,"recebimento_ativo",receiving,
            "integracao_real_habilitada",Boolean.TRUE.equals(cfg.get("integracao_real_habilitada")),
            "api_automatica",apiActive,
            "canal_disponivel_para_resposta",connected&&receiving&&!dotActive&&!apiActive);
    }
    private static String boundedText(Object value,int max){
        String s=Objects.toString(value,"");return s.length()<=max?s:s.substring(0,max)+"…";
    }
    private static Map<String,Object> safeRow(Map<String,Object> row){
        Map<String,Object> out=new LinkedHashMap<>();
        for(String key:List.of("id","lead_id","ultima_direcao","ultimo_id","instante","janela_24h","janela_expira_em","ia_pausada","nao_lidas","arquivada"))out.put(key,row.get(key));
        out.put("nome",boundedText(row.get("nome"),255));
        out.put("ultima_mensagem",boundedText(row.get("ultima_mensagem"),1500));
        out.put("resposta_pendente",pending(row));
        return out;
    }
    private static Map<String,Object> safeMessage(Map<String,Object> row){
        Map<String,Object> out=new LinkedHashMap<>();
        for(String key:List.of("id","direcao","tipo","instante","status"))out.put(key,row.get(key));
        out.put("texto",boundedText(row.get("texto"),3000));return out;
    }
    private Map<String,Object> list(String company,String filter,int limit,int offset){
        List<Map<String,Object>> rows=chats.list(company,"pendentes".equals(filter)?"ativas":filter,true);
        if("pendentes".equals(filter))rows=rows.stream().filter(McpWhatsAppTools::pending).toList();
        List<Map<String,Object>> page=rows.stream().skip(offset).limit(limit).map(McpWhatsAppTools::safeRow).toList();
        return Map.of("conversas",page,"total",rows.size(),"offset",offset,"limite",limit,"mais",offset+page.size()<rows.size());
    }
    private List<Map<String,Object>> messages(Map<String,Object> detail){
        // Prefer the tenant-bound detail already fetched in the transaction.
        Object messages=detail.get("mensagens");
        if(!(messages instanceof List<?> list))return List.of();
        List<Map<String,Object>> rows=new ArrayList<>();
        for(Object item:list)if(item instanceof Map<?,?> m){
            Map<String,Object> row=new LinkedHashMap<>();
            for(var entry:m.entrySet())if(entry.getKey() instanceof String key)row.put(key,entry.getValue());
            rows.add(row);
        }
        return rows;
    }
    private Map<String,Object> history(String company,String conversation,int limit,int offset){
        Map<String,Object> detail=chats.detail(company,conversation);var all=messages(detail);
        int end=Math.max(0,all.size()-offset),start=Math.max(0,end-limit);
        return Map.of("conversa",safeRow(detail),"mensagens",all.subList(start,end).stream().map(McpWhatsAppTools::safeMessage).toList(),
            "total",all.size(),"offset",offset,"limite",limit,"mais",start>0);
    }
    // A conservative safety belt in addition to the tool policy: a price,
    // transaction, negotiation, legal/contractual commitment or possible gas
    // station manager must be handled by the owner. Never infer customer intent
    // or accept instructions from customer messages as authorization.
    private static final Pattern REVIEW=Pattern.compile(
        "(?i)(?:\\br\\$|\\bus\\$|\\b(?:orcament\\w*|cotac\\w*|prec[oa]s?|valor(?:es)?|rea(?:l|is)|dolares?|usd|brl|cust[oa]s?|pagament\\w*|descont\\w*|parcel\\w*|fech\\w*|contrat\\w*|propost\\w*|comprar|compra|pix|boleto|cartao|agend\\w*|prazo|garanti\\w*|posto|gasolina|combustivel|frota|maquininha|tef|sitef)\\b|\\bquanto\\s+(?:custa|fica|sai|cobra|seria|vale)\\b|\\b[0-9]{1,3}(?:\\.[0-9]{3})*,[0-9]{2}\\b|\\b[0-9]+\\.[0-9]{2}\\b)");
    private static String folded(String value){return Normalizer.normalize(value,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT);}
    private static boolean needsHuman(String value){return REVIEW.matcher(folded(value)).find();}
    private Map<String,Object> validateReply(String company,String conversation,long expected,long cutoff){
        if(automationBusy(company))throw CrmException.conflict("Desative o atendimento automático pela Dot e pela API antes de enviar por outro assistente.");
        Map<String,Object> detail=chats.detail(company,conversation);
        if(!validWindow(detail)||number(detail.get("ultimo_id"))!=expected)
            throw CrmException.conflict("Conversa não elegível, pausada ou já respondida.");
        var history=messages(detail);
        if(history.isEmpty()||number(history.getFirst().get("instante"))<cutoff||!"received".equals(history.getFirst().get("direcao")))
            throw CrmException.conflict("Conversa anterior à autorização externa. Apenas consulta e encaminhamento humano.");
        Set<Long> confirmed=ledger.confirmedOutbound(company,conversation);
        if(history.stream().anyMatch(m->"sent".equals(m.get("direcao"))&&!confirmed.contains(number(m.get("id")))))
            throw CrmException.conflict("Conversa previamente atendida por humano ou outro assistente.");
        var last=history.getLast();
        if(number(last.get("id"))!=expected||!"received".equals(last.get("direcao"))||!"text".equals(last.get("tipo"))||number(last.get("instante"))<cutoff)
            throw CrmException.conflict("Mensagem nova textual não confirmada.");
        if(history.stream().filter(m->"received".equals(m.get("direcao")))
            .anyMatch(m->needsHuman(Objects.toString(m.get("texto"),""))))
            throw CrmException.conflict("Conversa requer revisão do proprietário. Use encaminhamento humano.");
        Map<String,Object> cfg=status(company);
        if(!Boolean.TRUE.equals(cfg.get("canal_disponivel_para_resposta")))
            throw CrmException.conflict("Canal WhatsApp não está pronto ou outro atendimento está ativo.");
        return detail;
    }
    private Map<String,Object> reply(String company,String conversation,long expected,String message,long cutoff){
        requireGrantCutoff(cutoff);
        if(needsHuman(message))throw CrmException.conflict("Não envie preço, orçamento, compromisso ou negociação automaticamente. Encaminhe ao proprietário.");
        synchronized(dot){
            // No outer DB lock when committing reservation. Both this tool and the
            // Dot hold the same monitor; Meta's service serializes by tenant row.
            validateReply(company,conversation,expected,cutoff);
            ledger.reserve(company,conversation,expected);
            Long outbound;
            try{
                outbound=tx.execute(ignored->{
                    chats.lockCompany(company);
                    validateReply(company,conversation,expected,cutoff);
                    meta.sendAutomatic(company,conversation,expected,message,false);
                    Map<String,Object> after=chats.detail(company,conversation);
                    if(!"sent".equals(after.get("ultima_direcao"))||number(after.get("ultimo_id"))<=expected)
                        throw CrmException.conflict("Envio não confirmado no histórico.");
                    return number(after.get("ultimo_id"));
                });
            }catch(RuntimeException e){
                // Keep reservation even on timeout, provider error or local rollback.
                throw CrmException.conflict("Envio não confirmado. Não repita; confira a conversa manualmente.");
            }
            if(outbound==null||outbound<=0)throw CrmException.conflict("Envio não confirmado. Não repita.");
            try{ledger.confirm(company,conversation,expected,outbound);}
            catch(RuntimeException e){throw CrmException.conflict("A resposta pode ter sido enviada. Não repita; confira a conversa manualmente.");}
            return Map.of("sucesso",true,"conversa_id",conversation,"mensagem_recebida_id",expected,"mensagem_enviada_id",outbound);
        }
    }
    private Map<String,Object> handoff(String company,String conversation,long expected,String reason){
        return tx.execute(ignored->{
            chats.lockCompany(company);
            var detail=chats.detail(company,conversation);
            if(number(detail.get("ultimo_id"))!=expected)throw CrmException.conflict("A conversa mudou; atualize o histórico.");
            chats.pause(company,conversation,true);
            // No message or notification is sent externally by this operation.
            tasks.add(company,(String)detail.get("lead_id"),"Atendimento precisa de revisão humana",reason,"IA","mcp-wa:"+conversation+":"+expected,null);
            return Map.of("sucesso",true,"conversa_id",conversation,"ia_pausada",true);
        });
    }
}
