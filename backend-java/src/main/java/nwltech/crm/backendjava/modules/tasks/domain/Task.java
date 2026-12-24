package nwltech.crm.backendjava.modules.tasks.domain;
import java.time.LocalDateTime;
import java.util.*;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;
public record Task(String id,String companyId,String leadId,String title,String description,LocalDateTime due,TaskStatus status,String source,String dedupeKey,LocalDateTime createdAt){
    public Task{
        Objects.requireNonNull(id);Objects.requireNonNull(companyId);Objects.requireNonNull(status);Objects.requireNonNull(createdAt);
        title=Objects.toString(title,"").strip();description=Objects.toString(description,"").strip();
        if(title.isBlank()||title.length()>255||description.length()>12000)throw new DomainValidationException("Tarefa inválida.");
        if(!Set.of("MANUAL","WHATSAPP","IA").contains(source))throw new DomainValidationException("Origem de tarefa inválida.");
        if(dedupeKey!=null&&dedupeKey.length()>160)throw new DomainValidationException("Identificador de tarefa inválido.");
    }
    public static Task create(String company,String lead,String title,String description,LocalDateTime due,String source,String dedupe){
        return new Task(UUID.randomUUID().toString(),company,lead,title,description,due,TaskStatus.ABERTA,source,dedupe,LocalDateTime.now());
    }
}

