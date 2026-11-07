package org.academy.internal.client.app.music;

import org.academy.internal.client.app.music.qq.QqCredential;
import org.academy.internal.common.music.provider.ProviderCredential;
import org.jspecify.annotations.Nullable;

/** Converts optional player login data into an anonymous or authenticated provider context. */
public final class PlayerMusicCredentials {
    private PlayerMusicCredentials() {
    }

    public static ProviderCredential fromQq(@Nullable QqCredential credential) {
        if (credential == null) return ProviderCredential.ANONYMOUS;
        var musicId = credential.getMusicId();
        var musicKey = credential.getMusicKey();
        if (musicId == null || musicId.isBlank() || musicKey == null || musicKey.isBlank()) {
            return ProviderCredential.ANONYMOUS;
        }
        var expiresAt = credential.getKeyExpiresIn() > 0
                ? credential.getMusicKeyCreateTime() + credential.getKeyExpiresIn()
                : 0L;
        return ProviderCredential.ofQq(musicId, musicKey, expiresAt);
    }

    public static ProviderCredential fromNeteaseCookie(@Nullable String cookie) {
        return cookie == null || cookie.isBlank()
                ? ProviderCredential.ANONYMOUS
                : ProviderCredential.ofCookie(cookie);
    }
}
