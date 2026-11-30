package com.trybenode.rung.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Encrypts sensitive identity records and derives pseudonymous document fingerprints. */
@Service
public class IdentityCrypto {
    private final String encryptionKey,hmacKey;
    private final SecureRandom random=new SecureRandom();
    public IdentityCrypto(@Value("${rung.identity.encryption-key-b64:}") String encryptionKey,
                          @Value("${rung.identity.hmac-key-b64:}") String hmacKey) {
        this.encryptionKey=encryptionKey; this.hmacKey=hmacKey;
    }
    private byte[][] keys() {
        try {
            byte[] encryption=Base64.getDecoder().decode(encryptionKey), hmac=Base64.getDecoder().decode(hmacKey);
            if (encryption.length!=32 || hmac.length<32 || MessageDigest.isEqual(encryption,hmac)) throw new IllegalArgumentException();
            return new byte[][]{encryption,hmac};
        } catch (IllegalArgumentException e) { throw unavailable(); }
    }
    public byte[] encrypt(byte[] plain,String purpose) {
        try {
            byte[] nonce=new byte[12]; random.nextBytes(nonce);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(keys()[0],"AES"),new GCMParameterSpec(128,nonce));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            byte[] output=cipher.doFinal(plain); byte[] stored=new byte[nonce.length+output.length];
            System.arraycopy(nonce,0,stored,0,nonce.length); System.arraycopy(output,0,stored,nonce.length,output.length); return stored;
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    public byte[] decrypt(byte[] stored,String purpose) {
        try {
            if (stored==null || stored.length<28) throw new IllegalArgumentException();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(keys()[0],"AES"),new GCMParameterSpec(128,stored,0,12));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8)); return cipher.doFinal(stored,12,stored.length-12);
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    public String fingerprint(String country,String type,String number) {
        try {
            String normalized=country.toUpperCase(java.util.Locale.ROOT)+":"+type.toUpperCase(java.util.Locale.ROOT)+":"+number.toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]","");
            Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(keys()[1],"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw unavailable(); }
    }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Identity protection is unavailable"); }
}
