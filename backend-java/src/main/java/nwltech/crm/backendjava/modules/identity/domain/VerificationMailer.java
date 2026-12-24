package nwltech.crm.backendjava.modules.identity.domain;
public interface VerificationMailer{boolean available();void send(String email,String code);}

