package org.academy.internal.common.music.provider;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

/**
 * QQ 网页 music 请求的 zzb 签名协议。
 * 协议参考 https://github.com/GregTaoo/Concerto 的 QQMusicApiEncrypt.Sign。
 */
final class QqRequestSigner {
    private static final int[] HEAD_INDICES = {21, 4, 9, 26, 16, 20, 27, 30};
    private static final int[] TAIL_INDICES = {18, 11, 3, 2, 1, 7, 6, 25};
    private static final int[] DIGEST_MASK = {212, 45, 80, 68, 195, 163, 163, 203, 157, 220, 254, 91, 204, 79, 104, 6};

    private QqRequestSigner() {
    }

    static String sign(String payload) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("MD5").digest(payload.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("MD5 is unavailable", exception);
        }
        var hash = HexFormat.of().formatHex(digest);
        var signature = new StringBuilder("zzb");
        for (var index : HEAD_INDICES) {
            signature.append(hash.charAt(index));
        }
        for (int index = 0; index < digest.length; index++) {
            digest[index] = (byte) (digest[index] ^ DIGEST_MASK[index]);
        }
        signature.append(Base64.getEncoder().withoutPadding().encodeToString(digest)
                .replace("/", "").replace("+", ""));
        for (var index : TAIL_INDICES) {
            signature.append(hash.charAt(index));
        }
        return signature.toString().toLowerCase(Locale.ROOT);
    }
}
