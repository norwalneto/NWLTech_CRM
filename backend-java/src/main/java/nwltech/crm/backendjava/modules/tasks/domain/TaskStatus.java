package nwltech.crm.backendjava.modules.tasks.domain;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;
public enum TaskStatus {
    ABERTA, CONCLUIDA, CANCELADA;
    public static TaskStatus parse(String raw){
        try{return valueOf(raw);}catch(IllegalArgumentException|NullPointerException e){throw new DomainValidationException("Status de tarefa inválido.");}
    }
}

