package local.salt.netease.net;

import android.util.Base64;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Netease's public double-AES/RSA weapi request encoding. */
final class WeapiCrypto {
    private static final String PRESET_KEY = "0CoJUm6Qyw8W8jud";
    private static final String IV = "0102030405060708";
    private static final String BASE62 =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final BigInteger RSA_EXPONENT = new BigInteger("010001", 16);
    private static final BigInteger RSA_MODULUS = new BigInteger(
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7"
                    + "b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280"
                    + "104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932"
                    + "575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3e"
                    + "ce0462db0a22b8e7", 16);
    private static final SecureRandom RANDOM = new SecureRandom();

    private WeapiCrypto() {
    }

    static Form encrypt(String plaintext) {
        try {
            char[] secretCharacters = new char[16];
            synchronized (RANDOM) {
                for (int i = 0; i < secretCharacters.length; i++) {
                    secretCharacters[i] = BASE62.charAt(RANDOM.nextInt(BASE62.length()));
                }
            }
            String secret = new String(secretCharacters);
            String first = aes(plaintext, PRESET_KEY);
            String params = aes(first, secret);
            return new Form(params, rsa(secret));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to encrypt the weapi request", e);
        }
    }

    private static String aes(String plaintext, String key) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES"),
                new IvParameterSpec(IV.getBytes(StandardCharsets.UTF_8)));
        return Base64.encodeToString(
                cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
    }

    private static String rsa(String secret) {
        String reversed = new StringBuilder(secret).reverse().toString();
        byte[] bytes = reversed.getBytes(StandardCharsets.UTF_8);
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            int unsigned = value & 0xff;
            if (unsigned < 0x10) {
                hex.append('0');
            }
            hex.append(Integer.toHexString(unsigned));
        }
        String encrypted = new BigInteger(hex.toString(), 16)
                .modPow(RSA_EXPONENT, RSA_MODULUS).toString(16);
        StringBuilder padded = new StringBuilder(256);
        for (int i = encrypted.length(); i < 256; i++) {
            padded.append('0');
        }
        return padded.append(encrypted).toString();
    }

    static final class Form {
        final String params;
        final String encSecKey;

        Form(String params, String encSecKey) {
            this.params = params;
            this.encSecKey = encSecKey;
        }
    }
}
