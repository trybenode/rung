package com.trybenode.rung.identity;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class IdentityCryptoTest {
    private final String key=Base64.getEncoder().encodeToString("01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8));
    private final String mac=Base64.getEncoder().encodeToString("abcdefghabcdefghabcdefghabcdefgh".getBytes(StandardCharsets.UTF_8));
    @Test void encryptionUsesPurposeBindingAndRandomNonce() {
        var crypto=new IdentityCrypto(key,mac); byte[] plain="synthetic".getBytes(StandardCharsets.UTF_8);
        byte[] first=crypto.encrypt(plain,"profile:wallet"); byte[] second=crypto.encrypt(plain,"profile:wallet");
        assertFalse(java.util.Arrays.equals(first,second)); assertArrayEquals(plain,crypto.decrypt(first,"profile:wallet"));
        assertThrows(ResponseStatusException.class,()->crypto.decrypt(first,"profile:other"));
        first[first.length-1]^=1; assertThrows(ResponseStatusException.class,()->crypto.decrypt(first,"profile:wallet"));
    }
    @Test void fingerprintIsStableAndSeparatesDocumentTypes() {
        var crypto=new IdentityCrypto(key,mac);
        assertEquals(crypto.fingerprint("NG","passport","AB-1234"),crypto.fingerprint("ng","PASSPORT","ab1234"));
        assertNotEquals(crypto.fingerprint("NG","passport","AB1234"),crypto.fingerprint("NG","id","AB1234"));
    }
    @Test void identicalOrMissingKeysAreRejected() {
        assertThrows(ResponseStatusException.class,()->new IdentityCrypto(key,key).encrypt(new byte[]{1},"x"));
        assertThrows(ResponseStatusException.class,()->new IdentityCrypto("","").fingerprint("NG","id","1234"));
    }
}
