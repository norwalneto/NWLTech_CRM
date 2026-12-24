package nwltech.crm.backendjava.modules.identity.domain;
public record OtpChallenge(String key,String nonce,String codeHash,String passwordVersion,long expiresAt,long issuedAt){}

