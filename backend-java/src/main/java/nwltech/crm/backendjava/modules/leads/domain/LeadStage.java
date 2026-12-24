package nwltech.crm.backendjava.modules.leads.domain;

import java.util.Locale;
import nwltech.crm.backendjava.shared.domain.DomainValidationException;

public enum LeadStage{
    NOVO,PENDENTE,CONTATO,FECHADO,PERDIDO;
    public static LeadStage parse(Object value){
        String name=value==null?"":value.toString().strip().toUpperCase(Locale.ROOT);
        if(name.isBlank())return NOVO;
        try{return valueOf(name);}catch(IllegalArgumentException e){throw new DomainValidationException("Etapa do lead inválida.");}
    }
}

