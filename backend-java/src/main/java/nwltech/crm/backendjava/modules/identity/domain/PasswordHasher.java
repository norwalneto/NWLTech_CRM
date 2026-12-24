package nwltech.crm.backendjava.modules.identity.domain;
public interface PasswordHasher{
    String encode(String value);
    boolean matches(String value,String encoded);
    class Busy extends RuntimeException{}
}

